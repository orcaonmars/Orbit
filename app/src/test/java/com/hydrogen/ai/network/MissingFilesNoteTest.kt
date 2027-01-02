package com.hydrogen.ai.network

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** A restored message whose files weren't in the backup says so in the request, and nowhere else. */
class MissingFilesNoteTest {
    private val note = "[Pagoda note: one or more photos or files from this message are not available. " +
        "Do not guess what they contained.]"
    private val file = AttachmentManifestItem("p", "receipt.jpg", "image/jpeg", 100, "")
    private val local = RelayConfig(baseUrl = "http://127.0.0.1:1234", modelId = "m")

    private fun row(text: String, role: MessageRole = MessageRole.USER, files: Int = 0) = ChatMessage(
        "$role-$text".take(40), "c", role, text, 1L, missingFiles = List(files) { file.copy(id = "p$it") })

    private fun reply(text: String) = row(text, MessageRole.ASSISTANT)
    private fun count(text: String) = text.split(note).size - 1

    private val restored = listOf(row("What is the total?", files = 2), reply("12 euros."), row("", files = 1),
        reply("A cat."), row("And the date?"))

    @Test fun everyApiFormatCarriesTheNoteInTheMessageThatLostItsFiles() = runTest {
        val checked = PreflightValidator.assess(restored, local)
        assertNull(checked.blockingError)
        assertEquals(listOf("What is the total?\n\n$note", "12 euros.", note, "A cat.", "And the date?"),
            checked.dispatchMessages.map { it.content })
        assertEquals("Notes are not photos", 0, checked.totalImageCount)
        assertTrue(checked.warnings.isEmpty())
        val request = ChatDispatchRequest("r", "m", checked.dispatchMessages, checked.includedImages)
        val chat = HttpGeminiHydrogenRelayBackend().buildPayload("m", false, request).body!!
        val bodies = mapOf(
            "chat completions" to chat.toString(),
            "responses" to OpenAiResponsesProtocol.inputItems(chat.getValue("messages").jsonArray).toString(),
            "anthropic" to HttpAnthropicMessagesBackend().buildPayload(request, "m", safe = true).body.toString(),
            "google" to HttpGoogleAiStudioBackend().buildPayload(request).body.toString()
        )
        for ((format, body) in bodies) {
            assertEquals(format, 2, count(body))
            assertFalse(format, body.contains("receipt.jpg"))
        }
    }

    @Test fun checkingARequestTwiceDoesNotRepeatTheNote() {
        val once = PreflightValidator.assess(restored, local).dispatchMessages
        assertEquals(once, PreflightValidator.assess(once, local).dispatchMessages)
    }

    @Test fun estimatesCountTheNoteAsTextAndNotAsPhotos() {
        val checked = PreflightValidator.assess(restored, local)
        val plain = PreflightValidator.assess(restored.map { it.copy(missingFiles = emptyList()) }, local)
        assertEquals(PreflightValidator.estimateMessageTokens(checked.dispatchMessages), checked.estimatedInputTokens)
        assertTrue(checked.estimatedInputTokens > plain.estimatedInputTokens)
        assertTrue(checked.estimatedInputTokens - plain.estimatedInputTokens < 100)
    }

    @Test fun messagesLeftOutOfALongChatAreNotMentioned() {
        val long = listOf(row("x".repeat(2000), files = 1), reply("y".repeat(2000)), row("Latest"))
        val sent = PreflightValidator.assess(long, local.copy(maxContextTokensBudget = 500)).dispatchMessages
        assertEquals(listOf("Latest"), sent.map { it.content })
    }

    @Test fun chatsWithoutMissingFilesAreSentAsTheyAre() {
        val chat = restored.map { it.copy(missingFiles = emptyList()) }
        val sent = PreflightValidator.assess(chat, local).dispatchMessages
        assertEquals(chat.size, sent.size)
        chat.zip(sent).forEach { (before, after) -> assertSame(before, after) }
    }

    @Test fun filesOnAReplyAreNeverSentSoTheyNeedNoNote() {
        val chat = listOf(row("Draw a cat"), row("Here it is", MessageRole.ASSISTANT, files = 1), row("Thanks"))
        val sent = PreflightValidator.assess(chat, local).dispatchMessages
        assertEquals(chat.map { it.content }, sent.map { it.content })
    }

    // Backup services

    private val target = RelayTarget(
        ChatConnectionPreference(ProviderRoute.GEMINI_HYDROGEN_RELAY, "https://two.example", "new-model"))
    private fun chat(messages: List<ChatMessage>) = Conversation("id", "Title", 1L, 2L, messages = messages)

    @Test fun aBackupServiceGetsTheNoteEvenWhenTheQuestionHadNoText() {
        val payload = RelayPayload.prepare(chat(restored), RelayCarry.FULL)!!
        assertEquals(listOf("What is the total?\n\n$note", "12 euros.", note, "A cat.", "And the date?"),
            payload.messages.drop(1).map { it.content })
        assertTrue(payload.fits(target))
        assertEquals(payload.messages, payload.request(target, "r", false).messages)
        assertEquals(0, payload.photoCount)
    }

    @Test fun aShortenedOlderQuestionKeepsItsWholeNoteOnce() {
        for (first in listOf("q".repeat(300), "Short", "")) {
            val turns = listOf(row(first, files = 1), reply("First")) +
                (1..12).flatMap { listOf(row("Q$it"), reply("A$it")) } + row("Now?")
            for (carry in RelayCarry.entries) {
                val text = RelayPayload.prepare(chat(turns), carry)!!.messages.joinToString("\n") { it.content }
                assertEquals("$carry ${first.length}", 1, count(text))
            }
        }
    }

    @Test fun anOlderQuestionLeftOutOfTheExcerptsIsNotMentioned() {
        val turns = (1..40).flatMap { listOf(row("Q$it", files = if (it == 5) 1 else 0), reply("A$it")) } + row("Now?")
        val text = RelayPayload.prepare(chat(turns), RelayCarry.LIGHT)!!.messages.joinToString("\n") { it.content }
        assertFalse(text.contains("Q5\n"))
        assertEquals(0, count(text))
    }
}
