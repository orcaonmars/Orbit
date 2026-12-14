package com.hydrogen.ai.network

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.ToolCallRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The token arithmetic behind the send check, the too-large warning switch, and which history is sent. */
class PreflightTokenEstimateTest {

    private fun msg(
        id: String,
        text: String,
        role: MessageRole = MessageRole.USER,
        attachments: List<AttachmentManifestItem> = emptyList()
    ) = ChatMessage(id = id, correlationId = id, role = role, content = text, createdAtEpochMs = 1L,
        attachments = attachments)

    private fun photo(id: String) = AttachmentManifestItem(
        id = id, displayName = "$id.png", mimeType = "image/png", sizeBytes = 64L, localUri = "content://test/$id"
    )

    @Test
    fun textCostsAboutOneTokenPerThreeAndAHalfCharactersPlusEightPerMessage() {
        // Empty text still counts one token, plus the 8-token message overhead.
        assertEquals(9, PreflightValidator.estimateMessageTokens(listOf(msg("a", ""))))
        // 7 / 3.5 = 2 exactly.
        assertEquals(10, PreflightValidator.estimateMessageTokens(listOf(msg("a", "abcdefg"))))
        // 8 / 3.5 = 2.29, rounded up to 3.
        assertEquals(11, PreflightValidator.estimateMessageTokens(listOf(msg("a", "abcdefgh"))))
        // Messages add up.
        assertEquals(19, PreflightValidator.estimateMessageTokens(listOf(msg("a", ""), msg("b", "abcdefg"))))
        assertEquals(0, PreflightValidator.estimateMessageTokens(emptyList()))
    }

    @Test
    fun photosAndToolCallsAddToTheEstimate() {
        val withPhotos = msg("a", "abcdefg", attachments = listOf(photo("p1"), photo("p2")))
        assertEquals(2 + 2 * 100 + 8, PreflightValidator.estimateMessageTokens(listOf(withPhotos), tokensPerPhoto = 100))
        assertEquals(
            1 + PreflightValidator.DEFAULT_TOKENS_PER_PHOTO + 8,
            PreflightValidator.estimateMessageTokens(listOf(msg("a", "", attachments = listOf(photo("p")))))
        )
        // name "search" (6) + arguments {"q":"x"} (9) = 15 chars, 15 / 3.5 = 4.29, rounded up to 5.
        val withTool = msg("a", "abcdefg", role = MessageRole.ASSISTANT).copy(
            turnMetadata = GeminiTurnMetadata(toolCalls = listOf(ToolCallRecord(id = "t1", name = "search",
                argumentsJson = """{"q":"x"}""")))
        )
        assertEquals(2 + 5 + 8, PreflightValidator.estimateMessageTokens(listOf(withTool)))
    }

    private fun assessment(tokens: Int, warnings: List<String> = emptyList(), note: String? = null) =
        PreflightAssessment(
            estimatedInputTokens = tokens,
            totalImageCount = 0,
            includedImages = emptyList(),
            omittedImages = emptyList(),
            omittedAttachmentIds = emptySet(),
            warnings = warnings,
            blockingError = null,
            currentPhotosNote = note
        )

    @Test
    fun tooLargeWarningShowsOnlyAboveTheBudgetOrOnTheMetersWord() {
        val a = assessment(500)
        assertFalse(PreflightValidator.overLimitShown(a, meterOverLimit = false, budgetTokens = 1_000))
        assertFalse("equal to the budget still fits", PreflightValidator.overLimitShown(a, false, 500))
        assertTrue(PreflightValidator.overLimitShown(a, false, 499))
        assertTrue(PreflightValidator.overLimitShown(a, meterOverLimit = true, budgetTokens = 1_000))
        val read = a.copy(photoReadingCoversSend = true)
        assertFalse(PreflightValidator.overLimitShown(read, meterOverLimit = true, budgetTokens = 1))
    }

    @Test
    fun stagingWarningsLeaveOutOnlyTheCurrentPhotosNote() {
        assertEquals(listOf("A"), assessment(1, listOf("A", "B"), note = "B").warningsWhileStaging)
        assertEquals(listOf("A", "B"), assessment(1, listOf("A", "B")).warningsWhileStaging)
    }

    @Test
    fun droppingOneOldMessageUsesTheSingularWordingAndKeepsTheNewestQuestion() {
        // old: ceil(800 / 3.5) = 229 + 8 = 237 tokens; latest: ceil(5 / 3.5) = 2 + 8 = 10 tokens.
        val result = PreflightValidator.assess(
            listOf(msg("old", "x".repeat(800)), msg("latest", "Short")),
            RelayConfig(maxContextTokensBudget = 100)
        )
        assertNull(result.blockingError)
        assertEquals(listOf("latest"), result.dispatchMessages.map { it.id })
        assertEquals(10, result.estimatedInputTokens)
        assertEquals(
            listOf("Long chat: the oldest message isn't sent to this model. It stays in the chat."),
            result.warnings
        )
    }

    @Test
    fun comparisonAnswersAndUnfinishedRepliesAreNeverSentOrCountedAsDropped() {
        val result = PreflightValidator.assess(
            listOf(
                msg("q1", "First"),
                msg("cmp", "Another model's answer", role = MessageRole.ASSISTANT).copy(comparison = true),
                msg("failed", "Half an answer", role = MessageRole.ASSISTANT).copy(status = MessageStatus.FAILED),
                msg("q2", "Second")
            ),
            RelayConfig(maxContextTokensBudget = 120_000)
        )
        assertEquals(listOf("q1", "q2"), result.dispatchMessages.map { it.id })
        assertTrue(result.warnings.isEmpty())
        // "First" = ceil(5 / 3.5) + 8 = 10; "Second" = ceil(6 / 3.5) + 8 = 10.
        assertEquals(20, result.estimatedInputTokens)
    }
}
