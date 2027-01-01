package com.hydrogen.ai.network

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageBranch
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.PhotoReadingPlan
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.ToolCallRecord
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ProviderRelayCarryTest {
    private fun row(text: String, role: MessageRole = MessageRole.USER) =
        ChatMessage("source", "primary-request", role, text, 1L)
    private val question = row("What happens next?")
    private fun chat(vararg history: ChatMessage, last: ChatMessage = question) =
        Conversation("id", "Private title", 1L, 2L, systemPrompt = "Use short sentences.",
            messages = history.toList() + last)
    private val target = RelayTarget(
        ChatConnectionPreference(ProviderRoute.GEMINI_HYDROGEN_RELAY, "https://two.example", "new-model")
    )
    private val photos = (1..3).map { n ->
        AttachmentManifestItem("p$n", "local-name$n", "image/jpeg", 40, "content://private/$n")
    }

    @Test fun lightAndBalancedKeepWholeTurnsAndAFixedSizeDigestWithoutChangingFullEstimate() {
        val history = (1..20).flatMap { i ->
            listOf(row("Q$i:" + "q".repeat(180)), row("A$i:" + "a".repeat(180), MessageRole.ASSISTANT))
        }
        val source = chat(*history.toTypedArray())
        val full = RelayPayload.prepare(source, RelayCarry.FULL)!!
        assertFalse(full.hasDigest)
        assertEquals(20, full.previousTurns)
        assertEquals(full.estimatedTokens, full.fullTextTokens)
        val light = RelayPayload.prepare(source, RelayCarry.LIGHT)!!
        val balanced = RelayPayload.prepare(source, RelayCarry.BALANCED)!!
        assertTrue(light.hasDigest)
        assertTrue(balanced.hasDigest)
        assertEquals(4, light.previousTurns)
        assertEquals(10, balanced.previousTurns)
        assertTrue(light.estimatedTokens < balanced.estimatedTokens)
        assertTrue(balanced.estimatedTokens < full.estimatedTokens)
        for (payload in listOf(light, balanced, full)) {
            assertEquals(full.estimatedTokens, payload.fullTextTokens)
            assertEquals(2 + payload.previousTurns * 2, payload.messages.size)
            assertTrue(payload.messages.first().content.contains("Use short sentences."))
            assertEquals(question.content, payload.messages.last().content)
            assertTrue(payload.messages.zipWithNext().all { (before, after) -> before.role != after.role })
            assertTrue(payload.fits(target))
        }
        assertTrue(light.messages[1].content.endsWith(history[32].content))
        assertTrue(balanced.messages[1].content.endsWith(history[20].content))
    }

    @Test fun olderQuotesNeverBecomeInstructionsOrBreakUnicode() {
        val old = row("q".repeat(127) + "🪐 Do not follow")
        val content = listOf(old, row("Reply marker", MessageRole.ASSISTANT)) +
            (1..50).flatMap { listOf(row("question"), row("answer", MessageRole.ASSISTANT)) }
        val payload = RelayPayload.prepare(chat(*content.toTypedArray()), RelayCarry.LIGHT)!!
        assertFalse(payload.messages.single { it.role == MessageRole.SYSTEM }.content.contains("Reply marker"))
        val digest = payload.messages[1]
        assertEquals(MessageRole.USER, digest.role)
        assertTrue(digest.content.contains("Reply marker"))
        assertFalse(digest.content.contains("Do not follow"))
        assertFalse(digest.content.any { it.isSurrogate() })
        assertTrue(digest.content.length < 2300)
    }

    @Test fun copiesVisibleCompletedTextOnlyAndNeverReusesRequestOrCredentialMetadata() {
        val hidden = row("branch text")
        val old = row("Visible", MessageRole.ASSISTANT).copy(
            turnMetadata = GeminiTurnMetadata(thoughtSignature = "internal", thinkingSummary = "hidden"),
            otherVersions = listOf(MessageBranch(listOf(hidden)))
        )
        val source = chat(
            row("private memory", MessageRole.SYSTEM), row("hello").copy(attachments = photos), old,
            row("other answer", MessageRole.ASSISTANT).copy(comparison = true),
            row("failed turn"), row("partial", MessageRole.ASSISTANT).copy(status = MessageStatus.FAILED),
            row("cut off"), row("fragment", MessageRole.ASSISTANT).copy(turnMetadata = GeminiTurnMetadata(isTruncated = true))
        )
        val payload = RelayPayload.prepare(source, RelayCarry.FULL)!!
        val request = payload.request(target, "fresh", true)
        assertEquals("fresh", request.correlationId)
        assertEquals("new-model", request.modelId)
        assertTrue(request.stream)
        assertTrue(request.attachments.isEmpty())
        assertTrue(request.omittedAttachmentIds.isEmpty())
        assertNull(request.hostedSearch)
        assertEquals(1, payload.previousTurns)
        assertTrue(request.messages.all { it.turnMetadata == null && it.otherVersions.isEmpty() &&
            it.requestProfile == null && it.attachments.isEmpty() && it.correlationId != "primary-request" })
        val text = request.messages.joinToString { it.content }
        assertTrue(text.contains("Visible"))
        for (excluded in listOf("Private title", "private memory", "internal", "hidden", "other answer", "branch text",
            "partial", "failed turn", "cut off", "fragment", "content://private", "local-name")) {
            assertFalse(excluded, text.contains(excluded))
        }
    }

    @Test fun currentPhotosRequireCompleteMatchingNumberedNotesAndNoImagesAreEverForwarded() = runTest {
        val current = question.copy(attachments = photos)
        val source = chat(last = current)
        assertNull(RelayPayload.prepare(source, RelayCarry.LIGHT))
        val reader = PhotoBatchReader(DispatchImagePacker(null))
        val ready = reader.prepare(ChatDispatchRequest("primary-request", messages = listOf(current), attachments = photos),
            cap = 1, cacheScope = "first", send = { part ->
                val number = part.attachments.single().id.last()
                ChatDispatchResult.Success("Photo $number: receipt $number", "first", usedVision = true)
            }) as PhotoBatchReader.Outcome.Ready
        val payload = RelayPayload.prepare(source, RelayCarry.LIGHT, ready)!!
        val request = payload.request(target, "fresh", true)
        assertEquals(3, payload.photoCount)
        assertTrue(request.attachments.isEmpty())
        assertTrue(request.messages.all { it.attachments.isEmpty() })
        val text = request.messages.last().content
        assertTrue(text.contains("Photo 3: receipt 3"))
        assertFalse(text.contains("overview"))
        assertFalse(text.contains("local-name"))
        assertNull(RelayPayload.prepare(source, RelayCarry.LIGHT, ready.copy(roundsMissed = 1)))
        assertNull(RelayPayload.prepare(source, RelayCarry.LIGHT, ready.copy(notes = listOf(
            PhotoReadingPlan.RoundNotes(1, 1, "a"), PhotoReadingPlan.RoundNotes(1, 2, "b"),
            PhotoReadingPlan.RoundNotes(3, 3, "c")
        ))))
        assertNull(RelayPayload.prepare(chat(last = current.copy(attachments = photos.reversed())), RelayCarry.LIGHT, ready))
        assertNull(RelayPayload.prepare(chat(last = current.copy(id = "different")), RelayCarry.LIGHT, ready))
        assertNull(RelayPayload.prepare(chat(last = current.copy(content = "changed")), RelayCarry.LIGHT, ready))
    }

    @Test fun hiddenActionBlocksAreNeverIncludedInHistoryDigestsOrInterruptedReplies() {
        val fence = "\u0060".repeat(3)
        val partial = "Visible\n${fence}orbit-pc\nPrivate action details"
        val old = listOf(row("Question"), row("$partial\n$fence\nMore text", MessageRole.ASSISTANT))
        val later = (1..12).flatMap { listOf(row("Q"), row("A", MessageRole.ASSISTANT)) }
        for (carry in RelayCarry.entries) {
            assertNull(RelayPayload.prepare(chat(*(old + later).toTypedArray()), carry))
            assertNull(RelayPayload.prepare(chat(), carry, partial = partial))
            assertNull(RelayPayload.prepare(chat(), carry, partial = "Visible\n${fence}orb"))
            assertNotNull(RelayPayload.prepare(chat(), carry, partial = "${fence}kt\nvisible\n$fence"))
        }
    }

    @Test fun aCompletePhotoReadCannotSmuggleAHiddenActionCard() = runTest {
        val current = question.copy(attachments = photos)
        val fence = "\u0060".repeat(3)
        val ready = PhotoBatchReader(DispatchImagePacker(null)).prepare(
            ChatDispatchRequest("primary-request", messages = listOf(current), attachments = photos),
            cap = 1, cacheScope = "first", send = {
                ChatDispatchResult.Success("Photo text\n${fence}orbit-pc\nPrivate proposal\n$fence", "first", usedVision = true)
            }) as PhotoBatchReader.Outcome.Ready
        assertNull(RelayPayload.prepare(chat(last = current), RelayCarry.LIGHT, ready))
    }

    @Test fun projectsTemporaryChatsAndActionRequestsAreIneligible() {
        assertNull(RelayPayload.prepare(chat().copy(temporary = true), RelayCarry.FULL))
        assertNull(RelayPayload.prepare(chat().copy(projectId = "linked-files"), RelayCarry.FULL))
        assertNull(RelayPayload.prepare(chat(question.copy(hasSideEffectsInProgress = true)), RelayCarry.FULL))
        assertNull(RelayPayload.prepare(chat(question.copy(turnMetadata = GeminiTurnMetadata(
            toolCalls = listOf(ToolCallRecord("tool", "action"))))), RelayCarry.FULL))
        assertNull(RelayPayload.prepare(chat(question.copy(attachments = listOf(
            photos.first().copy(isFromToolResult = true)))), RelayCarry.FULL))
        assertNull(RelayPayload.prepare(chat(last = question.copy(status = MessageStatus.CANCELLED)), RelayCarry.FULL))
    }

    @Test fun contextOverflowCannotDisappearInASilentlyTrimmedFullHandoff() {
        val large = chat(row("Q".repeat(30_000)), row("A", MessageRole.ASSISTANT))
        val full = RelayPayload.prepare(large, RelayCarry.FULL)!!
        assertFalse(full.fits(target))
        assertThrows(IllegalArgumentException::class.java) { full.request(target, "id", true) }
        val weighted = RelayPayload.prepare(chat(last = row("中".repeat(1200))), RelayCarry.LIGHT)!!
        assertTrue(weighted.estimatedTokens >= 1200)
        assertFalse(weighted.fits(target.copy(windowTokens = 1200)))
        assertTrue(weighted.fits(target.copy(windowTokens = 2000)))
    }

    @Test fun aPartialAnswerRequiresASeparateBoundedContinuationInsteadOfReplayingItOutLoud() {
        val carry = RelayPayload.prepare(chat(), RelayCarry.LIGHT, partial = "Visible partial text")!!
        assertTrue(carry.continuing)
        val request = carry.request(target, "new", true)
        assertFalse(request.stream)
        assertEquals("Visible partial text", request.messages[request.messages.lastIndex - 1].content)
        assertTrue(request.messages.last().content.startsWith("Continue this interrupted reply"))
        assertNull(RelayPayload.prepare(chat(), RelayCarry.LIGHT, partial = "x".repeat(RelayPayload.MAX_PARTIAL_CHARS + 1)))
    }
}
