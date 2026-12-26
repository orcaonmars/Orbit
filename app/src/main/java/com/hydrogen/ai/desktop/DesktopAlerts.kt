package com.hydrogen.ai.desktop

import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

internal enum class AlertArea { FLEET, PROJECT, LEAD }
internal enum class AlertKind { QUESTION, REVIEW, FINISHED, PLAN, ATTENTION, RUN_READY, FAILED }

/** Only opaque identifiers are retained for navigation; a fresh paired read verifies them on tap. */
internal data class DesktopAlertTarget(val area: AlertArea, val id: String, val pairing: String)
internal data class DesktopTaskKey(val area: AlertArea, val id: String) {
    val tag: String get() = "desktop-" + alertDigest(area.name + ":" + id)
}

internal data class DesktopAlert(val key: DesktopTaskKey, val kind: AlertKind, val title: String = "")
internal data class DesktopAlertRow(
    val key: DesktopTaskKey,
    val state: String,
    val questionMark: String? = null,
    val hasPendingSteps: Boolean = false,
    /** One mark for each thing the owner must decide. A new mark alerts, and a mark that goes away does not. */
    val decisionMarks: Set<String> = emptySet(),
    /** The task's name, for the notice only. */
    val title: String = "",
    val turns: Long? = null
) {
    /** An applied run has nothing left to review, so its notice goes away. */
    val finished get() = if (key.area == AlertArea.LEAD) state == "ready" else state == "done" || state == "finished"
    val decisionKind get() = when (state) {
        "plan-review" -> AlertKind.PLAN
        "failed" -> AlertKind.FAILED
        else -> AlertKind.ATTENTION
    }
    val needsReview get() = key.area == AlertArea.PROJECT && state == "waiting" && hasPendingSteps
}

internal fun alertDigest(value: String): String =
    MessageDigest.getInstance("SHA-256").digest(value.encodeToByteArray()).copyOf(16).base64Url()

internal fun DeskPair.alertPairingId(): String = alertDigest(deviceId(target.key) + ":" + identity.id)

/** A task's name goes into its notice. Between reads the watch keeps only states and opaque marks. */
internal fun alertRows(fleet: List<FleetItem>, projects: List<DeskSummary>, lead: DeskLeadRun? = null): List<DesktopAlertRow> =
    // The lead answers for its own workers, so only the run itself alerts.
    fleet.filter { lead == null || it.plan?.id != lead.id }.map { item ->
        DesktopAlertRow(
            DesktopTaskKey(AlertArea.FLEET, item.id), item.status,
            item.question.takeIf { item.answerable }?.let(::alertDigest),
            // Each request of an agent is its own decision.
            decisionMarks = setOfNotNull(item.ask?.let { alertDigest("ask:" + it.approval) }
                ?: item.status.takeIf { it == "needs-attention" && !item.answerable }),
            title = item.title
        )
    } + projects.take(150).map {
        DesktopAlertRow(DesktopTaskKey(AlertArea.PROJECT, it.id), it.state, hasPendingSteps = it.pending > 0, title = it.title)
    } + listOfNotNull(lead).map {
        DesktopAlertRow(DesktopTaskKey(AlertArea.LEAD, it.id), it.phase, decisionMarks = when (it.phase) {
            "plan-review" -> setOf(alertDigest("plan:" + it.revision.orEmpty()))
            "failed" -> setOf(it.phase)
            // Kept while interrupted, so continuing the run does not announce the same tasks again.
            "interrupted" -> it.tasks.waitingMarks() + it.phase
            "running" -> it.tasks.waitingMarks()
            else -> emptySet()
        }, title = it.goal)
    }

/** Retain only the selected running task's state and counter. Never carry task text into a Live Update. */
internal fun DesktopTaskKey.runningRow(fleet: List<FleetItem>, project: DeskSummary?): DesktopAlertRow? = when (area) {
    AlertArea.FLEET -> fleet.firstOrNull { it.id == id && it.status == "running" && it.ask == null }
        ?.let { DesktopAlertRow(this, it.status, turns = it.turns) }
    AlertArea.PROJECT -> project?.takeIf { it.id == id && it.state == "working" && it.pending == 0 }
        ?.let { DesktopAlertRow(this, it.state) }
    AlertArea.LEAD -> null
}

