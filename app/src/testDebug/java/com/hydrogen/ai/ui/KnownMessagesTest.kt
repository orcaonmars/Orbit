package com.hydrogen.ai.ui

import com.hydrogen.ai.R
import com.hydrogen.ai.desktop.DESK_TURNED_AWAY
import com.hydrogen.ai.desktop.deskProblemCopy
import com.hydrogen.ai.model.PersonaShareCodec
import com.hydrogen.ai.model.PhotoReadingPlan
import com.hydrogen.ai.model.PromptPackCodec
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SharedPersona
import com.hydrogen.ai.network.HttpGeminiHydrogenRelayBackend
import com.hydrogen.ai.network.SseStreamReader
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Messages the code writes in English must reach a Chinese phone in Chinese. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN")
class KnownMessagesTest {
    private val app = RuntimeEnvironment.getApplication()
    private val copy = ProviderCopy(app, app.resources)
    private val han = Regex("\\p{IsHan}")

    private fun assertChinese(message: String) =
        assertTrue("Still in English: $message", han.containsMatchIn(copy.message(message)))

    @Test fun repliesThatFailAreExplainedInChinese() {
        for (service in listOf(null, "DeepSeek")) {
            assertChinese(SseStreamReader.emptyReplyMessage(service))
            assertChinese(SseStreamReader.filteredMessage(service))
            assertChinese(SseStreamReader.unreadableReplyMessage(service))
        }
        assertEquals("DeepSeek 返回了空回复。请点「重试」，或换一个模型。", copy.message(SseStreamReader.emptyReplyMessage("DeepSeek")))
    }

    @Test fun connectionProblemsAreExplainedInChinese() {
        assertChinese(HttpGeminiHydrogenRelayBackend.NOT_CONNECTED_MESSAGE)
        assertChinese(HttpGeminiHydrogenRelayBackend.WIFI_KEY_REFUSED_MESSAGE)
        assertChinese(HttpGeminiHydrogenRelayBackend.wifiUnreachableMessage("http://192.168.1.20:1234"))
        assertEquals(app.getString(R.string.say_needs_token) + app.getString(R.string.ui_your_message_is_saved),
            copy.message(HttpGeminiHydrogenRelayBackend.NEEDS_TOKEN_MESSAGE))
    }

    @Test fun anAssistantThatCantBeSavedSaysWhyInChinese() {
        val good = SharedPersona(name = "A", tagline = "", instructions = "b", greeting = "", starters = emptyList())
        val long = "x".repeat(20_000)
        listOf(
            good.copy(name = ""), good.copy(name = long), good.copy(tagline = long), good.copy(instructions = ""),
            good.copy(instructions = long), good.copy(greeting = long)
        ).forEach { assertChinese(PersonaShareCodec.validate(it).exceptionOrNull()!!.message!!) }
        assertChinese(PersonaShareCodec.decode("hello").exceptionOrNull()!!.message!!)
    }

    @Test fun aPromptPackThatCantBeReadSaysWhyInChinese() {
        fun pack(prompts: String) = PromptPackCodec.PREFIX +
            java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"prompts":[$prompts]}""".toByteArray())
        fun prompt(title: String, text: String) = """{"title":"$title","text":"$text"}"""
        listOf(
            "hello", "orbit-prompts:v9:abc", PromptPackCodec.PREFIX, PromptPackCodec.PREFIX + "!!", pack(""),
            pack(List(PromptPackCodec.MAX_PROMPTS + 1) { prompt("a", "b") }.joinToString(",")),
            pack(prompt("x".repeat(PromptPackCodec.MAX_TITLE + 1), "b")), pack(prompt("a", "")),
            pack(prompt("a", "x".repeat(PromptPackCodec.MAX_TEXT + 1)))
        ).forEach { assertChinese(PromptPackCodec.decode(it).exceptionOrNull()!!.message!!) }
    }

    @Test fun whyVoiceChatEndedOrAPhoneModelIsMissingIsInChinese() {
        assertChinese("This send needs your OK first, so voice chat ended.")
        assertChinese(buildBaselineReadiness(RelayConfig(route = ProviderRoute.LOCAL_OFFLINE), hasToken = false).statusDetail)
    }

    @Test fun photosOverTheLimitAreExplainedInChinese() {
        assertChinese(stagedOverLimitText(3, 0, 0, 0, 0))
        for (dropped in listOf(0, 5)) for (sheets in 1..2) {
            val text = copy.message(stagedOverLimitText(50, 5, 0, sheets, dropped))
            assertTrue(text, han.containsMatchIn(text) && "grid" !in text && "more" !in text)
        }
    }

    @Test fun readingPhotosInRoundsIsExplainedInChinese() {
        for (cap in listOf(1, 5)) for (total in listOf(2 * cap, 8 * cap)) {
            val text = copy.message(PhotoReadingPlan.trayText(total, cap, 2))
            assertTrue(text, han.containsMatchIn(text) && "round" !in text)
        }
    }

    @Test fun anAddressThatCantWorkSaysWhyInChinese() {
        listOf("", "a b", "ftp://pc", "http://", "http://[::1", "pc:99999", "pc:x", "http://example.com:80").forEach {
            assertChinese(CompanionPairingSheetHelper.validateBaseUrl(it)!!)
        }
    }

    @Test fun whatTheComputerRefusesIsExplainedInChinese() {
        assertTrue(han.containsMatchIn(deskProblemCopy(app.resources, DESK_TURNED_AWAY)))
        // Every sentence the phone itself writes for a refusal or a failed pairing, read from the code.
        val desk = File("src/main/java/com/hydrogen/ai/desktop")
        val said = listOf("DeskClient.kt", "DeskWire.kt").flatMap { name ->
            Regex("(?:-> |DeskRefusal\\(\\s*|DeskFailure\\()\"([A-Z][^\"$]+\\.)\"").findAll(File(desk, name).readText())
                .map { it.groupValues[1] }
        }
        assertTrue("Only ${said.size} sentences found", said.size >= 20)
        val english = said.filterNot { han.containsMatchIn(deskProblemCopy(app.resources, it)) }
        assertEquals(emptyList<String>(), english)
    }

    @Test fun aListedMessageStillMatchesTheCode() {
        val english = app.createConfigurationContext(
            android.content.res.Configuration(app.resources.configuration).apply { setLocale(Locale.US) }).resources
        for (id in KnownMessages.whole) assertEquals(app.getString(id), copy.message(english.getString(id)))
        // A sentence split over lines in the code counts as one.
        val code = File("src/main/java/com/hydrogen/ai").walk().filter { it.extension == "kt" }
            .joinToString("\n") { it.readText() }.replace(Regex("\"\\s*\\+\\s*\""), "").replace("\\\"", "\"").replace('’', '\'')
        val gone = KnownMessages.whole.map { english.getString(it).replace('’', '\'') }.filterNot { it in code }
        assertEquals(emptyList<String>(), gone)
    }

    @Test fun aCurlyApostropheMakesNoDifference() {
        assertEquals(app.getString(R.string.say_pc_models_here), copy.message("Models on your PC can’t be used here. Pick another model."))
    }

    @Test fun whatAServiceSaysItselfIsLeftAlone() {
        assertEquals("Model overloaded, sorry.", copy.message("Model overloaded, sorry."))
    }
}
