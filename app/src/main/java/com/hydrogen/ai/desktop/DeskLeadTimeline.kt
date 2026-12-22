package com.hydrogen.ai.desktop

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Unwired display-only contract. It contains no job identifier or operation to authorize. */
internal sealed interface DeskLeadTimeline {
    data object Unavailable : DeskLeadTimeline

    data class Ready(
        val phase: Phase,
        val decisions: List<Decision>,
        val workers: List<Worker>
    ) : DeskLeadTimeline

    enum class Phase(val wire: String) {
        Draft("draft"), Approved("approved"), Stopped("stopped"), PcReview("ready-for-pc-review")
    }

    enum class Event(val wire: String, val hasWorker: Boolean) {
        PlanApproved("plan-approved", false), AttemptReserved("attempt-reserved", true),
        RetryReserved("retry-reserved", true), WorkerFinished("worker-finished", true), Stopped("stopped", false)
    }

    enum class WorkerState(val wire: String) {
        Waiting("waiting"), Unconfirmed("unconfirmed"), Failed("failed"), Reviewed("reviewed")
    }

    data class Decision(val seq: Long, val at: Long, val event: Event, val worker: Int?)
    data class Worker(val number: Int, val state: WorkerState, val attempt: Int)
}

/** Result from the lead timeline read only. The revision names display data, never authority. */
internal sealed interface DeskLeadTimelineEnvelope {
    data object Unavailable : DeskLeadTimelineEnvelope

    data class Ready(
        val displayRevision: String,
        val timeline: DeskLeadTimeline.Ready
    ) : DeskLeadTimelineEnvelope
}

private val DISPLAY_REVISION = Regex("[0-9a-f]{32}")

/** Decodes the result shape, not the authenticated reply, connection, or freshness of its data. */
internal fun JsonElement.deskLeadTimelineEnvelope(): DeskLeadTimelineEnvelope? {
    val envelope = this as? JsonObject ?: return null
    if (envelope["version"] != JsonPrimitive(1)) return null
    val projection = envelope["timeline"] ?: return null
    return when (envelope.keys) {
        setOf("version", "timeline") -> DeskLeadTimelineEnvelope.Unavailable
            .takeIf { projection.deskLeadTimeline() == DeskLeadTimeline.Unavailable }
        setOf("version", "revision", "timeline") -> {
            val revision = envelope.text("revision")?.takeIf(DISPLAY_REVISION::matches) ?: return null
            val timeline = projection.deskLeadTimeline() as? DeskLeadTimeline.Ready ?: return null
            DeskLeadTimelineEnvelope.Ready(revision, timeline)
        }
        else -> null
    }
}

private const val MAX_SAFE_SEQUENCE = 9_007_199_254_740_991L
private const val MAX_DATE_MILLIS = 8_640_000_000_000_000L