private fun List<DeskLeadTask>.waitingMarks() = mapNotNull { task ->
    when {
        task.asking -> alertDigest("asking:${task.number}:${task.attempt}")
        task.atCap -> alertDigest("capped:${task.number}:${task.capped?.capMicros}")
        else -> null
    }
}.toSet()

internal data class DesktopAlertChanges(val alerts: List<DesktopAlert>, val clear: Set<DesktopTaskKey>) {
    /** Nothing to announce about a task that is on screen, and an older notice about it goes away. */
    fun without(onScreen: (DesktopTaskKey) -> Boolean): DesktopAlertChanges {
        val (seen, news) = alerts.partition { onScreen(it.key) }
        return if (seen.isEmpty()) this else DesktopAlertChanges(news, clear + seen.map { it.key })
    }
}

/** The first read establishes a baseline; reconnects keep it within the same opted-in session. */
internal class DesktopAlertTransitions {
    private val seen = LinkedHashMap<DesktopTaskKey, DesktopAlertRow>()
    private var notified = mutableMapOf<DesktopTaskKey, AlertKind>()
    private var seeded = false

    /**
     * With [hold], nothing new is announced and what would have been stays unseen. The first read without it announces
     * whatever still matters then. Notices that are out of date go away either way.
     */
    fun update(rows: List<DesktopAlertRow>, hold: Boolean = false): DesktopAlertChanges {
        val next = rows.associateBy { it.key }
        val clear = notified.filter { (key, kind) ->
            val row = next[key]
            row == null || when (kind) {
                AlertKind.QUESTION -> row.questionMark == null
                AlertKind.REVIEW -> !row.needsReview
                AlertKind.FINISHED, AlertKind.RUN_READY -> !row.finished
                AlertKind.PLAN, AlertKind.ATTENTION, AlertKind.FAILED -> row.decisionMarks.isEmpty() || row.decisionKind != kind
            }
        }.keys.toSet()
        clear.forEach(notified::remove)
        val alerts = rows.mapNotNull { row ->
            val old = seen.remove(row.key)
            seen[row.key] = row.copy(title = "")
            if (!seeded) return@mapNotNull null
            val kind = when {
                row.questionMark != null && row.questionMark != old?.questionMark -> AlertKind.QUESTION
                row.needsReview && old?.needsReview == false -> AlertKind.REVIEW
                (row.decisionMarks - old?.decisionMarks.orEmpty()).isNotEmpty() -> row.decisionKind
                row.finished && old != null && !old.finished ->
                    if (row.key.area == AlertArea.LEAD) AlertKind.RUN_READY else AlertKind.FINISHED
                else -> return@mapNotNull null
            }
            if (hold) {
                if (old == null) seen.remove(row.key) else seen[row.key] = old
                return@mapNotNull null
            }
            notified[row.key] = kind
            DesktopAlert(row.key, kind, row.title)
        }
        seeded = true
        // Bound de-duplication history even if tasks are created or removed rapidly during the watch.
        while (seen.size > 256) seen.remove(seen.keys.first())
        return DesktopAlertChanges(alerts, clear)
    }
}

internal enum class DesktopAlertStatus {
    IDLE, STARTING, WATCHING, RECONNECTING, ENDED, NO_PERMISSION, PAIR_CHANGED, OFFLINE, NOT_AVAILABLE;

    val active get() = this == STARTING || this == WATCHING || this == RECONNECTING
}

internal const val ALERT_WATCH_MS = 60 * 60 * 1000L
internal const val ALERT_POLL_MS = 20_000L
private val ALERT_RETRIES = listOf(10_000L, 30_000L, 60_000L)

internal class StopDesktopAlerts(val status: DesktopAlertStatus) : RuntimeException()

/** Takes one read of the PC. [pcInUse] is the PC's word that someone is typing or moving the mouse there. */
internal class DesktopAlertSnapshot(private val take: (String, List<DesktopAlertRow>, Boolean) -> Unit) {
    operator fun invoke(pairing: String, rows: List<DesktopAlertRow>, pcInUse: Boolean = false) = take(pairing, rows, pcInUse)
}

