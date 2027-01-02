package com.hydrogen.ai.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

internal interface DeskStorage {
    val generation: Long
    fun save(pair: DeskPair, expectedGeneration: Long)
    fun load(): DeskPair?
    fun forget()
}

internal data class SavedDesktop(
    val name: String,
    val host: String,
    val pcPrint: String,
    val phonePrint: String
)

/** A fresh read creates fresh choices even when the PC returns the same labels. */
internal class FleetFolderReview(folders: List<DeskFolder>) {
    val choices = folders.filter { it.fleet }
    var selected by mutableStateOf<DeskFolder?>(null)
        private set

    fun choose(folder: DeskFolder) {
        if (choices.any { it === folder }) selected = folder
    }
}

/** Held in memory while the screen turns, never saved. */
internal data class DeskResume(
    val pairing: Long, val task: String?, val fleet: Boolean, val draft: String,
    val goal: DeskGoalForm? = null, val goalOpen: Boolean = false
)

private fun DeskPair.display() = SavedDesktop(target.name, target.address.host, target.fingerprint, identity.fingerprint)
private typealias Operation = suspend DeskClient.() -> Unit

// Three foreground retries per explicit connection, well below the v1 handshake limits.
private val reconnectDelays = listOf(2_000L, 6_000L, 18_000L)
private const val CHECK_TASK = "Your last action may have reached the PC. Check the task before sending again."
private const val STALE_PAIR = "This pairing changed. Reopen Orbit Desktop on your phone to check it."
private const val OFFLINE = "Can't reach your PC. Wake it, open Orbit Desktop and check Wi-Fi or Tailscale."

private fun Exception.isNetworkLoss() = when (this) {
    is DeskRefusal -> false
    is DeskFailure -> network
    else -> this is IOException
}

