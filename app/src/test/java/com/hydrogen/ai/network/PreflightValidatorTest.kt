package com.hydrogen.ai.network

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RelayConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Test

class PreflightValidatorTest {
    private fun image(index: Int): AttachmentManifestItem =
        AttachmentManifestItem(
            id = "image-$index",
            displayName = "image-$index.png",
            mimeType = "image/png",
            sizeBytes = 64L,
            localUri = "content://test/$index"
        )

    private fun msg(text: String, attachments: List<AttachmentManifestItem> = emptyList()) =
        ChatMessage(
            id = "message-1",
            correlationId = "request-1",
            role = MessageRole.USER,
            content = text,
            createdAtEpochMs = 1L,
            attachments = attachments
        )

    @Test fun theSentMessageKeepsAllItsPhotosAndExplainsTheGrids() {
        val originals = (1..10).map(::image)
        val result = PreflightValidator.assess(
            listOf(msg("What is this?", originals)),
            RelayConfig(maxImagesPerRequest = 8)
        )
        assertEquals(10, result.totalImageCount)
        assertEquals(10, result.includedImages.size)
        assertTrue(result.omittedImages.isEmpty())
        assertTrue(result.warnings.single().contains("numbered grid"))
        // While the photos are still staged the tray says this next to them, so the top notice leaves it out.
        assertEquals(result.warnings.single(), result.currentPhotosNote)
        assertTrue(result.warningsWhileStaging.isEmpty())
        assertFalse(result.warnings.single().contains("older"))
        assertFalse(originals.any { it.omittedFromRemote })
    }

    @Test fun tooManyPhotosForReadableGridsAreReadInPartsAndNoneIsLeftOut() {
        val originals = (1..40).map(::image)
        val result = PreflightValidator.assess(listOf(msg("Sort these", originals)), RelayConfig(maxImagesPerRequest = 8))
        assertEquals(40, result.includedImages.size)
        assertTrue(result.omittedImages.isEmpty())
        assertEquals(
            "This message has 40 photos, more than the service can look at closely at once, so Orbit will read " +
                "them in 2 parts before answering.",
            result.currentPhotosNote
        )
        assertFalse(result.warnings.single().contains("will not be sent"))
    }

    @Test fun earlierPhotosAreOmittedOldestFirstButLocalOriginalsAreUnchanged() {
        val earlier = (1..5).map(::image)
        val current = (6..11).map(::image)
        val history = listOf(
            msg("First", earlier),
            msg("Reply", emptyList()).copy(id = "message-2", role = MessageRole.ASSISTANT),
            msg("Now these", current).copy(id = "message-3")
        )
        val result = PreflightValidator.assess(history, RelayConfig(baseUrl = "https://api.openai.com", maxImagesPerRequest = 8))
        assertEquals(11, result.totalImageCount)
        assertEquals(setOf("image-1", "image-2", "image-3"), result.omittedAttachmentIds)
        assertEquals(listOf("image-4", "image-5") + current.map { it.id }, result.includedImages.map { it.id })
        assertTrue(result.omittedImages.all { it.omittedFromRemote })
        assertTrue(result.warnings.single().contains("not be sent remotely"))
        assertFalse(earlier.any { it.omittedFromRemote })
        assertEquals("content://test/1", earlier.first().localUri)
    }

    @Test fun aLargeSentMessageOmitsEveryEarlierPhoto() {
        val history = listOf(
            msg("First", (1..3).map(::image)),
            msg("Now these", (4..15).map(::image)).copy(id = "message-3")
        )
        val result = PreflightValidator.assess(history, RelayConfig(baseUrl = "https://api.openai.com", maxImagesPerRequest = 8))
        assertEquals(setOf("image-1", "image-2", "image-3"), result.omittedAttachmentIds)
        assertEquals(12, result.includedImages.size)
        assertEquals(2, result.warnings.size)
    }

    @Test fun trimsHistoryAndUsesExactlyTheSelectedMessagesForTheBudget() {
        val old = msg("x".repeat(800), listOf(image(1))).copy(id = "old")
        val answer = msg("y".repeat(800)).copy(id = "answer", role = MessageRole.ASSISTANT,
            status = com.hydrogen.ai.model.MessageStatus.COMPLETED)
        val latest = msg("Short question").copy(id = "latest")
        val system = msg("Be concise.").copy(id = "instructions", role = MessageRole.SYSTEM)
        val result = PreflightValidator.assess(listOf(system, old, answer, latest), RelayConfig(maxContextTokensBudget = 100))
        assertEquals(null, result.blockingError)
        assertEquals(listOf("instructions", "latest"), result.dispatchMessages.map { it.id })
        assertTrue(result.estimatedInputTokens <= 100)
        assertTrue(result.includedImages.isEmpty())
        assertEquals(setOf("image-1"), result.omittedAttachmentIds)
        assertTrue(result.warnings.any { it.contains("remain in your chat") })
        assertFalse(old.attachments.single().omittedFromRemote)
    }

