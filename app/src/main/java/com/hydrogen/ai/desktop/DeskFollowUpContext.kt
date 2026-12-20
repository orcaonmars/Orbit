package com.hydrogen.ai.desktop

/** Only opaque marks from an authenticated, current task view; never draft or transcript text. */
internal data class DeskFollowUpContext(val pairingId: String, val taskId: String, val anchor: Anchor?) {
    enum class Mode { PLAN, ACT }
    enum class ReplyState { STREAMING, DONE, ERROR, CANCELLED }

    sealed interface Tail {
        /** Use only when a fresh snapshot explicitly confirms there are no turns. */
        data object Empty : Tail
        data class Turn(val userId: String, val replyId: String, val replyState: ReplyState) : Tail
    }

    sealed interface Plan {
        data object NotReady : Plan
        /** Older or partial views may know a plan is ready without identifying it. */
        data class Ready(val revision: String?) : Plan
    }

    /** A missing anchor means the bounded view did not establish all required marks. */
    data class Anchor(val mode: Mode, val tail: Tail, val plan: Plan)
}

internal enum class DeskFollowUpMatch { SAME, CHANGED, UNKNOWN }

private val followUpOpaqueId = Regex("[A-Za-z0-9_-]{1,128}")

private fun DeskFollowUpContext.Anchor.verified(): Boolean {
    val planKnown = when (val mark = plan) {
        DeskFollowUpContext.Plan.NotReady -> true
        is DeskFollowUpContext.Plan.Ready -> {
            // Ordinary Desktop task protocol v1 names a ready plan by its final completed reply.
            val reply = tail as? DeskFollowUpContext.Tail.Turn
            mode == DeskFollowUpContext.Mode.PLAN && reply?.replyState == DeskFollowUpContext.ReplyState.DONE &&
                mark.revision == reply.replyId
        }
    }
    if (!planKnown) return false
    return when (val mark = tail) {
        DeskFollowUpContext.Tail.Empty ->
            mode == DeskFollowUpContext.Mode.PLAN && plan == DeskFollowUpContext.Plan.NotReady
        is DeskFollowUpContext.Tail.Turn ->
            mark.userId.matches(followUpOpaqueId) && mark.replyId.matches(followUpOpaqueId) &&
                mark.userId != mark.replyId && mark.replyState != DeskFollowUpContext.ReplyState.STREAMING
    }
}

/** Compares visible context only. SAME does not grant permission, take action, or prove delivery. */
internal fun compareDeskFollowUpContext(
    before: DeskFollowUpContext?,
    current: DeskFollowUpContext?
): DeskFollowUpMatch {
    if (before == null || current == null ||
        !before.pairingId.matches(followUpOpaqueId) || !before.taskId.matches(followUpOpaqueId) ||
        before.pairingId != current.pairingId || before.taskId != current.taskId
    ) return DeskFollowUpMatch.UNKNOWN
    val previousAnchor = before.anchor
    val refreshedAnchor = current.anchor
    if (previousAnchor?.verified() != true || refreshedAnchor?.verified() != true) {
        return DeskFollowUpMatch.UNKNOWN
    }
    return if (previousAnchor == refreshedAnchor) DeskFollowUpMatch.SAME else DeskFollowUpMatch.CHANGED
}