/** Confined to the screen's main scope. Credentials and task contents are never put into SavedState. */
internal class DeskController(
    private val scope: CoroutineScope,
    private val vault: DeskStorage,
    private val fleetRefreshMs: Long = 5_000L,
    initialAlert: DesktopAlertTarget? = null,
    private val retryWait: suspend (Long) -> Unit = { delay(it) }
) {
    var saved by mutableStateOf<SavedDesktop?>(null)
        private set
    var unreadable by mutableStateOf(false)
        private set
    var info by mutableStateOf<DeskInfo?>(null)
        private set
    var tasks by mutableStateOf(emptyList<DeskSummary>())
        private set
    /** The list with the open task as it is now. The PC sends changes only for that one. */
    val listedTasks: List<DeskSummary> get() {
        val open = task?.summary ?: return tasks
        return if (tasks.any { it.id == open.id }) tasks.map { if (it.id == open.id) open else it } else listOf(open) + tasks
    }
    /** True from the moment a new pairing is saved until the screen has asked about notifications. */
    var justPaired by mutableStateOf(false)
    /** Answers given here, by task, until this phone disconnects. */
    var receipts by mutableStateOf(emptyMap<String, List<DeskReceipt>>())
        private set
    var fleetItems by mutableStateOf(emptyList<FleetItem>())
        private set
    var lead by mutableStateOf<DeskLeadRun?>(null)
        private set
    var leadReview by mutableStateOf<DeskLeadReview?>(null)
        private set
    /** The settings change that waits on the PC, and what was last answered from here. */
    var settingsProposal by mutableStateOf<DeskSettingsProposal?>(null)
        private set
    var settingsAnswer by mutableStateOf<Boolean?>(null)
        private set
    /** Pull request work on the PC, and the one question of it that is on screen. */
    var pulls by mutableStateOf(DeskPulls())
        private set
    var pullReview by mutableStateOf<DeskPullReview?>(null)
        private set
    /** True after the PC took an answer, until the next action. */
    var pullAllowed by mutableStateOf(false)
        private set
    /** The new goal on screen, or null when its page is closed. */
    var goalForm by mutableStateOf<DeskGoalForm?>(null)
        private set
    /** False until the PC has answered a Fleet request, and again when it refuses one. */
    private var fleetAnswered by mutableStateOf(false)
    val canStartGoal get() = info?.fleetLeadStart == true && showingFleet && fleetAnswered
    var fleetFolderReview by mutableStateOf<FleetFolderReview?>(null)
        private set
    var fleetPageReview by mutableStateOf<FleetPageReview?>(null)
        private set
    var showingFleet by mutableStateOf(false)
        private set
    val fileViewAllowed = initialAlert == null
    var filePage by mutableStateOf<DeskFilePage?>(null)
        private set
    var task by mutableStateOf<DeskTask?>(null)
        private set
    /** The task being fetched in place of the open one, so a list beside it can mark the choice. */
    var opening by mutableStateOf<String?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var previousTaskNotListed by mutableStateOf(false)
        private set
    var busy by mutableStateOf(true)
        private set
    var connecting by mutableStateOf(false)
        private set
    var reconnecting by mutableStateOf(false)
        private set
    // Opaque UI identity only. The speech control never receives a client or pairing.
    var draftSession by mutableStateOf(Any())
        private set
    var draft by mutableStateOf("")
        private set
    var alertFocus by mutableStateOf<String?>(null)
        private set
    private var reviewAlert = initialAlert
    private data class ReconnectDraft(val task: String?, val pairing: Long, val text: String)

    private var resumeTask: String? = null
    private var reconnectDraft: ReconnectDraft? = null
    private var resumeFleet = false
    /** Keeps what was written while the page is closed or the connection is lost. */
    private var goalKept: DeskGoalForm? = null
    private var resumeGoal = false
    private class Fix(val picture: DeskGoalPicture, val words: String, val taken: () -> Unit)
    /** A shared screenshot that waits for a connection. */
    private var fix: Fix? = null
    private var pairingVersion = 0L
    private var job: Job? = null
    private var operations: Channel<Operation>? = null
    private var buffered: MutableList<JsonObject>? = null
    private var bufferedChars = 0
    private var resync = false
    private var generation = 0
    private var uncertain = false

    /** What to open again after the screen turns. Null when nothing is connected, or when a write may not have arrived. */
    fun resumePoint(): DeskResume? = if (info == null || uncertain) null
        else DeskResume(pairingVersion, task?.summary?.id, showingFleet, draft, goalKept, goalForm != null)

    /** Connects again after the screen turned. It only reads, and never sends the draft. */
    fun resume(point: DeskResume) {
        if (busy || info != null || saved == null || point.pairing != vault.generation) return
        resumeTask = point.task
        resumeFleet = point.fleet
        goalKept = point.goal
        resumeGoal = point.goalOpen
        reconnectDraft = point.draft.takeIf { it.isNotEmpty() }?.let { ReconnectDraft(point.task, point.pairing, it) }
        connect()
    }

    fun load() {
        if (job?.isActive == true) return
        val current = ++generation
        busy = true
        job = scope.launch {
            try {
                pairingVersion = vault.generation
                saved = withContext(Dispatchers.IO) { vault.load()?.use { it.display() } }
                unreadable = false
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                unreadable = true
                problem = "Couldn't open the saved pairing. Forget it and pair again."
            } finally {
                if (generation == current) busy = false
            }
        }
    }

    fun forget() {
        if (busy || info != null || connecting) return
        val current = ++generation
        busy = true
        job = scope.launch {
            try {
                withContext(Dispatchers.IO) { vault.forget() }
                saved = null
                pairingVersion = vault.generation
                unreadable = false
                resumeTask = null
                reconnectDraft = null
                resumeFleet = false
                goalKept = null
                problem = null
                draft = ""
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                problem = "Couldn't remove this pairing. Remove this phone on your PC instead."
            } finally {
                if (generation == current) busy = false
            }
        }
    }

    /** Offer ownership transfers to the controller. A reconnect always reloads the pinned desktop. */
    fun connect(offer: DeskOffer? = null, address: DeskAddress? = null) {
        if (busy || unreadable || info != null || (offer == null) != (saved != null)) {
            offer?.destroy()
            return
        }
        val token = ++generation
        connecting = true
        busy = true
        problem = null
        job = scope.launch {
            var attempt = 0
            try {
                while (generation == token) {
                    try {
                        // A pairing offer is single use. Later attempts can only open a saved binding.
                        session(token, if (attempt == 0) offer else null, address)
                        break
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (error: Exception) {
                        if (generation != token) break
                        val interrupted = uncertain || problem == CHECK_TASK
                        val wait = reconnectDelays.getOrNull(attempt)
                        val network = error.isNetworkLoss()
                        // A transient read/socket failure must not erase text that was never sent.
                        // Keep it outside the disconnected UI, and discard it for uncertain writes.
                        if (interrupted || !network || saved == null || wait == null) reconnectDraft = null
                        else task?.summary?.id?.let { id ->
                            reconnectDraft = draft.takeIf { it.isNotEmpty() }
                                ?.let { ReconnectDraft(id, pairingVersion, it) }
                        }
                        clearConnection()
                        if (!network || saved == null || wait == null) {
                            val reason = when {
                                error is DeskRefusal -> error.reason
                                error is DeskFailure && !error.network -> error.description
                                network -> OFFLINE
                                else -> "Orbit couldn't verify your PC. Check the pairing there."
                            }
                            problem = if (interrupted) "$reason $CHECK_TASK" else reason
                            break
                        }
                        connecting = true
                        reconnecting = true
                        busy = true
                        problem = if (interrupted) CHECK_TASK else null
                        attempt++
                        retryWait(wait)
                    }
                }
            } finally {
                offer?.destroy()
                if (token == generation) {
                    reconnectDraft = null
                    clearConnection()
                }
            }
        }
    }

    /** Each attempt owns a fresh socket and queue. Restore only reads and unsent text, never a write. */
    private suspend fun session(token: Int, offer: DeskOffer?, address: DeskAddress?) {
        val expected = vault.generation
        val channel = Channel<Operation>(1)
        operations = channel
        val client = DeskClient()
        var binding: DeskPair? = null
        try {
            if (expected != pairingVersion) throw DeskFailure(STALE_PAIR)
            withContext(Dispatchers.IO) {
                binding = if (offer == null) {
                    try {
                        vault.load()
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        throw DeskFailure("Couldn't open the saved pairing. Forget it and pair again.")
                    }
                } else DeskPair(offer.target(requireNotNull(address)), DeskIdentity.create())
            }
            val pair = binding ?: throw DeskFailure(STALE_PAIR)
            if (vault.generation != expected || (offer == null && pair.display() != saved)) throw DeskFailure(STALE_PAIR)
            reviewAlert?.let { alert ->
                if (alert.pairing != pair.alertPairingId()) {
                    reviewAlert = null
                    throw DeskFailure("This alert is from a different pairing. Open the task list to check your PC.")
                }
            }
            client.run(pair.target, pair.identity, offer, { event ->
                if (generation == token) onEvent(event)
            }) { details ->
                if (vault.generation != expected) throw DeskFailure(STALE_PAIR)
                if (offer != null) {
                    offer.destroy()
                    try {
                        withContext(Dispatchers.IO) { vault.save(pair, expected) }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        throw DeskFailure("Couldn't save this pairing. Remove this phone on your PC, then pair again.")
                    }
                    pairingVersion = vault.generation
                    justPaired = true
                }
                pair.close()
                saved = pair.display()
                draftSession = Any()
                reconnecting = false
                connecting = false
                info = details
                operate(client) {
                    tasks = tasks()
                    readSettings()
                    val alert = reviewAlert
                    if (alert != null) {
                        reviewDesktopAlert(alert)
                        reviewAlert = null
                    } else {
                        val id = resumeTask
                        // A fresh subscribed snapshot handles restarts, trimmed journals and other devices.
                        if (id != null) {
                            if (tasks.any { it.id == id }) {
                                openSnapshot(id)
                                // The session authenticated the current pinned PC before opening this exact task.
                                restoreDraft(expected)
                            } else {
                                // The recent list is capped; absence doesn't mean access was revoked.
                                resumeTask = null
                                previousTaskNotListed = true
                            }
                        } else restoreDraft(expected)
                        reconnectDraft = null
                        if (resumeFleet) {
                            showingFleet = true
                            refreshFleet()
                            goalKept?.takeIf { resumeGoal }?.let { showGoal(it) }
                        }
                        takeFix()
                    }
                }
                serve(client, channel)
            }
        } finally {
            channel.cancel()
            client.close()
            binding?.close()
        }
    }

    /** An alert is a read-only route. Match an existing ID in a fresh authenticated roster before opening. */
    private suspend fun DeskClient.reviewDesktopAlert(alert: DesktopAlertTarget) {
        when (alert.area) {
            AlertArea.FLEET -> {
                resumeFleet = true
                showingFleet = true
                refreshFleet()
                alertFocus = fleetItems.firstOrNull { it.id == alert.id }?.id
                if (alertFocus == null) problem = "That desktop task is no longer in Fleet."
            }
            AlertArea.LEAD -> {
                resumeFleet = true
                showingFleet = true
                refreshFleet()
                alertFocus = lead?.id?.takeIf { it == alert.id }
                if (alertFocus == null) problem = LEAD_GONE
            }
            AlertArea.PROJECT -> {
                val found = tasks.firstOrNull { it.id == alert.id }
                if (found != null) openSnapshot(found.id)
                else problem = "That desktop task is no longer shared with this phone."
            }
        }
    }

    // Protocol v1 streams coding tasks, but Fleet is a snapshot. Poll only while its panel
    // is open and idle. Keep the input fields active during the read and serialize any tap
    // that arrives in the meantime behind that read. A refusal pauses polling until refresh.
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun serve(client: DeskClient, channel: Channel<Operation>) {
        while (true) {
            val operation = if (showingFleet && problem == null) select<Operation?> {
                channel.onReceive { it }
                onTimeout(fleetRefreshMs) { null }
            } else channel.receive()
            if (operation != null) operate(client, operation)
            else try {
                client.refreshFleet()
            } catch (refusal: DeskRefusal) {
                problem = refusal.reason
            }
        }
    }

    /** Reads what the PC's settings agent waits for. A refusal here never hides the rest of the page. */
    private suspend fun DeskClient.readSettings() {
        settingsProposal = if (info?.settingsApprovals != true) null else try {
            settingsProposal()
        } catch (_: DeskRefusal) {
            null
        }
    }

    /** Answers only the change that is on screen now. The PC refuses it when anything about it changed. */
    fun decideSettings(proposal: DeskSettingsProposal, approve: Boolean, confirmedRisk: Boolean) {
        if (info?.settingsApprovals != true || settingsProposal != proposal) return
        if (approve && (proposal.forPc || proposal.risky && !confirmedRisk)) return
        submit {
            // A read that ran in the meantime may have brought another change.
            if (settingsProposal != proposal) {
                problem = SETTINGS_GONE
                return@submit
            }
            settingsProposal = null
            uncertain = true
            decideSettings(proposal, approve, confirmedRisk)
            uncertain = false
            settingsAnswer = approve
        }
    }

    /** Like the settings above, a refusal here never hides the tasks. */
    private suspend fun DeskClient.readPulls() {
        pulls = if (info?.pullRequests != true) DeskPulls() else try {
            pulls()
        } catch (_: DeskRefusal) {
            DeskPulls()
        }
        val shown = pullReview
        if (shown != null && (!pulls.mayAllow || pulls.works.none(shown::matches))) pullReview = null
    }

    fun openPull(work: DeskPullWork) {
        if (!showingFleet || !pulls.mayAllow || work.asks == null || work !in pulls.works) return
        submit {
            if (problem != null) return@submit
            val current = pulls.works.find { it.id == work.id && it.asks == work.asks && it.current.number == work.current.number }
            if (current == null) {
                problem = PULL_GONE
                return@submit
            }
            val review = try {
                reviewPull(current)
            } catch (refusal: DeskRefusal) {
                readPulls()
                throw refusal
            }
            if (vault.generation != pairingVersion) throw DeskFailure(STALE_PAIR)
            pullReview = review
        }
    }

    fun closePull(review: DeskPullReview) {
        if (pullReview === review) pullReview = null
    }

    /** Allows exactly what is on screen, once. A refusal needs a fresh look. */
    fun allowPull(review: DeskPullReview) {
        if (review.review == null || pullReview !== review) return
        submit {
            if (problem != null) return@submit
            if (pullReview !== review) {
                problem = PULL_CHANGED
                return@submit
            }
            pullReview = null
            uncertain = true
            try {
                allowPull(review)
            } catch (refusal: DeskRefusal) {
                readPulls()
                throw refusal
            }
            uncertain = false
            pullAllowed = true
            readPulls()
        }
    }

    private suspend fun DeskClient.refreshFleet() {
        try {
            fleetItems = fleet()
            fleetAnswered = true
            lead = if (info?.fleetLead == true) leadRun(info?.fleetLeadPicks == true, info?.fleetLeadProgramReview == true) else null
            if (lead?.canReview != true || lead?.id != leadReview?.run) leadReview = null
            settleGoal()
        } catch (refusal: DeskRefusal) {
            // Access may have been turned off on the PC. Don't leave old controls available.
            fleetItems = emptyList()
            fleetAnswered = false
            lead = null
            leadReview = null
            pulls = DeskPulls()
            pullReview = null
            throw refusal
        }
        readPulls()
        readSettings()
    }

    private suspend fun operate(client: DeskClient, operation: Operation) {
        try {
            operation(client)
            if (resync) task?.summary?.id?.let { client.openSnapshot(it) }
        } catch (refusal: DeskRefusal) {
            reconnectDraft = null
            problem = refusal.reason
            if (showingFleet && refusal.code == "fleet-disabled") {
                fleetItems = emptyList()
                fleetAnswered = false
                goalForm = null
                lead = null
                leadReview = null
            }
            val lost = task?.summary?.id
            if (lost != null) {
                task = null
                resumeTask = null
                draft = ""
                resync = false
                client.unsubscribe(lost)
            }
        }
        opening = null
        uncertain = false
        busy = false
    }

    /** Only for the same pairing, and only where it was typed. */
    private fun restoreDraft(pairing: Long) {
        val retained = reconnectDraft ?: return
        if (retained.task == task?.summary?.id && retained.pairing == pairing && pairing == vault.generation) draft = retained.text
    }

    private fun clearConnection() {
        opening = null
        operations = null
        info = null
        task = null
        filePage = null
        tasks = emptyList()
        settingsProposal = null
        settingsAnswer = null
        pulls = DeskPulls()
        pullReview = null
        pullAllowed = false
        showingFleet = false
        goalForm = null
        fleetAnswered = false
        fleetPageReview = null
        fleetFolderReview = null
        fleetItems = emptyList()
        lead = null
        leadReview = null
        draft = ""
        buffered = null
        resync = false
        uncertain = false
        previousTaskNotListed = false
        receipts = emptyMap()
        connecting = false
        reconnecting = false
        busy = false
    }

    fun disconnect() {
        generation++
        job?.cancel()
        job = null
        reconnectDraft = null
        resumeFleet = false
        resumeGoal = false
        if (uncertain) problem = "Disconnected. Check the task on your PC before sending again."
        alertFocus = null
        clearConnection()
    }

    /** Only return the address of the authenticated, still-current foreground connection. */
    fun connectedHost(snapshot: DeskInfo): String? {
        if (info !== snapshot || busy || problem != null || vault.generation != pairingVersion) return null
        return saved?.host
    }

    /** Recheck the row and the connection at tap time, including after a permission prompt. */
    fun followGeneration(key: DesktopTaskKey): Long? {
        if (info == null || busy || problem != null || vault.generation != pairingVersion) return null
        return pairingVersion.takeIf { key.runningRow(fleetItems, task?.summary) != null }
    }

    fun changeDraft(text: String) {
        if (!busy && text.length <= DESK_PROMPT_LIMIT) draft = text
    }

    private fun submit(forFiles: Boolean = false, operation: Operation) {
        if (busy || info == null || (!forFiles && filePage != null)) return
        val channel = operations ?: return
        busy = true
        problem = null
        settingsAnswer = null
        pullAllowed = false
        previousTaskNotListed = false
        if (!channel.trySend(operation).isSuccess) busy = false
    }

    /** The secure display owns all file data. It cannot outlive this authenticated connection. */
    private fun fileOperation(
        expected: DeskFilePage?,
        read: suspend DeskFileReads.() -> DeskFilePage?
    ) {
        if (filePage !== expected || info?.fileReview != true || !fileViewAllowed || task != null || showingFleet) return
        val current = generation
        submit(forFiles = true) {
            val reads = fileReads ?: throw DeskFailure(STALE_PAIR)
            if (current != generation || vault.generation != pairingVersion) throw DeskFailure(STALE_PAIR)
            val result = try {
                reads.read()
            } catch (refusal: DeskRefusal) {
                val message = when (refusal.code) {
                    "denied" -> "Your PC didn’t share that item. Check that Orbit is open and the folder is still shared."
                    "not-found" -> "This request expired or sharing changed. Choose a folder again."
                    "busy", "rate-limited" -> "Your PC is busy. Wait a few seconds and try again."
                    "unsupported" -> "Update Orbit Desktop to review files."
                    "" -> refusal.reason
                    else -> "Your PC couldn’t return that item. Try a fresh request."
                }
                DeskFilePage.Problem(message)
            }
            if (current != generation || vault.generation != pairingVersion) throw DeskFailure(STALE_PAIR)
            if (filePage === expected) filePage = result
        }
    }

    fun openFiles(snapshot: DeskInfo) {
        if (info === snapshot && snapshot.folders.any { it.browse }) fileOperation(null) { roots() }
    }

    fun rootFolders(page: DeskFilePage) {
        if (page !is DeskFilePage.Waiting) fileOperation(page) { roots() }
    }

    fun requestFile(page: DeskFilePage.Options, choice: DeskFileChoice) {
        if (page.choices.none { it === choice }) return
        fileOperation(page) { ask(choice) { vault.generation == pairingVersion && filePage === page } }
    }

    fun checkFile(page: DeskFilePage.Waiting) = fileOperation(page) { check(page) }

    fun closeFiles(page: DeskFilePage) {
        if (filePage !== page) return
        if (busy) {
            // Leaving during an in-flight message closes the socket. Never reconnect to replay it.
            disconnect()
        } else if (page is DeskFilePage.Waiting) {
            fileOperation(page) {
                try { cancel(page) } catch (_: DeskRefusal) { /* Already expired or no longer shared. */ }
                null
            }
        } else filePage = null
    }

    fun showFleet(open: Boolean) {
        if (showingFleet == open) return
        submit {
            leaveTask()
            resumeFleet = open
            showingFleet = open
            if (!open) alertFocus = null
            goalForm = null
            resumeGoal = false
            fleetAnswered = false
            fleetPageReview = null
            fleetFolderReview = null
            fleetItems = emptyList()
            lead = null
            leadReview = null
            pulls = DeskPulls()
            pullReview = null
            if (open) refreshFleet()
            else {
                tasks = tasks()
                readSettings()
            }
        }
    }

    fun useTextFleet() {
        if (busy) return
        fleetFolderReview = null
        fleetPageReview = null
    }

    fun reviewFleetPage() {
        if (!showingFleet || busy || info?.fleetReadPage != true || fleetFolderReview != null) return
        fleetPageReview = FleetPageReview()
    }

    fun startPageFleet(
        review: FleetPageReview, page: String, goal: String, model: String, provider: String, sent: (String) -> Unit
    ) {
        if (!showingFleet || busy || info?.fleetReadPage != true || fleetFolderReview != null ||
            fleetPageReview !== review || fleetPageAddress(review.address) != page ||
            goal.isBlank() || goal.length > FLEET_GOAL_LIMIT || !fleetPageModel(model) || !fleetPageProvider(provider)) return
        submit {
            if (problem != null || fleetPageReview !== review || fleetPageAddress(review.address) != page) return@submit
            if (vault.generation != pairingVersion) throw DeskFailure(STALE_PAIR)
            // Retire the proposal before I/O. Never fall back to text or retry an uncertain start.
            fleetPageReview = FleetPageReview()
            uncertain = true
            val id = try {
                newPageFleetTask(page, goal, model, provider)
            } catch (refusal: DeskRefusal) {
                uncertain = refusal.code == "unconfirmed" || refusal.code == "failed"
                if (refusal.code != "fleet-disabled") refreshFleet()
                throw refusal
            }
            uncertain = false
            fleetPageReview = null
            sent(id)
            refreshFleet()
        }
    }

    fun reviewFleetFolders() {
        if (!showingFleet || busy || fleetPageReview != null) return
        fleetFolderReview = FleetFolderReview(emptyList())
        submit { readFleetFolders() }
    }

    private suspend fun DeskClient.readFleetFolders(): FleetFolderReview {
        if (vault.generation != pairingVersion) throw DeskFailure(STALE_PAIR)
        val current = folders()
        if (vault.generation != pairingVersion) throw DeskFailure(STALE_PAIR)
        info = info?.copy(folders = current)
        return FleetFolderReview(current).also { fleetFolderReview = it }
    }

    fun startSharedFleet(folder: DeskFolder, goal: String, model: String, provider: String, spendCapUsd: Double? = null,
        sent: () -> Unit) {
        if (!showingFleet || busy || fleetFolderReview?.selected !== folder) return
        if (goal.isBlank() || goal.length > FLEET_GOAL_LIMIT || model.isBlank() || model.length > 256 ||
            provider !in fleetProviders) return
        if (spendCapUsd != null && spendCapUsd !in FleetSpendCap.MIN_USD..FleetSpendCap.MAX_USD) return
        submit {
            // Retire this choice before suspending. Only the reviewed ID and exact name
            // may be used, and only if the PC still grants them at the time of the tap.
            fleetFolderReview = FleetFolderReview(emptyList())
            if (problem != null) return@submit
            if (folder !in readFleetFolders().choices) {
                problem = "This folder changed. Check sharing on your PC and choose a folder again."
                return@submit
            }
            uncertain = true
            try {
                newSharedFleetTask(folder, goal, model, provider, spendCapUsd)
            } catch (refusal: DeskRefusal) {
                fleetFolderReview = FleetFolderReview(emptyList())
                uncertain = refusal.code == "unconfirmed" || refusal.code == "failed"
                if (refusal.code != "fleet-disabled") refreshFleet()
                throw refusal
            }
            uncertain = false
            fleetFolderReview = null
            sent()
            refreshFleet()
        }
    }

    fun startFleet(goal: String, model: String, provider: String, spendCapUsd: Double? = null, sent: () -> Unit) {
        if (!showingFleet || fleetFolderReview != null || fleetPageReview != null || goal.isBlank() || model.isBlank()) return
        if (spendCapUsd != null && spendCapUsd !in FleetSpendCap.MIN_USD..FleetSpendCap.MAX_USD) return
        submit {
            if (problem != null) return@submit
            uncertain = true
            newFleetTask(goal, model, provider, spendCapUsd)
            uncertain = false
            sent()
            refreshFleet()
        }
    }

    fun changeFleet(item: FleetItem, action: String) {
        if (!showingFleet || item !in fleetItems || action !in item.actions) return
        submit {
            val current = fleetItems.find { it.id == item.id && action in it.actions }
            if (current == null) {
                if (problem == null) problem = "This task changed. Review its latest status."
                return@submit
            }
            uncertain = true
            controlFleet(current, action)
            uncertain = false
            refreshFleet()
        }
    }

    fun steerFleet(item: FleetItem, text: String, sent: () -> Unit) {
        if (!showingFleet || item !in fleetItems || !item.steerable) return
        if (text.isBlank() || text.trim().length > FLEET_GUIDANCE_LIMIT) return
        submit {
            val current = fleetItems.find { it.id == item.id && it.steerable }
            if (current == null) {
                if (problem == null) problem = "This task can’t take guidance right now. Check its status."
                return@submit
            }
            uncertain = true
            steerFleet(current, text)
            uncertain = false
            sent()
            refreshFleet()
        }
    }

    /** A yes counts only for the request that was on screen, never for one that took its place. */
    fun decideFleet(ask: FleetAsk, approve: Boolean, confirmedRisk: Boolean) {
        if (!showingFleet || info?.fleetDecide != true || fleetItems.none { it.ask == ask }) return
        if (approve && (ask.step == null || ask.step.risks.isNotEmpty() && !confirmedRisk)) return
        submit {
            if (problem != null) return@submit
            refreshFleet()
            if (fleetItems.none { it.ask == ask }) {
                problem = FLEET_ASK_CHANGED
                return@submit
            }
            uncertain = true
            try {
                decideFleet(ask, approve, confirmedRisk)
                ask.step?.let { answered(ask.task, it, approve) }
            } catch (refused: DeskRefusal) {
                // The PC or another phone may have answered after our read.
                fleetItems = fleetItems.map { if (it.ask == ask) it.copy(ask = null) else it }
                throw refused
            }
            uncertain = false
            refreshFleet()
        }
    }

    fun answerFleet(item: FleetItem, text: String, sent: () -> Unit) {
        val reviewed = item.prompt ?: return
        if (!showingFleet || fleetItems.none { it.prompt == reviewed }) return
        if (text.isBlank() || text.trim().length > FLEET_ANSWER_LIMIT) return
        submit {
            if (problem != null) return@submit
            // A refresh can invalidate a draft, but must never supply its revision.
            refreshFleet()
            if (fleetItems.none { it.prompt == reviewed }) {
                problem = "This question changed. Review the latest task before answering."
                return@submit
            }
            uncertain = true
            try {
                answerFleet(item, text)
            } catch (refused: DeskRefusal) {
                // Another device may have answered after our read. Keep Stop and the
                // preview, but retire this draft until a fresh review of the task.
                fleetItems = fleetItems.map { if (it.prompt == reviewed) it.copy(questionRevision = null) else it }
                throw refused
            }
            uncertain = false
            sent()
            refreshFleet()
        }
    }

    /** One tap acts once on the run and plan that were on screen. A newer plan needs a fresh look. */
    fun actOnLead(reviewed: DeskLeadRun, action: DeskLeadAction, note: String = "", sent: () -> Unit = {}) {
        if (!showingFleet || info?.fleetLead != true || action !in reviewed.actions) return
        if (note.length > LEAD_NOTE_LIMIT || (note.isNotBlank() && action != DeskLeadAction.Decline)) return
        leadStep(reviewed, sent, { action in it.actions && (!action.decides || it.plan == reviewed.plan) }) { actOnLead(reviewed, action, note) }
    }

    /** Opens the page for a new goal with what was written before. This only reads. */
    fun openGoal() {
        if (!canStartGoal) return
        submit {
            alertFocus = null
            val kept = goalKept?.takeIf { it.pairing == pairingVersion }
            // An old refusal says nothing about a new read. A goal that may have arrived still does.
            if (kept?.problem != GOAL_UNSURE) kept?.problem = null
            showGoal(kept ?: DeskGoalForm(pairingVersion))
        }
    }

    /** Opens the goal page with a shared screenshot, connecting first when needed. This only reads. */
    fun openFix(picture: DeskGoalPicture, words: String, taken: () -> Unit) {
        if (busy || saved == null) return
        fix = Fix(picture, words, taken)
        if (info == null) connect() else submit(forFiles = true) { takeFix() }
    }

    /** A lost connection keeps the screenshot for the next one. An answer from the PC settles it. */
    private suspend fun DeskClient.takeFix() {
        val next = fix ?: return
        if (info?.fleetLeadPicture != true) {
            settleFix(next)
            problem = FIX_UNSUPPORTED
            return
        }
        leaveTask()
        filePage = null
        alertFocus = null
        resumeFleet = true
        showingFleet = true
        try {
            refreshFleet()
        } catch (refusal: DeskRefusal) {
            settleFix(next)
            throw refusal
        }
        val form = goalKept?.takeIf { it.pairing == pairingVersion } ?: DeskGoalForm(pairingVersion)
        if (form.problem != GOAL_UNSURE) form.problem = null
        form.picture = next.picture
        // Words the owner already wrote stay.
        if (form.goal.isBlank()) form.goal = next.words
        goalKept = form
        settleFix(next)
        showGoal(form)
    }

    private fun settleFix(done: Fix) {
        if (fix === done) fix = null
        done.taken()
    }

    /** Reads the projects again after a failed read. */
    fun rereadGoal(form: DeskGoalForm) {
        if (goalForm === form) submit {
            if (form.problem != GOAL_UNSURE) form.problem = null
            showGoal(form)
        }
    }

    fun closeGoal() {
        goalForm = null
        resumeGoal = false
    }

    /** From the page that says a run is under way. */
    fun openLeadRun() {
        closeGoal()
        alertFocus = lead?.id
    }

    private suspend fun DeskClient.showGoal(form: DeskGoalForm) {
        if (form.pairing != vault.generation || info?.fleetLeadStart != true) return closeGoal()
        goalKept = form
        goalForm = form
        resumeGoal = true
        readGoal(form)
    }

    private suspend fun DeskClient.readGoal(form: DeskGoalForm) {
        try {
            val offer = goalOffer()
            if (vault.generation != pairingVersion) throw DeskFailure(STALE_PAIR)
            form.show(offer)
        } catch (refusal: DeskRefusal) {
            if (refusal.code == "fleet-disabled") throw refusal
            // The reason for reading again matters more than a failed read.
            if (form.problem == null) form.problem = refusal.said.takeIf { refusal.code == "denied" && it.isNotEmpty() } ?: GOAL_UNREAD
        }
    }

    /** Sends the goal once, exactly as shown. A refusal keeps the words and shows what changed. */
    fun startGoal(form: DeskGoalForm, start: DeskGoalStart) {
        if (goalForm !== form || !canStartGoal || form.ready() != start) return
        submit {
            if (goalForm !== form || form.ready() != start) return@submit
            form.problem = null
            form.sent = start.goal to lead?.id
            uncertain = true
            val run = try {
                newGoal(start)
            } catch (refusal: DeskRefusal) {
                uncertain = false
                // The PC may have started it all the same. The run itself says so.
                if (refusal.code == "failed" || refusal.code == "unconfirmed") {
                    refreshFleet()
                    if (goalForm === form) readGoal(form)
                    return@submit
                }
                form.sent = null
                if (refusal.code == "fleet-disabled") throw refusal
                val reason = when (refusal.code) {
                    "rate-limited", "unsupported" -> refusal.reason
                    else -> refusal.said.ifEmpty { GOAL_REFUSED }
                }
                if (goalForm === form) {
                    form.problem = reason
                    readGoal(form)
                } else problem = reason
                return@submit
            }
            uncertain = false
            goalStarted(run)
            refreshFleet()
        }
    }

    private fun goalStarted(run: String) {
        goalKept = null
        closeGoal()
        alertFocus = run
    }

    /** After a lost answer, the run on the PC says whether the goal arrived. Nothing is ever sent again from here. */
    private fun settleGoal() {
        val form = goalKept ?: return
        val (goal, before) = form.sent ?: return
        form.sent = null
        problem = null
        val run = lead
        if (run != null && run.id != before && run.goal == goal) goalStarted(run.id) else form.problem = GOAL_UNSURE
    }

    /** Choose a task’s model. The task and its choices must still be as they were on screen. */
    fun assignLeadModel(reviewed: DeskLeadRun, task: DeskLeadTask, model: Int?) {
        if (!showingFleet || info?.fleetLeadPicks != true || !(if (model == null) reviewed.canLeaveOut(task) else reviewed.canAssign(task))) return
        if (model != null && model !in reviewed.models.indices) return
        leadStep(reviewed, {}, { it.phase == reviewed.phase && it.plan == reviewed.plan && task in it.tasks }) { assignLeadModel(reviewed, task, model) }
    }

    /** Let a capped task continue with exactly the amounts that were on screen. */
    fun raiseLeadCap(reviewed: DeskLeadRun, task: DeskLeadTask, raise: DeskLeadRaise) {
        if (!showingFleet || info?.fleetLeadPicks != true || reviewed.raiseFor(task) != raise) return
        leadStep(reviewed, {}, { it.phase == reviewed.phase && it.plan == reviewed.plan && task in it.tasks }) { raiseLeadCap(reviewed, task, raise) }
    }

    /** Guide work that is under way. The task must still take it, so a note never reaches other work instead. */
    fun guideLead(reviewed: DeskLeadRun, task: DeskLeadTask?, note: String, sent: () -> Unit) {
        if (!showingFleet || info?.fleetLeadSteer != true || note.isBlank() || note.length > LEAD_NOTE_LIMIT) return
        val still = { run: DeskLeadRun -> if (task == null) run.guidable.isNotEmpty() else run.guidable.any { it.number == task.number } }
        if (!still(reviewed)) return
        leadStep(reviewed, sent, still) {
            val run = checkNotNull(lead)
            guideLead(run, task?.let { chosen -> run.guidable.first { it.number == chosen.number } }, note)
        }
    }

    fun retryLead(reviewed: DeskLeadRun, note: String, sent: () -> Unit) {
        if (!showingFleet || info?.fleetLeadSteer != true || !reviewed.canRetry || note.length > LEAD_NOTE_LIMIT) return
        leadStep(reviewed, sent, { it.canRetry && it.phase == reviewed.phase }) { retryLead(reviewed, note) }
    }

    /** Have workers redo exactly the files that were on screen. */
    fun updateLead(reviewed: DeskLeadRun) {
        if (!showingFleet || info?.fleetLeadUpdate != true || !reviewed.canReview || reviewed.clash.isEmpty()) return
        leadStep(reviewed, {}, { it.canReview && it.clash == reviewed.clash }) { updateLead(reviewed) }
    }

    /** Read every change of the finished run. This decides nothing. */
    fun openLeadReview(reviewed: DeskLeadRun) {
        if (!showingFleet || !reviewed.canReview) return
        submit {
            if (problem != null) return@submit
            val current = lead
            if (current == null || current.id != reviewed.id || !current.canReview) {
                problem = LEAD_CHANGED
                return@submit
            }
            val review = try {
                reviewLead(current)
            } catch (refusal: DeskRefusal) {
                if (refusal.code != "fleet-disabled") refreshFleet()
                // The run now names the files that stand in the way, which says more than the refusal.
                if (info?.fleetLeadUpdate == true && lead?.id == current.id && lead?.clash?.isNotEmpty() == true) return@submit
                throw refusal
            }
            if (vault.generation != pairingVersion) throw DeskFailure(STALE_PAIR)
            if (review == null) refreshFleet() else leadReview = review
        }
    }

    fun closeLeadReview(review: DeskLeadReview) {
        if (leadReview === review) leadReview = null
    }

    /** Approves exactly the result on screen, once. A refusal needs a fresh review. */
    fun applyLead(review: DeskLeadReview) {
        if (review.review == null) return
        reviewStep(review) { run ->
            try {
                applyLead(run, review)
            } finally {
                closeLeadReview(review)
            }
        }
    }

    fun sendBackLead(review: DeskLeadReview, task: DeskLeadTask, note: String, output: Boolean) {
        if (note.isBlank() || note.length > LEAD_NOTE_LIMIT || lead?.changeable?.contains(task) != true) return
        reviewStep(review) { sendBackLead(it, task, note, output) }
    }

    fun commentLead(review: DeskLeadReview, file: String, line: Int?, note: String) {
        if (note.isBlank() || note.length > LEAD_NOTE_LIMIT || review.files.none { it.path == file }) return
        reviewStep(review) { commentLead(it, file, line, note) }
    }

    private fun reviewStep(review: DeskLeadReview, send: suspend DeskClient.(DeskLeadRun) -> Unit) {
        val run = lead ?: return
        if (!showingFleet || leadReview !== review || run.id != review.run || !run.canReview) return
        leadStep(run, {}, { leadReview === review && it.canReview }) { send(run) }
    }

    private fun leadStep(
        reviewed: DeskLeadRun, sent: () -> Unit, same: (DeskLeadRun) -> Boolean, send: suspend DeskClient.() -> Unit
    ) {
        submit {
            if (problem != null) return@submit
            val current = lead
            if (current == null || current.id != reviewed.id || !same(current)) {
                problem = LEAD_CHANGED
                return@submit
            }
            uncertain = true
            try {
                send()
            } catch (refusal: DeskRefusal) {
                // The run may have moved on. Show its latest state beside the reason.
                if (refusal.code != "fleet-disabled") refreshFleet()
                throw refusal
            }
            uncertain = false
            sent()
            refreshFleet()
        }
    }

    fun refresh() = submit {
        if (showingFleet) {
            val choosing = fleetFolderReview != null
            if (choosing) fleetFolderReview = FleetFolderReview(emptyList())
            refreshFleet()
            if (choosing) readFleetFolders()
            return@submit
        }
        val id = task?.summary?.id
        if (id != null) openSnapshot(id)
        else {
            info = info?.copy(folders = folders())
            tasks = tasks()
            readSettings()
        }
    }

    fun open(id: String) {
        if (task?.summary?.id == id || tasks.none { it.id == id }) return
        submit {
            opening = id
            leaveTask()
            openSnapshot(id)
        }
    }

    fun backToTasks() {
        if (task == null) return
        submit {
            leaveTask()
            tasks = tasks()
        }
    }

    /** What was typed for a task never moves on to the next one. */
    private suspend fun DeskClient.leaveTask() {
        val id = task?.summary?.id ?: return
        tasks = listedTasks
        task = null
        draft = ""
        resumeTask = null
        unsubscribe(id)
    }

    fun startTask(folder: String) {
        if (task != null || draft.isBlank() || info?.folders?.any { it.id == folder } != true) return
        submit {
            uncertain = true
            val id = start(folder, draft)
            draft = ""
            resumeTask = id
            openSnapshot(id)
        }
    }

    fun followUp() {
        val id = task?.summary?.id ?: return
        if (draft.isBlank()) return
        submit {
            uncertain = true
            try {
                send(id, draft)
            } catch (refusal: DeskRefusal) {
                // The PC took nothing and will listen again in a moment, so the words stay ready to send.
                if (refusal.code != "busy" && refusal.code != "rate-limited") throw refusal
                problem = refusal.reason
                return@submit
            }
            draft = ""
            openSnapshot(id)
        }
    }

    fun actOnPlan(reviewed: DeskTask) = submit {
        if (task != reviewed || !reviewed.canAct || resync) {
            problem = "The plan changed. Review the latest version."
            return@submit
        }
        uncertain = true
        act(reviewed)
        openSnapshot(reviewed.summary.id)
    }

    fun decide(review: DeskReview, approve: Boolean, confirmedRisk: Boolean, note: String) = submit {
        if (task?.summary?.id != review.task) return@submit
        // v1 step.decide has no preview hash. Re-read the step immediately before submitting a decision.
        openSnapshot(review.task)
        val latest = checkNotNull(task)
        if (latest.steps.none { it == review.step && it.pending }) {
            problem = "This step changed. Review the latest version on the PC."
            return@submit
        }
        uncertain = true
        decide(review, latest, approve, confirmedRisk, note)
        answered(review.task, review.step, approve)
        openSnapshot(review.task)
    }

    private fun answered(task: String, step: DeskStep, allowed: Boolean) {
        receipts = receipts + (task to receipts[task].orEmpty() + DeskReceipt.of(step, allowed))
    }

    fun stop() {
        val id = task?.summary?.id ?: return
        submit {
            uncertain = true
            stop(id)
            openSnapshot(id)
        }
    }

    private fun onEvent(event: JsonObject) {
        val queue = buffered
        if (queue != null) {
            bufferedChars += event.toString().length
            if (queue.size < 256 && bufferedChars <= 512_000) queue.add(event) else resync = true
            return
        }
        val current = task ?: return
        if (resync) return
        val updated = current.applyEvent(event)
        if (updated == null) {
            resync = true
            if (!busy) refresh()
        } else task = updated
    }

    private suspend fun DeskClient.openSnapshot(id: String) {
        repeat(2) {
            val events = mutableListOf<JsonObject>()
            buffered = events
            bufferedChars = 0
            resync = false
            val fresh = try { get(id) } finally { buffered = null }
            var merged: DeskTask? = fresh
            for (event in events) merged = merged?.applyEvent(event)
            if (merged != null && !resync) {
                if (task?.summary?.id != id) draft = ""
                task = merged
                resumeTask = id
                return
            }
        }
        throw DeskFailure("Task updates fell behind. Reconnect for the latest version.")
    }
}