    @Test fun latestQuestionAndInstructionsCannotBeSilentlyTrimmed() {
        val system = msg("x".repeat(400)).copy(id = "sys", role = MessageRole.SYSTEM)
        val latest = msg("a".repeat(400)).copy(id = "latest")
        val result = PreflightValidator.assess(listOf(system, latest), RelayConfig(maxContextTokensBudget = 100))
        assertNotNull(result.blockingError)
        assertEquals(listOf("sys", "latest"), result.dispatchMessages.map { it.id })
    }

    @Test fun oversizedContextIsBlockedBeforeSending() {
        val result = PreflightValidator.assess(
            listOf(msg("a".repeat(700))),
            RelayConfig(maxContextTokensBudget = 10)
        )
        assertNotNull(result.blockingError)
        assertEquals(ProviderErrorCategory.PREFLIGHT_BLOCKED, result.blockingError?.category)
    }

    @Test fun withinBudgetDoesNotBlockMessage() {
        val result = PreflightValidator.assess(
            listOf(msg("small")), RelayConfig(maxContextTokensBudget = 120000)
        )
        assertEquals(null, result.blockingError)
        assertTrue(result.includedImages.isEmpty())
    }

    @Test fun unsupportedAttachmentIsBlockedEvenWhenImageCountIsBelowCap() {
        val unsupported = image(1).copy(displayName = "archive.zip", mimeType = "application/zip")
        val result = PreflightValidator.assess(
            listOf(msg("Please inspect the attachment", listOf(unsupported))),
            RelayConfig(maxImagesPerRequest = 8)
        )
        assertEquals(1, result.totalImageCount)
        assertEquals(ProviderErrorCategory.PREFLIGHT_BLOCKED, result.blockingError?.category)
        assertTrue(result.blockingError?.userMessage.orEmpty().contains("archive.zip"))
    }

    @Test fun oversizedImageIsBlockedEvenWhenImageCountIsBelowCap() {
        val tooLarge = image(1).copy(sizeBytes = 1025L)
        val result = PreflightValidator.assess(
            listOf(msg("What is this?", listOf(tooLarge))),
            RelayConfig(maxImagesPerRequest = 8, maxImageBytes = 1024L)
        )
        assertEquals(1, result.totalImageCount)
        assertEquals(ProviderErrorCategory.PREFLIGHT_BLOCKED, result.blockingError?.category)
    }

    @Test fun trimmedOlderOversizedAttachmentDoesNotBlockLaterMessages() {
        val oldOversized = image(1).copy(sizeBytes = 2048L)
        val old = msg("x".repeat(800), listOf(oldOversized)).copy(id = "old")
        val answer = msg("y".repeat(800)).copy(
            id = "answer",
            role = MessageRole.ASSISTANT,
            status = com.hydrogen.ai.model.MessageStatus.COMPLETED
        )
        val latest = msg("Short follow-up").copy(id = "latest")
        val result = PreflightValidator.assess(
            listOf(old, answer, latest),
            RelayConfig(maxContextTokensBudget = 100, maxImageBytes = 1024L)
        )
        assertEquals(null, result.blockingError)
        assertEquals(setOf("image-1"), result.omittedAttachmentIds)
        assertTrue(result.includedImages.isEmpty())
    }

    @Test fun omittedEarlierUnsupportedAttachmentDoesNotBlockCurrentImages() {
        val oldUnsupported = image(1).copy(displayName = "archive.zip", mimeType = "application/zip")
        val current = (2..5).map(::image)
        val history = listOf(
            msg("Old turn", listOf(oldUnsupported)).copy(id = "old"),
            msg("New photos", current).copy(id = "latest")
        )
        val result = PreflightValidator.assess(history, RelayConfig(maxImagesPerRequest = 4))
        assertEquals(null, result.blockingError)
        assertEquals(setOf("image-1"), result.omittedAttachmentIds)
        assertEquals(current.map { it.id }, result.includedImages.map { it.id })
    }
}
