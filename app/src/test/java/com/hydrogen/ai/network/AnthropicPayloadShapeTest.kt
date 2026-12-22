package com.hydrogen.ai.network

import com.hydrogen.ai.data.EncodedImagePayload
import com.hydrogen.ai.data.ImageLoadResult
import com.hydrogen.ai.data.ImagePayloadLoader
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderErrorCategory
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Messages API body: where instructions go, image blocks, turn merging, thinking and reply length. */
class AnthropicPayloadShapeTest {

    private val loader = object : ImagePayloadLoader {
        override suspend fun loadImage(localUri: String, expectedMimeType: String): ImageLoadResult = when {
            localUri.endsWith(".heic") -> ImageLoadResult.Success(EncodedImagePayload("image/heic", "HHHH", 4L))
            localUri.endsWith(".jpg") -> ImageLoadResult.Success(EncodedImagePayload("image/jpg", "JJJJ", 4L))
            else -> ImageLoadResult.Success(EncodedImagePayload("image/png", "PPPP", 4L))
        }
    }

    private fun photo(id: String, ext: String) = AttachmentManifestItem(
        id = id, displayName = "$id.$ext", mimeType = "image/$ext", sizeBytes = 4L, localUri = "file:///$id.$ext"
    )

    private fun msg(id: String, role: MessageRole, text: String, vararg photos: AttachmentManifestItem) =
        ChatMessage(id = id, correlationId = id, role = role, content = text, createdAtEpochMs = 1L,
            attachments = photos.toList())

    private fun request(vararg messages: ChatMessage, omitted: Set<String> = emptySet()) = ChatDispatchRequest(
        correlationId = "c", modelId = "m", messages = messages.toList(), attachments = emptyList(),
        omittedAttachmentIds = omitted
    )

    private fun JsonObject.turns() = getValue("messages").jsonArray.map { it.jsonObject }

    private fun JsonObject.role() = getValue("role").jsonPrimitive.content

    private fun JsonObject.blocks() = getValue("content").jsonArray.map { it.jsonObject }

    private fun JsonObject.type() = getValue("type").jsonPrimitive.content

    private fun JsonObject.text() = getValue("text").jsonPrimitive.content

    @Test
    fun everySystemMessageGoesIntoTheTopLevelSystemFieldAndNeverIntoMessages() = runTest {
        val built = HttpAnthropicMessagesBackend().buildPayload(
            request(
                msg("s1", MessageRole.SYSTEM, "Rule one"),
                msg("s2", MessageRole.SYSTEM, "   "),
                msg("u1", MessageRole.USER, "Hi"),
                msg("s3", MessageRole.SYSTEM, "Rule two")
            ),
            "claude-3-haiku-20240307", safe = false
        )
        assertNull(built.error)
        val body = built.body!!
        assertEquals("Rule one\n\nRule two", body.getValue("system").jsonPrimitive.content)
        val turns = body.turns()
        assertEquals(1, turns.size)
        assertEquals("user", turns[0].role())
        assertEquals(listOf("Hi"), turns[0].blocks().map { it.text() })
        // Older models: no thinking setting and the 4,096-token reply cap.
        assertFalse(body.containsKey("thinking"))
        assertEquals(4_096, body.getValue("max_tokens").jsonPrimitive.int)
        assertEquals(4_096, built.maxTokens)
        assertFalse(built.sentThinking)

        val noSystem = HttpAnthropicMessagesBackend().buildPayload(
            request(msg("u1", MessageRole.USER, "Hi")), "claude-3-haiku-20240307", safe = false
        ).body!!
        assertFalse(noSystem.containsKey("system"))
    }

    @Test
    fun photosGoAsNumberedBase64ImageBlocksBeforeTheTextAndOmittedOnesStayOut() = runTest {
        val built = HttpAnthropicMessagesBackend(loader).buildPayload(
            request(
                msg("u1", MessageRole.USER, "What is this?", photo("a", "jpg"), photo("b", "png")),
                omitted = setOf("b")
            ),
            "claude-opus-5-5", safe = false
        )
        assertNull(built.error)
        assertTrue(built.usedVision)
        val all = built.body!!.turns().single().blocks()
        assertEquals("Photo 1:", all.first().text())
        val blocks = all.drop(1)
        assertEquals(listOf("image", "text"), blocks.map { it.type() })
        val source = blocks[0].getValue("source").jsonObject
        assertEquals("base64", source.getValue("type").jsonPrimitive.content)
        // "image/jpg" is a common mislabel; the format only names image/jpeg.
        assertEquals("image/jpeg", source.getValue("media_type").jsonPrimitive.content)
        assertEquals("JJJJ", source.getValue("data").jsonPrimitive.content)
        assertEquals("What is this?", blocks[1].text())
        assertFalse(built.body.toString().contains("PPPP"))
    }

    @Test
    fun anUnreadableImageTypeBlocksTheCurrentMessageButIsOnlyNotedInAnEarlierOne() = runTest {
        val backend = HttpAnthropicMessagesBackend(loader)
        val current = backend.buildPayload(
            request(msg("u1", MessageRole.USER, "Look", photo("pic", "heic"))), "claude-opus-5-5", safe = false
        )
        assertNull(current.body)
        assertEquals(ProviderErrorCategory.BAD_REQUEST_400, current.error!!.category)
        assertTrue(current.error!!.userMessage.contains("pic.heic"))
        assertEquals("unsupported image type image/heic", current.error!!.technicalDetail)

        val later = backend.buildPayload(
            request(
                msg("u1", MessageRole.USER, "Old", photo("pic", "heic")),
                msg("a1", MessageRole.ASSISTANT, "Seen."),
                msg("u2", MessageRole.USER, "And now?")
            ),
            "claude-opus-5-5", safe = false
        )
        assertNull(later.error)
        assertFalse(later.usedVision)
        val first = later.body!!.turns()[0].blocks()
        assertEquals(listOf("Old", HistoryImages.LEFT_OUT_NOTE), first.map { it.text() })
        assertFalse(later.body.toString().contains("HHHH"))
    }

