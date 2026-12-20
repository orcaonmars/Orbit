package com.hydrogen.ai.desktop

import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

internal enum class AlertArea { FLEET, PROJECT }
internal enum class AlertKind { QUESTION, REVIEW, FINISHED }

/** Only opaque identifiers are retained for navigation; a fresh paired read verifies them on tap. */
internal data class DesktopAlertTarget(val area: AlertArea, val id: String, val pairing: String)
internal data class DesktopTaskKey(val area: AlertArea, val id: String) {
    val tag: String get() = "desktop-" + alertDigest(area.name + ":" + id)
}

internal data class DesktopAlert(val key: DesktopTaskKey, val kind: AlertKind)
internal data class DesktopAlertRow(
    val key: DesktopTaskKey,
    val state: String,
    val questionMark: String? = null,
    val hasPendingSteps: Boolean = false
) {
    val finished get() = state == "done" || state == "finished"
    val needsReview get() = key.area == AlertArea.PROJECT && state == "waiting" && hasPendingSteps
}

internal fun alertDigest(value: String): String =
    MessageDigest.getInstance("SHA-256").digest(value.encodeToByteArray()).copyOf(16).base64Url()

internal fun DeskPair.alertPairingId(): String = alertDigest(deviceId(target.key) + ":" + identity.id)

/** The watch never holds titles, output, prompts, or questions across reads. */
internal fun alertRows(fleet: List<FleetItem>, projects: List<DeskSummary>): List<DesktopAlertRow> =
    fleet.map { item ->
        DesktopAlertRow(
            DesktopTaskKey(AlertArea.FLEET, item.id), item.status,
            item.question.takeIf { item.answerable }?.let(::alertDigest)
        )
    } + projects.take(150).map {
        DesktopAlertRow(DesktopTaskKey(AlertArea.PROJECT, it.id), it.state, hasPendingSteps = it.pending > 0)
    }

internal data class DesktopAlertChanges(val alerts: List<DesktopAlert>, val clear: Set<DesktopTaskKey>)

/** The first read establishes a baseline; reconnects keep it within the same opted-in session. */
internal class DesktopAlertTransitions {
    private val seen = LinkedHashMap<DesktopTaskKey, DesktopAlertRow>()
    private var notified = mutableMapOf<DesktopTaskKey, AlertKind>()
    private var seeded = false

    fun update(rows: List<DesktopAlertRow>): DesktopAlertChanges {
        val next = rows.associateBy { it.key }
        val clear = notified.filter { (key, kind) ->
            val row = next[key]
            row == null || when (kind) {
                AlertKind.QUESTION -> row.questionMark == null
                AlertKind.REVIEW -> !row.needsReview
                AlertKind.FINISHED -> !row.finished
            }
        }.keys.toSet()
        clear.forEach(notified::remove)
        val alerts = rows.mapNotNull { row ->
            val old = seen.remove(row.key)
            seen[row.key] = row
            if (!seeded) return@mapNotNull null
            val kind = when {
                row.questionMark != null && row.questionMark != old?.questionMark -> AlertKind.QUESTION
                row.needsReview && old?.needsReview == false -> AlertKind.REVIEW
                row.finished && old != null && !old.finished -> AlertKind.FINISHED
                else -> return@mapNotNull null
            }
            notified[row.key] = kind
            DesktopAlert(row.key, kind)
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

internal class StopDesktopAlerts(val status: DesktopAlertStatus) : RuntimeException()
internal typealias DesktopAlertSnapshot = (pairing: String, rows: List<DesktopAlertRow>) -> Unit

/** Authenticate the saved pairing and read only the two rosters, never task output or a write action. */
internal suspend fun readDesktopAlertSnapshots(
    vault: DeskStorage,
    allowed: () -> Unit,
    emit: DesktopAlertSnapshot,
    pollMs: Long = ALERT_POLL_MS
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
        client.run(pair.target, pair.identity, offer = null, onEvent = {}) {
            pair.close()
            while (true) {
                allowed()
                val fleet = client.fleet()
                val projects = client.tasks()
                allowed()
                emit(identity, alertRows(fleet, projects))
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
    retries: List<Long> = listOf(10_000L, 30_000L, 60_000L)
): DesktopAlertStatus {
    val transitions = DesktopAlertTransitions()
    var attempt = 0
    var paired: String? = null
    return withTimeoutOrNull(budgetMs) {
        while (true) {
            try {
                read { pairing, rows ->
                    if (paired != null && pairing != paired) throw StopDesktopAlerts(DesktopAlertStatus.PAIR_CHANGED)
                    paired = pairing
                    attempt = 0
                    changes(pairing, transitions.update(rows))
                    status(DesktopAlertStatus.WATCHING)
                }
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