/** Authenticate the saved pairing and read only the two rosters and the lead's run, never task output or a write action. */
internal suspend fun readDesktopAlertSnapshots(
    vault: DeskStorage,
    allowed: () -> Unit,
    emit: DesktopAlertSnapshot,
    pollMs: Long = ALERT_POLL_MS,
    follow: DesktopTaskKey? = null
) {
    var loaded: DeskPair? = null
    try {
        withContext(Dispatchers.IO) {
            loaded = try { vault.load() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { throw StopDesktopAlerts(DesktopAlertStatus.PAIR_CHANGED) }
        }
        val pair = loaded ?: throw StopDesktopAlerts(DesktopAlertStatus.PAIR_CHANGED)
        allowed()
        val identity = pair.alertPairingId()
        val client = DeskClient()
        client.run(pair.target, pair.identity, offer = null, onEvent = {}) { info ->
            pair.close()
            while (true) {
                allowed()
                if (follow == null) {
                    val fleet = client.fleet()
                    val lead = if (info.fleetLead) client.leadRun(info.fleetLeadPicks) else null
                    val projects = client.tasks()
                    val inUse = client.inUse()
                    allowed()
                    emit(identity, alertRows(fleet, projects, lead), inUse)
                } else {
                    val fleet = if (follow.area == AlertArea.FLEET) client.fleet() else emptyList()
                    val project = if (follow.area == AlertArea.PROJECT) client.tasks().find { it.id == follow.id } else null
                    allowed()
                    val row = follow.runningRow(fleet, project) ?: throw StopDesktopAlerts(DesktopAlertStatus.ENDED)
                    emit(identity, listOf(row))
                }
                delay(pollMs)
            }
        }
    } finally {
        loaded?.close()
    }
}

/**
 * A bounded read-only session. The caller supplies a paired snapshot source and cancellation cancels it.
 * Recover from a dropped socket, but never try a new pairing or accept an unauthenticated snapshot.
 */
internal suspend fun watchDesktopAlerts(
    read: suspend (DesktopAlertSnapshot) -> Unit,
    status: (DesktopAlertStatus) -> Unit,
    changes: (String, DesktopAlertChanges) -> Unit,
    budgetMs: Long = ALERT_WATCH_MS,
    retries: List<Long> = ALERT_RETRIES
): DesktopAlertStatus {
    val transitions = DesktopAlertTransitions()
    return watchDesktopSnapshots(read, status, budgetMs, retries) { pairing, rows, pcInUse ->
        changes(pairing, transitions.update(rows, hold = pcInUse))
    }
}

/** Both kinds of watch keep the same pairing across reconnects and stop after an hour. */
internal suspend fun watchDesktopSnapshots(
    read: suspend (DesktopAlertSnapshot) -> Unit,
    status: (DesktopAlertStatus) -> Unit,
    budgetMs: Long = ALERT_WATCH_MS,
    retries: List<Long> = ALERT_RETRIES,
    snapshot: (String, List<DesktopAlertRow>, Boolean) -> Unit
): DesktopAlertStatus {
    var attempt = 0
    var paired: String? = null
    return withTimeoutOrNull(budgetMs) {
        while (true) {
            try {
                read(DesktopAlertSnapshot { pairing, rows, pcInUse ->
                    if (paired != null && pairing != paired) throw StopDesktopAlerts(DesktopAlertStatus.PAIR_CHANGED)
                    paired = pairing
                    attempt = 0
                    snapshot(pairing, rows, pcInUse)
                    status(DesktopAlertStatus.WATCHING)
                })
                break
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (stop: StopDesktopAlerts) {
                return@withTimeoutOrNull stop.status
            } catch (refused: DeskRefusal) {
                return@withTimeoutOrNull DesktopAlertStatus.NOT_AVAILABLE
            } catch (error: IOException) {
                if (error is DeskFailure && !error.network) return@withTimeoutOrNull DesktopAlertStatus.PAIR_CHANGED
                val backoff = retries.getOrNull(attempt++) ?: return@withTimeoutOrNull DesktopAlertStatus.OFFLINE
                status(DesktopAlertStatus.RECONNECTING)
                delay(backoff)
            } catch (_: RuntimeException) {
                return@withTimeoutOrNull DesktopAlertStatus.NOT_AVAILABLE
            }
        }
        DesktopAlertStatus.ENDED
    } ?: DesktopAlertStatus.ENDED
}
