package com.hydrogen.ai.behavior

import com.hydrogen.ai.model.AccentId
import com.hydrogen.ai.model.AdaptiveLayout
import com.hydrogen.ai.model.AppearancePrefs
import com.hydrogen.ai.model.ChatKeyboardAction
import com.hydrogen.ai.model.ChatKeyboardShortcuts
import com.hydrogen.ai.model.MessageA11y
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ThemeMode
import com.hydrogen.ai.ui.ReplyAction
import com.hydrogen.ai.ui.ReplyActionLayout
import com.hydrogen.ai.ui.ReplyActionPlan
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.previewStateLabel
import com.hydrogen.ai.ui.accentLabel
import com.hydrogen.ai.ui.themeLabel
import com.hydrogen.ai.ui.themeDescription
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Release flows that combine the accessibility label, keyboard shortcut, adaptive layout,
 * reply action and appearance rules. All inputs are synthetic.
 */
class AccessibilityLayoutWorkflowTest {

    private val now = 1_800_000_000_000L
    private fun ago(seconds: Long) = now - seconds * 1000

    private val allActions = ReplyAction.entries.toList()

    private fun press(
        key: Char? = null,
        ctrl: Boolean = false,
        meta: Boolean = false,
        shift: Boolean = false,
        escape: Boolean = false,
        hasMessages: Boolean,
        findOpen: Boolean = false,
        canOpenDrawer: Boolean = true
    ): ChatKeyboardAction? =
        ChatKeyboardShortcuts.resolve(key, ctrl, meta, shift, escape, hasMessages, findOpen, canOpenDrawer)

    @Test
    fun findLifecycleFollowsTheConversationFromEmptyToFirstReply() {
        // Unfolded foldable in portrait: wide and tall enough for two panes at default text size.
        assertTrue(AdaptiveLayout.isTwoPane(884, 1104))

        // A fresh chat has nothing to search.
        assertNull(press('f', ctrl = true, hasMessages = false))

        // The first reply arrives and is announced without any block counts.
        assertEquals(
            "Orbit, just now",
            MessageA11y.header(MessageRole.ASSISTANT, "Sure, here you go.", ago(5), now)
        )

        // Now Ctrl+F opens find, and pressing it again while find is open still targets find.
        assertEquals(ChatKeyboardAction.FIND_IN_CHAT, press('f', ctrl = true, hasMessages = true))
        assertEquals(
            ChatKeyboardAction.FIND_IN_CHAT,
            press('f', meta = true, hasMessages = true, findOpen = true)
        )

        // Meta+Escape is not a close gesture; plain Escape is.
        assertNull(press(escape = true, meta = true, hasMessages = true, findOpen = true))
        assertEquals(
            ChatKeyboardAction.CLOSE_FIND,
            press(escape = true, hasMessages = true, findOpen = true)
        )

        // Once closed, Escape does nothing.
        assertNull(press(escape = true, hasMessages = true, findOpen = false))
    }

    @Test
    fun failedReplyIsAnnouncedAsErrorAndRetryStaysReachableAtEveryRowWidth() {
        assertEquals(
            "Orbit, error, 1 hour ago",
            MessageA11y.header(MessageRole.ASSISTANT, "Request failed", ago(3600), now, isError = true)
        )

        val actions = listOf(ReplyAction.COPY, ReplyAction.RETRY)

        // Two whole targets fit, and no secondary action exists, so there is no menu.
        assertEquals(
            ReplyActionPlan(listOf(ReplyAction.COPY, ReplyAction.RETRY), emptyList()),
            ReplyActionLayout.plan(actions, 96f)
        )

        // One slot only: both actions move into the menu instead of being clipped.
        assertEquals(
            ReplyActionPlan(emptyList(), listOf(ReplyAction.COPY, ReplyAction.RETRY)),
            ReplyActionLayout.plan(actions, 48f)
        )

        for (width in listOf(0f, 47f, 48f, 95f, 96f, 144f, 400f)) {
            val plan = ReplyActionLayout.plan(actions, width)
            assertTrue("retry lost at $width dp", ReplyAction.RETRY in plan.inline + plan.overflow)
        }
    }

    @Test
    fun chatColumnBesideTheListPaneKeepsEveryPrimaryReplyActionInline() {
        val primary = listOf(ReplyAction.COPY, ReplyAction.READ, ReplyAction.RETRY, ReplyAction.SHARE)
        val secondary = listOf(ReplyAction.PICTURE, ReplyAction.COMPARE, ReplyAction.BRANCH)

        // Narrowest two-pane screen: the chat column is what remains after the list pane.
        assertTrue(AdaptiveLayout.isTwoPane(840, 480))
        val chatColumn = (840 - AdaptiveLayout.CHAT_LIST_PANE_WIDTH_DP).toFloat()
        val twoPanePlan = ReplyActionLayout.plan(allActions, chatColumn)
        assertEquals(primary, twoPanePlan.inline)
        assertEquals(secondary, twoPanePlan.overflow)

        // One dp narrower drops to single pane with the full width; the reply row is unchanged.
        assertFalse(AdaptiveLayout.isTwoPane(839, 480))
        assertEquals(twoPanePlan, ReplyActionLayout.plan(allActions, 839f))

        // Split-screen phone: single pane, 4 slots, one reserved for the menu.
        assertFalse(AdaptiveLayout.isTwoPane(200, 800))
        val split = ReplyActionLayout.plan(allActions, 200f)
        assertEquals(listOf(ReplyAction.COPY, ReplyAction.READ, ReplyAction.RETRY), split.inline)
        assertEquals(listOf(ReplyAction.SHARE, ReplyAction.PICTURE, ReplyAction.COMPARE, ReplyAction.BRANCH), split.overflow)
        assertTrue((split.inline.size + 1) * 48 <= 200)
    }

