package com.hydrogen.ai.network

import com.hydrogen.ai.model.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ContextRequestBuilderContractTest {
    private fun message(id: String, content: String, role: MessageRole = MessageRole.USER) = ChatMessage(id, id, role, content, 1L)
    @Test fun configBudgetAndSendableFilteringReachTheRealRequestBuilder() = runTest {
        val cases = listOf(
            RelayConfig(ProviderRoute.LOCAL_OFFLINE),
            RelayConfig(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT),
            RelayConfig(ProviderRoute.ANTHROPIC_MESSAGES),
            RelayConfig(ProviderRoute.ANTHROPIC_MESSAGES, "https://openrouter.ai/api"),
            RelayConfig(ProviderRoute.GEMINI_HYDROGEN_RELAY, "https://api.groq.com/openai"),
            RelayConfig(ProviderRoute.GEMINI_HYDROGEN_RELAY, "http://192.168.1.2:1234")
        )
        val history = listOf(message("sys", "SYSTEM_ONCE", MessageRole.SYSTEM), message("old", "x".repeat(30000)),
            message("answer", "Earlier answer", MessageRole.ASSISTANT),
            message("failed", "DO_NOT_SEND_FAILED", MessageRole.ASSISTANT).copy(status = MessageStatus.FAILED),
            message("blank", " ", MessageRole.ASSISTANT), message("new", "LATEST"))
        for (original in cases) {
            val config = original.copy(maxContextTokensBudget = 1000000)
            val preflight = PreflightValidator.assess(history, config)
            assertNull(config.toString(), preflight.blockingError)
            val small = config.route == ProviderRoute.LOCAL_OFFLINE || config.baseUrl.startsWith("http://192")
            assertEquals(config.toString(), if (small) listOf("sys", "new") else listOf("sys", "old", "answer", "new"), preflight.dispatchMessages.map { it.id })
            val request = ChatDispatchRequest("synthetic", "fixture", preflight.dispatchMessages, preflight.includedImages, preflight.omittedAttachmentIds)
            val body = HttpGeminiHydrogenRelayBackend().buildPayload("fixture", false, request).body!!
            val messages = body.getValue("messages").jsonArray.map { it.jsonObject }
            assertEquals(preflight.dispatchMessages.map { it.content }, messages.map { it.getValue("content").jsonPrimitive.content })
            assertEquals(1, messages.count { it.getValue("role").jsonPrimitive.content == "system" })
            assertFalse(body.toString().contains("DO_NOT_SEND_FAILED"))
        }
    }

    @Test fun extractedDocumentTextIsCountedBeforeTrimmingAndEncodedAsText() = runTest {
        // PDF/DOCX import appends formatForDraft output to content. Scanned PDF pages use image manifests.
        val document = FileAttachPolicy.formatForDraft("synthetic.docx", "d".repeat(20000), false)
        val history = listOf(message("old", "x".repeat(6000)), message("answer", "y".repeat(5000), MessageRole.ASSISTANT), message("document", document))
        val preflight = PreflightValidator.assess(history, RelayConfig(baseUrl = "http://localhost:1234", maxContextTokensBudget = 100000))
        assertNull(preflight.blockingError)
        assertEquals(listOf("document"), preflight.dispatchMessages.map { it.id })
        assertTrue(preflight.includedImages.isEmpty())
        val body = HttpGeminiHydrogenRelayBackend().buildPayload("fixture", false,
            ChatDispatchRequest("synthetic", "fixture", preflight.dispatchMessages, emptyList())).body!!
        assertEquals(document, body.getValue("messages").jsonArray.single().jsonObject.getValue("content").jsonPrimitive.content)
        val rawDocument = AttachmentManifestItem("doc", "synthetic.pdf", "application/pdf", 42L, "file:/synthetic")
        val blocked = PreflightValidator.assess(listOf(message("raw", "Question").copy(attachments = listOf(rawDocument))), RelayConfig())
        assertEquals(ProviderErrorCategory.PREFLIGHT_BLOCKED, blocked.blockingError?.category)
    }
}
