package com.hydrogen.ai.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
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

private fun DeskPair.display() = SavedDesktop(target.name, target.address.host, target.fingerprint, identity.fingerprint)
private typealias Operation = suspend DeskClient.() -> Unit

/** Confined to the screen's main scope. Credentials and task contents are never put into SavedState. */
internal class DeskController(private val scope: CoroutineScope, private val vault: DeskStorage) {
    var saved by mutableStateOf<SavedDesktop?>(null)
        private set
    var unreadable by mutableStateOf(false)
        private set
    var info by mutableStateOf<DeskInfo?>(null)
        private set
    var tasks by mutableStateOf(emptyList<DeskSummary>())
        private set
    var fleetItems by mutableStateOf(emptyList<FleetItem>())
        private set
    var showingFleet by mutableStateOf(false)
        private set
    var task by mutableStateOf<DeskTask?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(true)
        private set
    var connecting by mutableStateOf(false)
        private set
    var draft by mutableStateOf("")
        private set
    private var resumeTask: String? = null
    private var job: Job? = null
    private var operations: Channel<Operation>? = null
    private var buffered: MutableList<JsonObject>? = null
    private var bufferedChars = 0
    private var resync = false
    private var generation = 0
    private var uncertain = false

    fun load() {
        if (job?.isActive == true) return
        val current = ++generation
        busy = true
        job = scope.launch {
            try {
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
                unreadable = false
                resumeTask = null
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
        val expected = vault.generation
        val channel = Channel<Operation>(1)
        operations = channel
        val client = DeskClient()
        connecting = true
        busy = true
        problem = null
        job = scope.launch {
            var binding: DeskPair? = null
            try {
                withContext(Dispatchers.IO) {
                    binding = if (offer == null) checkNotNull(vault.load())
                    else DeskPair(offer.target(requireNotNull(address)), DeskIdentity.create())
                }
                val pair = checkNotNull(binding)
                client.run(pair.target, pair.identity, offer, { event ->
                    if (generation == token) onEvent(event)
                }) { details ->
                    if (offer != null) {
                        offer.destroy()
                        try {
                            withContext(Dispatchers.IO) { vault.save(pair, expected) }
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            throw DeskFailure("Couldn't save this pairing. Remove this phone on your PC, then pair again.")
                        }
                    }
                    pair.close()
                    saved = pair.display()
                    connecting = false
                    info = details
                    operate(client) {
                        tasks = tasks()
                        val id = resumeTask
                        // Get a fresh subscribed snapshot even after a short break. This also handles a
                        // restarted desktop, a discarded event journal and changes made from another device.
                        if (id != null && tasks.any { it.id == id }) openSnapshot(id)
                        else resumeTask = null
                    }
                    for (operation in channel) operate(client, operation)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                if (token == generation) problem = when {
                    uncertain -> "Connection lost. Check the task on your PC before sending again."
                    error is DeskFailure -> error.description
                    error is DeskRefusal -> error.reason
                    else -> "Couldn't stay connected. Check your PC, its pairing and your network."
                }
            } finally {
                channel.cancel()
                client.close()
                binding?.close()
                offer?.destroy()
                if (token == generation) clearConnection()
            }
        }
    }

    private suspend fun operate(client: DeskClient, operation: Operation) {
        try {
            operation(client)
            if (resync) task?.summary?.id?.let { client.openSnapshot(it) }
        } catch (refusal: DeskRefusal) {
            problem = refusal.reason
            val lost = task?.summary?.id
            if (lost != null) {
                task = null
                resumeTask = null
                draft = ""
                resync = false
                client.unsubscribe(lost)
            }
        }
        uncertain = false
        busy = false
    }

    private fun clearConnection() {
        operations = null
        info = null
        task = null
        tasks = emptyList()
        showingFleet = false
        fleetItems = emptyList()
        draft = ""
        buffered = null
        resync = false
        uncertain = false
        connecting = false
        busy = false
    }

    fun disconnect() {
        generation++
        job?.cancel()
        job = null
        if (uncertain) problem = "Disconnected. Check the task on your PC before sending again."
        clearConnection()
    }

    fun changeDraft(text: String) {
        if (!busy && text.length <= 64_000) draft = text
    }

    private fun submit(operation: Operation) {
        if (busy || info == null) return
        val channel = operations ?: return
        busy = true
        problem = null
        if (!channel.trySend(operation).isSuccess) busy = false
    }

    fun showFleet(open: Boolean) {
        if (task != null || showingFleet == open) return
        submit {
            showingFleet = open
            fleetItems = emptyList()
            if (open) fleetItems = fleet()
            else tasks = tasks()
        }
    }

    fun startFleet(goal: String, model: String, provider: String, sent: () -> Unit) {
        if (!showingFleet || goal.isBlank() || model.isBlank()) return
        submit {
            uncertain = true
            newFleetTask(goal, model, provider)
            uncertain = false
            sent()
            fleetItems = fleet()
        }
    }

    fun changeFleet(item: FleetItem, action: String) {
        if (!showingFleet || item !in fleetItems || action !in item.actions) return
        submit {
            uncertain = true
            controlFleet(item, action)
            uncertain = false
            fleetItems = fleet()
        }
    }

    fun steerFleet(item: FleetItem, text: String, sent: () -> Unit) {
        if (!showingFleet || item !in fleetItems || !item.steerable) return
        if (text.isBlank() || text.trim().length > FLEET_GUIDANCE_LIMIT) return
        submit {
            uncertain = true
            steerFleet(item, text)
            uncertain = false
            sent()
            fleetItems = fleet()
        }
    }

    fun answerFleet(item: FleetItem, text: String, sent: () -> Unit) {
        if (!showingFleet || item !in fleetItems || !item.answerable) return
        if (text.isBlank() || text.trim().length > FLEET_ANSWER_LIMIT) return
        submit {
            uncertain = true
            answerFleet(item, text)
            uncertain = false
            sent()
            fleetItems = fleet()
        }
    }

    fun refresh() = submit {
        if (showingFleet) {
            fleetItems = emptyList()
            fleetItems = fleet()
            return@submit
        }
        val id = task?.summary?.id
        if (id != null) openSnapshot(id)
        else {
            info = info?.copy(folders = folders())
            tasks = tasks()
        }
    }

    fun open(id: String) {
        if (task != null || tasks.none { it.id == id }) return
        submit { openSnapshot(id) }
    }

    fun backToTasks() {
        val id = task?.summary?.id ?: return
        submit {
            task = null
            draft = ""
            resumeTask = null
            unsubscribe(id)
            tasks = tasks()
        }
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
            send(id, draft)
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
        openSnapshot(review.task)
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
