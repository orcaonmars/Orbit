package com.hydrogen.ai.behavior

import com.hydrogen.ai.model.AdaptiveLayout
import com.hydrogen.ai.model.MessageA11y
import com.hydrogen.ai.model.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityLayoutContractTest {

    private val now = 1_800_000_000_000L
    private fun agoMs(ms: Long) = now - ms
    private fun ago(seconds: Long) = now - seconds * 1000

    @Test
    fun relativeTimeBucketEdgesSwitchExactlyAtEachUnit() {
        assertEquals("just now", MessageA11y.relativeTime(agoMs(59_999), now))
        assertEquals("1 minute ago", MessageA11y.relativeTime(agoMs(60_000), now))
        assertEquals("1 minute ago", MessageA11y.relativeTime(ago(119), now))
        assertEquals("2 minutes ago", MessageA11y.relativeTime(ago(120), now))
        assertEquals("59 minutes ago", MessageA11y.relativeTime(ago(3599), now))
        assertEquals("1 hour ago", MessageA11y.relativeTime(ago(7199), now))
        assertEquals("2 hours ago", MessageA11y.relativeTime(ago(7200), now))
        assertEquals("23 hours ago", MessageA11y.relativeTime(ago(86_399), now))
        assertEquals("yesterday", MessageA11y.relativeTime(ago(86_400), now))
        assertEquals("yesterday", MessageA11y.relativeTime(ago(172_799), now))
        assertEquals("2 days ago", MessageA11y.relativeTime(ago(172_800), now))
        assertEquals("6 days ago", MessageA11y.relativeTime(ago(7 * 86_400 - 1), now))
        assertEquals(MessageA11y.longDate(now - 7 * 86_400_000L), MessageA11y.relativeTime(ago(7 * 86_400), now))
    }

    @Test
    fun headerOrdersSpeakerErrorTimeThenCountsWithPlurals() {
        val md = "Intro\n```kotlin\nval a = 1\n```\ntext\n```\nmore\n```\n| a | b |\n| --- | --- |\n| 1 | 2 |\n"
        assertEquals(
            "Pagoda, error, 3 minutes ago, 2 code blocks, 1 table, 3 attachments",
            MessageA11y.header(MessageRole.ASSISTANT, md, ago(180), now, attachmentCount = 3, isError = true)
        )
        assertEquals(
            "You, 2 hours ago, 1 attachment",
            MessageA11y.header(MessageRole.USER, "see file", ago(7200), now, attachmentCount = 1)
        )
    }

    @Test
    fun headerOmitsZeroOrNegativeCountsAndNamesSystemInstructions() {
        assertEquals(
            "Instructions, 2 days ago",
            MessageA11y.header(MessageRole.SYSTEM, "Be concise.", ago(2 * 86_400), now)
        )
        assertEquals("You, just now", MessageA11y.header(MessageRole.USER, "hi", ago(1), now, attachmentCount = 0))
        assertEquals("You, just now", MessageA11y.header(MessageRole.USER, "hi", ago(1), now, attachmentCount = -2))
    }

    @Test
    fun streamingReplyHeaderGainsBlocksAsTheyAppearAndAgesOverTime() {
        val step1 = "Here is"
        val step2 = "Here is\n```kotlin\nval a = 1"
        val step3 = "Here is\n```kotlin\nval a = 1\n```\n| a | b |\n| --- | --- |\n| 1 | 2 |\n"
        val createdAt = ago(1)
        assertEquals("Pagoda, just now", MessageA11y.header(MessageRole.ASSISTANT, step1, createdAt, now))
        assertEquals("Pagoda, just now, 1 code block", MessageA11y.header(MessageRole.ASSISTANT, step2, createdAt, now))
        assertEquals(
            "Pagoda, just now, 1 code block, 1 table",
            MessageA11y.header(MessageRole.ASSISTANT, step3, createdAt, now)
        )
        assertEquals(
            "Pagoda, 2 minutes ago, 1 code block, 1 table",
            MessageA11y.header(MessageRole.ASSISTANT, step3, createdAt, now + 120_000)
        )
    }

    @Test
    fun labelBodyAtTheLimitStaysWholeAndOneOverCutsOnTheLastWord() {
        val text = "alpha beta gamma"
        assertEquals(
            "Pagoda, just now: alpha beta gamma",
            MessageA11y.label(MessageRole.ASSISTANT, text, ago(1), now, maxBodyChars = 16)
        )
        assertEquals(
            "Pagoda, just now: alpha beta…",
            MessageA11y.label(MessageRole.ASSISTANT, text, ago(1), now, maxBodyChars = 15)
        )
        assertEquals(
            "Pagoda, just now: alpha beta…",
            MessageA11y.label(MessageRole.ASSISTANT, text, ago(1), now, maxBodyChars = 10)
        )
    }

    @Test
    fun labelHardCutsWhenTheOnlyWordBreakIsInTheFirstHalf() {
        assertEquals(
            "You, just now: ab cdefghi…",
            MessageA11y.label(MessageRole.USER, "ab cdefghijklmnop", ago(1), now, maxBodyChars = 10)
        )
        assertEquals(
            "You, just now: abcdefgh…",
            MessageA11y.label(MessageRole.USER, "abcdefghijklmnopqrst", ago(1), now, maxBodyChars = 8)
        )
    }

    @Test
    fun tinyOrNonPositiveLimitsStillAnnounceThatTextWasCut() {
        assertEquals("You, just now: H…", MessageA11y.label(MessageRole.USER, "Hello", ago(1), now, maxBodyChars = 1))
        assertEquals("You, just now: …", MessageA11y.label(MessageRole.USER, "Hello there", ago(1), now, maxBodyChars = 0))
        assertEquals("You, just now: …", MessageA11y.label(MessageRole.USER, "Hello there", ago(1), now, maxBodyChars = -5))
    }

    @Test
    fun cjkBodyCutsAfterSemicolonPunctuation() {
        val text = "一二三四五；六七八九十"
        assertEquals(
            "Pagoda, just now: 一二三四五；…",
            MessageA11y.label(MessageRole.ASSISTANT, text, ago(1), now, maxBodyChars = 8)
        )
    }

    @Test
    fun defaultBodyLimitKeepsExactlyMaxCharactersWhole() {
        assertEquals(400, MessageA11y.MAX_BODY_CHARS)
        val exact = "a".repeat(MessageA11y.MAX_BODY_CHARS)
        val over = "a".repeat(MessageA11y.MAX_BODY_CHARS + 1)
        assertEquals("You, just now: $exact", MessageA11y.label(MessageRole.USER, exact, ago(1), now))
        assertEquals("You, just now: $exact…", MessageA11y.label(MessageRole.USER, over, ago(1), now))
    }

    @Test
    fun attachmentOnlyMessageReadsAsEmptyWithItsAttachmentCount() {
        assertEquals(
            "You, 1 hour ago, 1 attachment: ${MessageA11y.EMPTY_BODY}",
            MessageA11y.label(MessageRole.USER, "\n\n", ago(3600), now, attachmentCount = 1)
        )
        assertEquals("(empty message)", MessageA11y.EMPTY_BODY)
    }

    @Test
    fun tabletRotationAndFontScaleChangesMoveBetweenOneAndTwoPanes() {
        assertTrue(AdaptiveLayout.isTwoPane(1280, 800))
        assertFalse(AdaptiveLayout.isTwoPane(800, 1280))
        assertTrue(AdaptiveLayout.isTwoPane(1280, 800, fontScale = 1.5f))
        assertFalse(AdaptiveLayout.isTwoPane(1280, 800, fontScale = 1.6f))
        assertFalse(AdaptiveLayout.isTwoPane(1049, 800, fontScale = 1.25f))
        assertTrue(AdaptiveLayout.isTwoPane(1050, 800, fontScale = 1.25f))
        assertTrue(AdaptiveLayout.isTwoPane(840, 480, fontScale = 0.5f))
        assertFalse(AdaptiveLayout.isTwoPane(0, 0))
        assertFalse(AdaptiveLayout.isTwoPane(-1, -1))
        assertEquals(
            520,
            AdaptiveLayout.TWO_PANE_MIN_WIDTH_DP - AdaptiveLayout.CHAT_LIST_PANE_WIDTH_DP
        )
    }

    @Test
    fun heightThresholdIgnoresFontScaleEvenAtTripleText() {
        assertTrue(AdaptiveLayout.isTwoPane(2000, 480, fontScale = 2.0f))
        assertFalse(AdaptiveLayout.isTwoPane(2000, 479, fontScale = 2.0f))
        assertTrue(AdaptiveLayout.isTwoPane(2520, 480, fontScale = 3.0f))
        assertFalse(AdaptiveLayout.isTwoPane(2519, 480, fontScale = 3.0f))
        assertFalse(AdaptiveLayout.isTwoPane(2520, 479, fontScale = 3.0f))
    }
}
