package com.hydrogen.ai.model

import com.hydrogen.ai.data.decode
import com.hydrogen.ai.data.ChatBackupCodec
import com.hydrogen.ai.data.encode
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ChatConnectionPreferenceTest {
    @Test fun restoringSelectionNeverCopiesCredentialsOrForeignCatalog() {
        val a = RelayConfig(baseUrl = "https://a.example", modelId = "a", rememberTokenInKeystore = true)
        val b = RelayConfig(baseUrl = "https://openrouter.ai/api", modelId = "b",
            openRouterReasoningModels = setOf("b"), rememberTokenInKeystore = false)
        val restored = ChatConnectionPreference.capture(a)!!.applyTo(b)!!
        assertEquals("https://a.example", restored.effectiveBaseUrl)
        assertEquals("a", restored.modelId)
        assertFalse(restored.rememberTokenInKeystore)
        assertTrue(restored.openRouterReasoningModels.isEmpty())
        assertNull(ChatConnectionPreference.capture(a.copy(baseUrl = "https://fixture@a.example")))
        assertNull(ChatConnectionPreference.capture(a.copy(baseUrl = "https://a.example?choice=first")))
        assertNull(ChatConnectionPreference.capture(a.copy(baseUrl = "http://public.example")))
    }

    @Test fun backupsCannotExportOrImportLocalEndpointChoices() {
        val preference = ChatConnectionPreference.capture(RelayConfig(baseUrl = "https://private.example", modelId = "a"))!!
        val chat = Conversation("id", "Title", 1, 2, messages = listOf(
            ChatMessage(id = "m", correlationId = "c", role = MessageRole.USER, content = "Hi", createdAtEpochMs = 1)
        ), preferredConnection = preference)
        val exported = ChatBackupCodec.encode(listOf(chat), 3)
        assertFalse(exported.contains("private.example"))
        val crafted = Json.encodeToString(com.hydrogen.ai.data.ChatBackup(conversations = listOf(chat)))
        val decoded = ChatBackupCodec.decode(crafted) as ChatBackupCodec.DecodeResult.Success
        assertNull(decoded.conversations.single().preferredConnection)
        val local = Json.decodeFromString<Conversation>(Json.encodeToString(chat))
        assertEquals(preference, local.preferredConnection)
    }
    @Test fun restoresProtocolAfterSwitchingToAnotherProviderAndLegacyDefaults() {
        val responses = RelayConfig(baseUrl = "https://responses.example", modelId = "m", openAiProtocol = OpenAiProtocol.RESPONSES)
        val completions = RelayConfig(baseUrl = "https://completions.example", modelId = "m", openAiProtocol = OpenAiProtocol.CHAT_COMPLETIONS)
        val saved = ChatConnectionPreference.capture(responses)!!
        val persisted = Json.decodeFromString<ChatConnectionPreference>(Json.encodeToString(saved))
        assertEquals(OpenAiProtocol.RESPONSES, persisted.applyTo(completions)!!.openAiProtocol)
        assertEquals(OpenAiProtocol.CHAT_COMPLETIONS, ChatConnectionPreference.capture(completions)!!.applyTo(responses)!!.openAiProtocol)
        val legacy = Json.decodeFromString<ChatConnectionPreference>("""{"route":"GEMINI_HYDROGEN_RELAY","baseUrl":"https://old.example","modelId":"m"}""")
        assertEquals(OpenAiProtocol.CHAT_COMPLETIONS, legacy.applyTo(responses)!!.openAiProtocol)
    }

    @Test fun preservesReasoningCatalogForSameEndpointAndDropsForDifferentPathCase() {
        val global = RelayConfig(
            baseUrl = "https://openrouter.ai/api",
            modelId = "m",
            openRouterReasoningModels = setOf("m")
        )
        val sameHostDifferentCase = ChatConnectionPreference.capture(
            RelayConfig(baseUrl = "HTTPS://OPENROUTER.AI/api", modelId = "m")
        )!!
        assertEquals(setOf("m"), sameHostDifferentCase.applyTo(global)!!.openRouterReasoningModels)
        val differentPathCase = ChatConnectionPreference.capture(
            RelayConfig(baseUrl = "https://openrouter.ai/Api", modelId = "m")
        )!!
        assertTrue(differentPathCase.applyTo(global)!!.openRouterReasoningModels.isEmpty())
    }

    @Test fun rejectsNonNormalizedPersistedPreferenceInsteadOfApplyingIt() {
        val global = RelayConfig(baseUrl = "https://global.example", modelId = "g")
        fun decode(json: String) = Json.decodeFromString<ChatConnectionPreference>(json)
        val normalized = decode("""{"route":"GEMINI_HYDROGEN_RELAY","baseUrl":"https://a.example","modelId":"m"}""")
        val applied = normalized.applyTo(global)!!
        assertEquals("https://a.example", applied.effectiveBaseUrl)
        assertEquals("m", applied.modelId)
        assertNull(decode("""{"route":"GEMINI_HYDROGEN_RELAY","baseUrl":"https://a.example","modelId":" m "}""").applyTo(global))
        assertNull(decode("""{"route":"GEMINI_HYDROGEN_RELAY","baseUrl":"https://a.example/","modelId":"m"}""").applyTo(global))
        assertNull(decode("""{"route":"GEMINI_HYDROGEN_RELAY","baseUrl":"https://a.example","modelId":"m","webSearchEnabled":true}""").applyTo(global))
        assertNull(decode("""{"route":"GEMINI_HYDROGEN_RELAY","baseUrl":"https://a.example#frag","modelId":"m"}""").applyTo(global))
    }

}