    @Test
    fun largeTextTabletNeedsScaledWidthButOnlyTheUnscaledHeight() {
        // 840 * 1.25 = 1050 exactly; 1.25f is exactly representable.
        assertTrue(AdaptiveLayout.isTwoPane(1050, 480, fontScale = 1.25f))
        assertFalse(AdaptiveLayout.isTwoPane(1049, 480, fontScale = 1.25f))

        // The same 1049 dp screen is two-pane at default text size, so larger text alone moved it.
        assertTrue(AdaptiveLayout.isTwoPane(1049, 480, fontScale = 1f))

        // Height stays at 480 regardless of text size: short screens keep the drawer even when very wide.
        assertFalse(AdaptiveLayout.isTwoPane(1050, 479, fontScale = 1.25f))
        assertFalse(AdaptiveLayout.isTwoPane(2000, 479, fontScale = 1.25f))
    }

    @Test
    fun capitalLettersTypedInTheComposerNeverTriggerShortcuts() {
        for (hasMessages in listOf(true, false)) for (canOpenDrawer in listOf(true, false)) {
            for (key in listOf('O', 'F', 'K', 'o', 'f', 'k')) {
                assertNull(
                    "shift+$key messages=$hasMessages drawer=$canOpenDrawer",
                    press(key, shift = true, hasMessages = hasMessages, canOpenDrawer = canOpenDrawer)
                )
            }
        }
        // Shift does not block closing find, because only Ctrl and Meta are excluded.
        assertEquals(
            ChatKeyboardAction.CLOSE_FIND,
            press(escape = true, shift = true, hasMessages = true, findOpen = true)
        )
    }

    @Test
    fun restoredAppearanceChoicesProduceATruthfulPreviewSummary() {
        // A legacy accent with a forced dark theme and pure black.
        val legacyDark = AppearancePrefs.parse("DARK", "OCEAN", true)
        assertEquals(AppearancePrefs(ThemeMode.DARK, AccentId.TIDE, true), legacyDark)
        assertTrue(legacyDark.isDark(systemDark = false))
        assertEquals(
            R.string.appearance_preview_dark_black,
            previewStateLabel(legacyDark.themeMode, systemDark = false, pureBlack = legacyDark.pureBlack)
        )
        assertEquals(R.string.appearance_theme_dark_note, themeDescription(legacyDark.themeMode))

        // Corrupted stored types recover independently and keep the valid theme.
        val corrupted = AppearancePrefs.parseStoredValues("SYSTEM", 42, "yes")
        assertEquals(AppearancePrefs(ThemeMode.SYSTEM, AccentId.TIDE, false), corrupted)
        assertEquals(R.string.appearance_preview_system_dark, previewStateLabel(corrupted.themeMode, systemDark = true, pureBlack = corrupted.pureBlack))
        assertEquals(R.string.appearance_preview_system_light, previewStateLabel(corrupted.themeMode, systemDark = false, pureBlack = corrupted.pureBlack))

        // Light ignores both the phone and pure black in what it says.
        val light = AppearancePrefs.parse("LIGHT", "GLACIER", true)
        assertFalse(light.isDark(systemDark = true))
        assertEquals(R.string.appearance_theme_light, previewStateLabel(light.themeMode, systemDark = true, pureBlack = light.pureBlack))
    }

    @Test
    fun accentAndThemeLabelsStayDistinctForScreenReadersAfterMigration() {
        val accentLabels = AccentId.values().map { it.label }
        assertEquals(accentLabels.size, accentLabels.toSet().size)
        assertTrue(accentLabels.all { it.isNotBlank() })

        // Every legacy accent lands on a swatch that is actually offered in the picker.
        for ((stored, mapped) in AccentId.LEGACY) {
            assertEquals(stored, mapped, AccentId.fromStored(stored))
            assertTrue(stored, mapped.label in accentLabels)
        }

        val accentNames = AccentId.values().map { accentLabel(it) }
        assertEquals(accentNames.size, accentNames.toSet().size)
        val themeLabels = ThemeMode.values().map { themeLabel(it) }
        val descriptions = ThemeMode.values().map { themeDescription(it) }
        assertEquals(themeLabels.size, themeLabels.toSet().size)
        assertEquals(descriptions.size, descriptions.toSet().size)
    }

    @Test
    fun longReplyBodyIsCutOnAWordWhileTheHeaderKeepsEveryCount() {
        val header = MessageA11y.header(
            MessageRole.ASSISTANT,
            "```\nstill streaming",
            ago(120),
            now,
            attachmentCount = 2
        )
        assertEquals("Orbit, 2 minutes ago, 1 code block, 2 attachments", header)

        // The cut lands on the space after "beta", never inside "gamma".
        val body = MessageA11y.truncateBody("alpha beta gamma delta", maxBodyChars = 12)
        assertEquals("alpha beta…", body)
        assertTrue(body.length <= 12 + 1)

        // Opting out of the limit keeps the body whole and unmarked.
        assertEquals(
            "alpha beta gamma delta",
            MessageA11y.truncateBody("alpha beta gamma delta", Int.MAX_VALUE)
        )
    }
}
