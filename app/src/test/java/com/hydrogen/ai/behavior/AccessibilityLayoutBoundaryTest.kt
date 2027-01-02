package com.hydrogen.ai.behavior

import com.hydrogen.ai.model.AdaptiveLayout
import com.hydrogen.ai.model.ChatKeyboardAction
import com.hydrogen.ai.model.ChatKeyboardShortcuts
import com.hydrogen.ai.model.MessageA11y
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.ui.ReplyAction
import com.hydrogen.ai.ui.ReplyActionLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityLayoutBoundaryTest {

    private val bools = listOf(false, true)
    private val secondary = ReplyAction.entries.toSet() - setOf(ReplyAction.COPY, ReplyAction.RETRY)

    private fun command(
        key: Char? = null,
        ctrl: Boolean = false,
        meta: Boolean = false,
        shift: Boolean = false,
        escape: Boolean = false,
        hasMessages: Boolean = true,
        findOpen: Boolean = false,
        canOpenDrawer: Boolean = true
    ) = ChatKeyboardShortcuts.resolve(key, ctrl, meta, shift, escape, hasMessages, findOpen, canOpenDrawer)

    private fun subsetsOfAllReplyActions(): List<List<ReplyAction>> {
        val all = ReplyAction.entries.toList()
        return (0 until (1 shl all.size)).map { mask -> all.filterIndexed { i, _ -> mask and (1 shl i) != 0 } }
    }

    private val widths = floatArrayOf(
        -10f, 0f, 47.99f, 48f, 95.99f, 96f, 143.9f, 144f, 191.9f, 192f, 240f, 288f, 336f, 1000f,
        Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY
    )

    @Test
    fun closeFindFiresExactlyWhenEscapeFindOpenAndNoCommandModifier() {
        for (key in listOf(null, 'f', 'O', 'k', 'a')) for (ctrl in bools) for (meta in bools) for (shift in bools)
            for (escape in bools) for (hasMessages in bools) for (findOpen in bools) for (drawer in bools) {
                val result = command(key, ctrl, meta, shift, escape, hasMessages, findOpen, drawer)
                val expectClose = escape && findOpen && !ctrl && !meta
                assertEquals(
                    "key=$key ctrl=$ctrl meta=$meta shift=$shift escape=$escape find=$findOpen",
                    expectClose,
                    result == ChatKeyboardAction.CLOSE_FIND
                )
            }
    }

    @Test
    fun unicodeLookalikeLettersNeverTriggerShortcuts() {
        // Cyrillic ka / O and full-width Latin letters look like k, o, f but are different characters.
        assertNull(command('\u043A', ctrl = true))
        assertNull(command('\u041E', ctrl = true, shift = true))
        assertNull(command('\uFF26', meta = true))
        assertNull(command('\uFF4B', meta = true))
        // The ASCII letters still work, so the null results above come from the character itself.
        assertEquals(ChatKeyboardAction.OPEN_CONVERSATIONS, command('k', ctrl = true))
        assertEquals(ChatKeyboardAction.NEW_CHAT, command('O', ctrl = true, shift = true))
        assertEquals(ChatKeyboardAction.FIND_IN_CHAT, command('F', meta = true))
    }

    @Test
    fun eachShortcutIsGatedOnlyByItsOwnScreenState() {
        assertEquals(
            ChatKeyboardAction.NEW_CHAT,
            command('o', ctrl = true, shift = true, hasMessages = false, findOpen = true, canOpenDrawer = false)
        )
        assertEquals(ChatKeyboardAction.FIND_IN_CHAT, command('f', ctrl = true, canOpenDrawer = false, findOpen = true))
        assertEquals(ChatKeyboardAction.OPEN_CONVERSATIONS, command('k', meta = true, hasMessages = false))
        assertEquals(ChatKeyboardAction.FIND_IN_CHAT, command('f', ctrl = true, meta = true))
    }

    @Test
    fun everyDistinctReplyActionAppearsOnceAndSecondaryActionsStayInTheMenu() {
        for (subset in subsetsOfAllReplyActions()) for (w in widths) {
            val plan = ReplyActionLayout.plan(subset + subset.reversed(), w)
            val message = "actions=$subset width=$w plan=$plan"
            assertEquals(message, subset.toSet(), (plan.inline + plan.overflow).toSet())
            assertEquals(message, subset.size, plan.inline.size + plan.overflow.size)
            assertTrue(message, plan.inline.intersect(plan.overflow.toSet()).isEmpty())
            assertTrue(message, plan.inline.none { it in secondary })
            assertEquals(message, subset.filter { it in plan.inline }, plan.inline)
            assertEquals(message, subset.filter { it in plan.overflow }, plan.overflow)
        }
    }

    @Test
    fun visibleReplyControlsNeverExceedWhole48DpTargets() {
        for (subset in subsetsOfAllReplyActions()) for (w in widths) {
            val plan = ReplyActionLayout.plan(subset, w)
            val visible = plan.inline.size + if (plan.overflow.isEmpty()) 0 else 1
            val maxTargets = if (!(w >= 48f)) 1 else (w / 48f).toInt()
            val message = "actions=$subset width=$w plan=$plan"
            assertTrue(message, visible <= maxTargets)
            if (subset.isNotEmpty()) assertTrue(message, visible >= 1)
        }
    }

    @Test
    fun fractionalWidthJustBelowASlotBoundaryLosesThatSlotAndKeepsInputOrder() {
        val pair = listOf(ReplyAction.COPY, ReplyAction.RETRY)
        val tight = ReplyActionLayout.plan(pair, 95.99f)
        assertTrue(tight.inline.isEmpty())
        assertEquals(pair, tight.overflow)
        assertEquals(pair, ReplyActionLayout.plan(pair, 96f).inline)

        // Read aloud counts as common only while it is the Stop button.
        val custom = listOf(ReplyAction.READ, ReplyAction.RETRY, ReplyAction.COPY)
        val fits = ReplyActionLayout.plan(custom, 144f, speaking = true)
        assertEquals(custom, fits.inline)
        assertTrue(fits.overflow.isEmpty())
        val short = ReplyActionLayout.plan(custom, 143.9f, speaking = true)
        assertEquals(listOf(ReplyAction.READ), short.inline)
        assertEquals(listOf(ReplyAction.RETRY, ReplyAction.COPY), short.overflow)
    }

    @Test
    fun ideographicSpaceIsAWordBreakForCjkText() {
        val text = "中文中文\u3000中文中文\u3000中文中文"
        assertEquals("中文中文\u3000中文中文…", MessageA11y.truncateBody(text, 10))
    }

    @Test
    fun asciiCommaIsNotABreakButFullWidthCommaIs() {
        assertEquals("abc,def,gh…", MessageA11y.truncateBody("abc,def,ghi,jkl", 10))
        assertEquals("abc，def，…", MessageA11y.truncateBody("abc，def，ghi，jkl", 10))
    }

    @Test
    fun mixedWhitespaceBeforeTheCutIsTrimmedSoNoPauseIsReadBeforeTheEllipsis() {
        assertEquals("alpha…", MessageA11y.truncateBody("alpha \t   beta", 12))
    }

    @Test
    fun fullWidthFenceAndPipeLookalikesCountAsNoBlocks() {
        val md = "｜ a ｜ b ｜\n｜ --- ｜ --- ｜\n｀｀｀\ncode\n｀｀｀\n〜〜〜\n～～～"
        assertEquals(0 to 0, MessageA11y.blockCounts(md))
        assertEquals(0, MessageA11y.codeBlockCount(md))
        assertEquals(0, MessageA11y.tableCount(md))
        assertEquals("Pagoda, just now", MessageA11y.header(MessageRole.ASSISTANT, md, 5_000L, 5_000L))
    }

    @Test
    fun headerForEmptyContentAtExtremeAgeAndAttachmentCountStaysOrdered() {
        assertEquals(
            "Instructions, error, ${MessageA11y.longDate(0L)}, 2147483647 attachments",
            MessageA11y.header(
                MessageRole.SYSTEM,
                "",
                createdAtMs = 0L,
                nowMs = 1_800_000_000_000L,
                attachmentCount = Int.MAX_VALUE,
                isError = true
            )
        )
    }

    @Test
    fun growingTheScreenNeverLeavesTwoPaneAndNonPositiveSizesStaySinglePane() {
        for (scale in floatArrayOf(1f, 1.25f, 1.5f, 2f)) for (height in intArrayOf(480, 1000)) {
            var seenTwoPane = false
            for (width in 600..1800) {
                val twoPane = AdaptiveLayout.isTwoPane(width, height, scale)
                if (seenTwoPane) assertTrue("width=$width height=$height scale=$scale", twoPane)
                seenTwoPane = seenTwoPane || twoPane
            }
            assertTrue("scale=$scale height=$height", seenTwoPane)
        }
        assertFalse(AdaptiveLayout.isTwoPane(1049, 480, 1.25f))
        assertTrue(AdaptiveLayout.isTwoPane(1050, 480, 1.25f))

        assertFalse(AdaptiveLayout.isTwoPane(0, 0))
        assertFalse(AdaptiveLayout.isTwoPane(-1, 480))
        assertFalse(AdaptiveLayout.isTwoPane(840, 0))
        assertFalse(AdaptiveLayout.isTwoPane(Int.MAX_VALUE, -1))
        assertFalse(AdaptiveLayout.isTwoPane(Int.MIN_VALUE, Int.MIN_VALUE, 2f))
    }
}
