package com.hydrogen.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyActionLayoutTest {
    private val all = ReplyAction.entries.toList()

    @Test fun familiarActionsRemainInlineOnNormalPhone() {
        val plan = ReplyActionLayout.plan(all, 320f)
        assertEquals(listOf(ReplyAction.COPY, ReplyAction.RETRY), plan.inline)
        assertEquals(all - plan.inline.toSet(), plan.overflow)
    }

    @Test fun stopIsOutsideTheMenuWhileAReplyIsReadAloud() {
        val plan = ReplyActionLayout.plan(all, 320f, speaking = true)
        assertEquals(setOf(ReplyAction.COPY, ReplyAction.RETRY, ReplyAction.READ), plan.inline.toSet())
        assertTrue(ReplyAction.READ !in plan.overflow)
    }

    @Test fun narrowWidthMovesActionsIntoOverflowWithoutLosingThem() {
        val plan = ReplyActionLayout.plan(all, 150f, speaking = true)
        assertEquals(2, plan.inline.size)
        assertEquals(all.toSet(), (plan.inline + plan.overflow).toSet())
        assertEquals(all.size, plan.inline.size + plan.overflow.size)
        assertTrue((plan.inline.size + 1) * 48 <= 150)
    }

    @Test fun veryNarrowWidthStillOffersEveryActionInOneMenu() {
        val plan = ReplyActionLayout.plan(all, 80f)
        assertTrue(plan.inline.isEmpty())
        assertEquals(all, plan.overflow)
    }

    @Test fun noExtraMenuWhenOnlyCommonActionsFit() {
        val actions = listOf(ReplyAction.COPY, ReplyAction.RETRY)
        val plan = ReplyActionLayout.plan(actions, 96f)
        assertEquals(actions, plan.inline)
        assertTrue(plan.overflow.isEmpty())
    }

    @Test fun emptyAndDuplicateActionsCannotCreateRedundantControls() {
        assertEquals(ReplyActionPlan(emptyList(), emptyList()), ReplyActionLayout.plan(emptyList(), 320f))
        val actions = listOf(ReplyAction.COPY, ReplyAction.COPY, ReplyAction.BRANCH)
        assertEquals(ReplyActionPlan(listOf(ReplyAction.COPY), listOf(ReplyAction.BRANCH)), ReplyActionLayout.plan(actions, 320f))
    }
}