private fun JsonObject.text(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.number(key: String, range: LongRange): Long? =
    (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull?.takeIf { it in range }

/** Reject a malformed or expanded snapshot as a whole; never turn status into a consent control. */
internal fun JsonElement.deskLeadTimeline(): DeskLeadTimeline? {
    val view = this as? JsonObject ?: return null
    when (view.text("state")) {
        "unavailable" -> return DeskLeadTimeline.Unavailable.takeIf { view.keys == setOf("state") }
        "ready" -> if (view.keys != setOf("state", "phase", "decisions", "workers")) return null
        else -> return null
    }

    val phase = DeskLeadTimeline.Phase.entries.firstOrNull { it.wire == view.text("phase") } ?: return null
    val decisionRows = view["decisions"] as? JsonArray ?: return null
    val workerRows = view["workers"] as? JsonArray ?: return null
    val stopped = phase == DeskLeadTimeline.Phase.Stopped
    if (decisionRows.size > 64 || workerRows.size > 6 || (!stopped && workerRows.size < 2)) return null

    var previousSeq = 0L
    var previousAt = 0L
    val decisions = decisionRows.map { raw ->
        val row = raw as? JsonObject ?: return null
        val event = DeskLeadTimeline.Event.entries.firstOrNull { it.wire == row.text("decision") } ?: return null
        val fields = if (event.hasWorker) setOf("seq", "at", "decision", "worker") else setOf("seq", "at", "decision")
        if (row.keys != fields) return null
        val seq = row.number("seq", 1L..MAX_SAFE_SEQUENCE)?.takeIf { it > previousSeq } ?: return null
        val at = row.number("at", previousAt..MAX_DATE_MILLIS) ?: return null
        val worker = if (event.hasWorker) {
            val upper = if (stopped) 6L else workerRows.size.toLong()
            row.number("worker", 1L..upper)?.toInt() ?: return null
        } else null
        previousSeq = seq
        previousAt = at
        DeskLeadTimeline.Decision(seq, at, event, worker)
    }

    var previousWorker = 0
    val workers = workerRows.map { raw ->
        val row = raw as? JsonObject ?: return null
        if (row.keys != setOf("number", "state", "attempt")) return null
        val number = row.number("number", 1L..6L)?.toInt() ?: return null
        if (number <= previousWorker || (!stopped && number != previousWorker + 1)) return null
        val state = DeskLeadTimeline.WorkerState.entries.firstOrNull { it.wire == row.text("state") } ?: return null
        val attempt = row.number("attempt", 0L..2L)?.toInt() ?: return null
        if ((state != DeskLeadTimeline.WorkerState.Waiting && attempt == 0) ||
            (stopped && state == DeskLeadTimeline.WorkerState.Unconfirmed) ||
            (phase == DeskLeadTimeline.Phase.PcReview && state != DeskLeadTimeline.WorkerState.Reviewed)
        ) return null
        previousWorker = number
        DeskLeadTimeline.Worker(number, state, attempt)
    }

    return DeskLeadTimeline.Ready(phase, decisions, workers).takeIf { it.matchesLifecycle() }
}

private fun DeskLeadTimeline.Ready.matchesLifecycle(): Boolean {
    val first = decisions.firstOrNull()?.event
    val approved = first == DeskLeadTimeline.Event.PlanApproved &&
        decisions.drop(1).none { it.event == DeskLeadTimeline.Event.PlanApproved }
    val hasStopped = decisions.any { it.event == DeskLeadTimeline.Event.Stopped }
    val untouched = workers.size >= 2 && workers.withIndex().all { (index, worker) ->
        worker.number == index + 1 && worker.state == DeskLeadTimeline.WorkerState.Waiting && worker.attempt == 0
    }

    // Six workers with two attempts and one retry each fit inside the Desktop's 64-entry
    // current-revision window. Filtered events leave sequence gaps but cannot remove approval.
    return when (phase) {
        DeskLeadTimeline.Phase.Draft -> decisions.isEmpty() && untouched
        DeskLeadTimeline.Phase.Approved -> approved && !hasStopped &&
            workers.any { it.state != DeskLeadTimeline.WorkerState.Reviewed }
        DeskLeadTimeline.Phase.PcReview -> approved && !hasStopped && workers.all { worker ->
            val events = decisions.filter { it.worker == worker.number }
            val lastAttempt = if (worker.attempt == 1) DeskLeadTimeline.Event.AttemptReserved
                else DeskLeadTimeline.Event.RetryReserved
            events.takeLast(2).map { it.event } == listOf(lastAttempt, DeskLeadTimeline.Event.WorkerFinished)
        }
        DeskLeadTimeline.Phase.Stopped -> {
            if (decisions.lastOrNull()?.event != DeskLeadTimeline.Event.Stopped) return false
            if (decisions.size == 1) return untouched
            if (!approved || decisions.dropLast(1).any { it.event == DeskLeadTimeline.Event.Stopped }) return false
            // A missing row represents a running worker hidden at Stop, not an unstarted worker.
            val lastWorker = maxOf(2, workers.lastOrNull()?.number ?: 0, decisions.maxOf { it.worker ?: 0 })
            (1..lastWorker).all { number ->
                val last = decisions.lastOrNull { it.worker == number }?.event
                workers.any { it.number == number } ||
                    last == DeskLeadTimeline.Event.AttemptReserved || last == DeskLeadTimeline.Event.RetryReserved
            }
        }
    }
}
