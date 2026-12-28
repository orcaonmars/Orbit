package com.hydrogen.ai.behavior

import com.hydrogen.ai.model.ChatKeyboardAction
import com.hydrogen.ai.model.ChatKeyboardShortcuts
import com.hydrogen.ai.model.MessageA11y
import com.hydrogen.ai.ui.ReplyAction
import com.hydrogen.ai.ui.ReplyActionLayout
import com.hydrogen.ai.ui.ReplyActionPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccessibilityLayoutRegressionTest {

    private fun key(
        key: Char? = null,
        ctrl: Boolean = false,
        meta: Boolean = false,
        shift: Boolean = false,
        escape: Boolean = false,
        hasMessages: Boolean = true,
        findOpen: Boolean = false,
        canOpenDrawer: Boolean = true
    ): ChatKeyboardAction? =
        ChatKeyboardShortcuts.resolve(key, ctrl, meta, shift, escape, hasMessages, findOpen, canOpenDrawer)

    @Test
    fun primaryActionsAloneTriggerTheMenuWhenTheyOutnumberSlots() {
        val actions = listOf(ReplyAction.COPY, ReplyAction.READ, ReplyAction.RETRY)

        // 96 dp = 2 slots, 3 primary actions: one slot must be reserved for the menu.
        assertEquals(
            ReplyActionPlan(listOf(ReplyAction.COPY), listOf(ReplyAction.READ, ReplyAction.RETRY)),
            ReplyActionLayout.plan(actions, 96f, speaking = true)
        )
        // 143.9 dp still truncates to 2 slots, so the menu stays.
        assertEquals(
            ReplyActionPlan(listOf(ReplyAction.COPY), listOf(ReplyAction.READ, ReplyAction.RETRY)),
            ReplyActionLayout.plan(actions, 143.9f, speaking = true)
        )
        // 144 dp = 3 slots: everything fits, so no menu and no overflow.
        assertEquals(ReplyActionPlan(actions, emptyList()), ReplyActionLayout.plan(actions, 144f, speaking = true))
    }

    @Test
    fun secondaryOnlyReplyKeepsEveryActionBehindTheMenu() {
        assertEquals(
            ReplyActionPlan(emptyList(), listOf(ReplyAction.BRANCH)),
            ReplyActionLayout.plan(listOf(ReplyAction.BRANCH), 320f)
        )
        assertEquals(
            ReplyActionPlan(emptyList(), listOf(ReplyAction.COMPARE, ReplyAction.BRANCH)),
            ReplyActionLayout.plan(listOf(ReplyAction.COMPARE, ReplyAction.BRANCH), 1000f)
        )
    }

    @Test
    fun inlineAndOverflowFollowCallerOrderEvenWhenSecondaryActionsComeFirst() {
        val actions = listOf(ReplyAction.BRANCH, ReplyAction.RETRY, ReplyAction.COMPARE, ReplyAction.COPY)
        val plan = ReplyActionLayout.plan(actions, 320f)
        assertEquals(listOf(ReplyAction.RETRY, ReplyAction.COPY), plan.inline)
        assertEquals(listOf(ReplyAction.BRANCH, ReplyAction.COMPARE), plan.overflow)
    }

    @Test
    fun nonFiniteOrNegativeRowWidthsClampToOneOrSevenSlots() {
        val all = ReplyAction.entries.toList()
        for (width in floatArrayOf(Float.NaN, -48f, Float.NEGATIVE_INFINITY, 0f)) {
            assertEquals("width $width", ReplyActionPlan(emptyList(), all), ReplyActionLayout.plan(all, width))
        }

        val wide = ReplyActionLayout.plan(all, Float.POSITIVE_INFINITY)
        assertEquals(
            listOf(ReplyAction.COPY, ReplyAction.RETRY),
            wide.inline
        )
        assertEquals(
            listOf(ReplyAction.READ, ReplyAction.SHARE, ReplyAction.PICTURE, ReplyAction.COMPARE, ReplyAction.BRANCH),
            wide.overflow
        )

        val primaryOnly = listOf(ReplyAction.COPY, ReplyAction.RETRY)
        assertEquals(
            ReplyActionPlan(primaryOnly, emptyList()),
            ReplyActionLayout.plan(primaryOnly, Float.POSITIVE_INFINITY)
        )
    }

    @Test
    fun holdingCtrlAndMetaTogetherResolvesLikeEitherModifier() {
        assertEquals(ChatKeyboardAction.FIND_IN_CHAT, key('f', ctrl = true, meta = true))
        assertEquals(ChatKeyboardAction.NEW_CHAT, key('O', ctrl = true, meta = true, shift = true))
        assertEquals(ChatKeyboardAction.OPEN_CONVERSATIONS, key('k', ctrl = true, meta = true))
        assertNull(key(escape = true, ctrl = true, meta = true, findOpen = true))
    }

    @Test
    fun commandModifiersWithoutAKeyCharacterDoNothing() {
        assertNull(key(null, ctrl = true))
        assertNull(key(null, meta = true, shift = true))
        assertNull(key(null, ctrl = true, meta = true, shift = true))
        assertNull(key(null))
    }

    @Test
    fun wordBreakJustPastHalfTheLimitIsUsedButOneAtExactlyHalfIsNot() {
        // Limit 10 -> minCut 5; the scan accepts whitespace at index 6 but never at index 5.
        assertEquals("aaaaaa…", MessageA11y.truncateBody("aaaaaa bbbbbbbb", 10))
        assertEquals("aaaaa bbbb…", MessageA11y.truncateBody("aaaaa bbbbbbbbb", 10))
    }

    @Test
    fun cjkPunctuationEndingExactlyAtTheLimitIsKeptWhilePunctuationJustOverIsNot() {
        assertEquals("一二三四五六七八九。…", MessageA11y.truncateBody("一二三四五六七八九。十一二", 10))
        assertEquals("一二三四五六七八九十…", MessageA11y.truncateBody("一二三四五六七八九十。一二", 10))
    }

    @Test
    fun evenLimitHardCutKeepsWholeEmojiWithoutSteppingBack() {
        val emojis = "😀".repeat(8) // 16 UTF-16 code units
        assertEquals("😀".repeat(5) + "…", MessageA11y.truncateBody(emojis, 10))
    }
}
