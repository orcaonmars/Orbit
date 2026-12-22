package com.hydrogen.ai.desktop

import com.hydrogen.ai.desktop.DeskFollowUpContext.Anchor
import com.hydrogen.ai.desktop.DeskFollowUpContext.Mode
import com.hydrogen.ai.desktop.DeskFollowUpContext.Plan
import com.hydrogen.ai.desktop.DeskFollowUpContext.ReplyState
import com.hydrogen.ai.desktop.DeskFollowUpContext.Tail
import org.junit.Assert.assertEquals
import org.junit.Test

class DeskFollowUpContextTest {
    private val turn = Tail.Turn("user_1", "reply_1", ReplyState.DONE)
    private val anchor = Anchor(Mode.PLAN, turn, Plan.NotReady)
    private val known = DeskFollowUpContext("pair_1", "task_1", anchor)
    private fun withAnchor(value: Anchor?) = known.copy(anchor = value)

    @Test fun sameRequiresEqualVerifiedMarksForTheSameTarget() {
        assertEquals(DeskFollowUpMatch.SAME, compareDeskFollowUpContext(known, known.copy(anchor = anchor.copy())))
        val unknown = withAnchor(null)
        assertEquals(DeskFollowUpMatch.UNKNOWN, compareDeskFollowUpContext(unknown, unknown))
    }

    @Test fun missingOrDifferentTargetIsUnknownEvenWhenTheVisibleTurnMatches() {
        for (other in listOf(null, known.copy(taskId = "task_2"), known.copy(pairingId = "pair_2"))) {
            assertEquals(DeskFollowUpMatch.UNKNOWN, compareDeskFollowUpContext(known, other))
        }
        assertEquals(DeskFollowUpMatch.UNKNOWN, compareDeskFollowUpContext(null, known))
    }

    @Test fun differentUserOrReplyIdsOrATerminalStateChangeAreVisibleChanges() {
        for (updated in listOf(
            turn.copy(userId = "user_2"),
            turn.copy(replyId = "reply_2"),
            turn.copy(replyState = ReplyState.ERROR),
            turn.copy(replyState = ReplyState.CANCELLED)
        )) {
            assertEquals(DeskFollowUpMatch.CHANGED, compareDeskFollowUpContext(known, withAnchor(anchor.copy(tail = updated))))
        }
    }

    @Test fun planRevisionAndModeOnlyCompareWhenBothAreKnown() {
        val ready = withAnchor(anchor.copy(plan = Plan.Ready(turn.replyId)))
        val nextReply = turn.copy(replyId = "reply_2")
        val revised = withAnchor(anchor.copy(tail = nextReply, plan = Plan.Ready(nextReply.replyId)))
        assertEquals(DeskFollowUpMatch.SAME, compareDeskFollowUpContext(ready, ready.copy()))
        assertEquals(DeskFollowUpMatch.CHANGED, compareDeskFollowUpContext(ready, revised))
        assertEquals(DeskFollowUpMatch.CHANGED, compareDeskFollowUpContext(known, ready))
        val acting = withAnchor(anchor.copy(mode = Mode.ACT))
        assertEquals(DeskFollowUpMatch.CHANGED, compareDeskFollowUpContext(known, acting))
        val missingRevision = withAnchor(anchor.copy(plan = Plan.Ready(null)))
        assertEquals(DeskFollowUpMatch.UNKNOWN, compareDeskFollowUpContext(ready, missingRevision))
        assertEquals(DeskFollowUpMatch.UNKNOWN, compareDeskFollowUpContext(missingRevision, missingRevision))
        val inconsistent = listOf(
            Anchor(Mode.ACT, turn, Plan.Ready(turn.replyId)),
            anchor.copy(plan = Plan.Ready("different_reply")),
            anchor.copy(tail = turn.copy(replyState = ReplyState.ERROR), plan = Plan.Ready(turn.replyId))
        )
        for (mark in inconsistent) {
            assertEquals(DeskFollowUpMatch.UNKNOWN, compareDeskFollowUpContext(withAnchor(mark), withAnchor(mark)))
        }
    }

    @Test fun partialOrInProgressTurnCannotConfirmTheSameContext() {
        val streaming = withAnchor(anchor.copy(tail = turn.copy(replyState = ReplyState.STREAMING)))
        assertEquals(DeskFollowUpMatch.UNKNOWN, compareDeskFollowUpContext(streaming, known))
        assertEquals(DeskFollowUpMatch.UNKNOWN, compareDeskFollowUpContext(streaming, streaming))
        assertEquals(DeskFollowUpMatch.UNKNOWN, compareDeskFollowUpContext(known, withAnchor(null)))
    }

    @Test fun verifiedEmptyIsNotTheSameAsAnUnavailableTail() {
        val empty = withAnchor(anchor.copy(tail = Tail.Empty))
        assertEquals(DeskFollowUpMatch.SAME, compareDeskFollowUpContext(empty, empty))
        assertEquals(DeskFollowUpMatch.CHANGED, compareDeskFollowUpContext(empty, known))
        assertEquals(DeskFollowUpMatch.UNKNOWN, compareDeskFollowUpContext(empty, withAnchor(null)))
    }

    @Test fun malformedIdentifiersAndAliasedTurnMarksAreUnknown() {
        val invalid = listOf(
            known.copy(pairingId = "pc.example.test"),
            known.copy(taskId = ""),
            known.copy(taskId = "t".repeat(129)),
            withAnchor(anchor.copy(tail = turn.copy(userId = "raw text"))),
            withAnchor(anchor.copy(tail = turn.copy(replyId = turn.userId))),
            withAnchor(anchor.copy(plan = Plan.Ready("not a revision")))
        )
        for (item in invalid) assertEquals(DeskFollowUpMatch.UNKNOWN, compareDeskFollowUpContext(item, item))
    }
}