    @Test
    fun photoWithoutAnImageLoaderIsAnErrorButAssistantAttachmentsAreNeverLoaded() = runTest {
        val noLoader = HttpAnthropicMessagesBackend().buildPayload(
            request(msg("u1", MessageRole.USER, "Look", photo("p", "png"))), "claude-opus-5-5", safe = false
        )
        assertEquals("no image loader", noLoader.error!!.technicalDetail)

        val replyWithFile = HttpAnthropicMessagesBackend().buildPayload(
            request(
                msg("u1", MessageRole.USER, "Hi"),
                msg("a1", MessageRole.ASSISTANT, "Here", photo("p", "png")),
                msg("u2", MessageRole.USER, "Ok")
            ),
            "claude-opus-5-5", safe = false
        )
        assertNull(replyWithFile.error)
        assertEquals(listOf("user", "assistant", "user"), replyWithFile.body!!.turns().map { it.role() })
        assertFalse(replyWithFile.body.toString().contains("\"image\""))
    }

    @Test
    fun sameRoleTurnsMergeAndTheChatStartsAndEndsWithThePerson() = runTest {
        val built = HttpAnthropicMessagesBackend().buildPayload(
            request(
                msg("a0", MessageRole.ASSISTANT, "Welcome"),
                msg("u1", MessageRole.USER, "One"),
                msg("a1", MessageRole.ASSISTANT, "First part  \n"),
                msg("a2", MessageRole.ASSISTANT, "Second part"),
                msg("u2", MessageRole.USER, "Two  "),
                msg("u3", MessageRole.USER, "   "),
                msg("a3", MessageRole.ASSISTANT, "Trailing")
            ),
            "claude-opus-5-5", safe = false
        )
        val turns = built.body!!.turns()
        assertEquals(listOf("user", "assistant", "user"), turns.map { it.role() })
        assertEquals(listOf("One"), turns[0].blocks().map { it.text() })
        // Earlier replies lose trailing whitespace (the format refuses it); the person's own text is sent as typed.
        assertEquals(listOf("First part", "Second part"), turns[1].blocks().map { it.text() })
        assertEquals(listOf("Two  "), turns[2].blocks().map { it.text() })
        assertFalse(built.body.toString().contains("Welcome"))
        assertFalse(built.body.toString().contains("Trailing"))
    }

    @Test
    fun anEmptyReplyBetweenTwoQuestionsDoesNotLeaveTwoUserTurnsInARow() = runTest {
        val built = HttpAnthropicMessagesBackend().buildPayload(
            request(
                msg("u1", MessageRole.USER, "First"),
                msg("a1", MessageRole.ASSISTANT, "   "),
                msg("u2", MessageRole.USER, "Second")
            ),
            "claude-opus-5-5", safe = false
        )
        val turns = built.body!!.turns()
        assertEquals(1, turns.size)
        assertEquals(listOf("First", "Second"), turns[0].blocks().map { it.text() })
    }

    @Test
    fun thinkingAndReplyLengthFollowTheModelEffortAndSafeMode() = runTest {
        val backend = HttpAnthropicMessagesBackend()
        val req = request(msg("u1", MessageRole.USER, "Hi"))

        val plain = backend.buildPayload(req, "claude-opus-5-5", safe = false)
        val thinking = plain.body!!.getValue("thinking").jsonObject
        assertEquals("adaptive", thinking.getValue("type").jsonPrimitive.content)
        assertEquals("summarized", thinking.getValue("display").jsonPrimitive.content)
        assertFalse(plain.body!!.containsKey("output_config"))
        assertEquals(16_000, plain.body!!.getValue("max_tokens").jsonPrimitive.int)
        assertTrue(plain.sentThinking)

        val xhigh = backend.buildPayload(req, "claude-opus-5-5", safe = false, effort = "xhigh")
        assertEquals(32_000, xhigh.maxTokens)
        assertEquals(32_000, xhigh.body!!.getValue("max_tokens").jsonPrimitive.int)

        val high = backend.buildPayload(req, "claude-opus-5-5", safe = false, effort = "high")
        assertEquals(16_000, high.maxTokens)
        assertEquals("high", high.body!!.getValue("output_config").jsonObject.getValue("effort").jsonPrimitive.content)

        val safe = backend.buildPayload(req, "claude-opus-5-5", safe = true, effort = "max")
        assertEquals(HttpAnthropicMessagesBackend.SAFE_MAX_TOKENS, safe.maxTokens)
        assertFalse(safe.sentThinking)
        assertFalse(safe.body!!.containsKey("thinking"))
        assertFalse(safe.body!!.containsKey("output_config"))

        // A model without adaptive thinking never gets an effort setting, and effort does not raise its reply length.
        val older = backend.buildPayload(req, "claude-sonnet-4-5", safe = false, effort = "max")
        assertFalse(older.sentThinking)
        assertEquals(HttpAnthropicMessagesBackend.DEFAULT_MAX_TOKENS, older.maxTokens)
        assertFalse(older.body!!.containsKey("thinking"))
        assertFalse(older.body!!.containsKey("output_config"))
        assertEquals("claude-sonnet-4-5", older.body!!.getValue("model").jsonPrimitive.content)
    }
}
