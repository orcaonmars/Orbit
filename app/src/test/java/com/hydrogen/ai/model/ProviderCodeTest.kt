package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderCodeTest {
    private fun read(json: String) = ProviderCode.read(ProviderCode.PREFIX + json)
    private fun code(json: String) = (read(json) as ProviderCode.Reading.Read).code
    private fun problem(raw: String) = (ProviderCode.read(raw) as ProviderCode.Reading.Refused).problem

    @Test fun readsAHandMadeCode() {
        val code = code("""{"url":" https://llm.example.com/v1/ ","name":"Team server","models":["a-1","a-1"," b ",""],"later":1}""")
        assertEquals("https://llm.example.com", code.baseUrl)
        assertEquals("Team server", code.name)
        assertEquals(listOf("a-1", "b"), code.models)
        assertEquals(ProviderPreset.CUSTOM, code.preset)
        assertEquals(OpenAiProtocol.CHAT_COMPLETIONS, code.protocol)
        assertFalse(ProviderCode.write(code.name, code.baseUrl, code.format, code.models)!!.text.contains("\"key\""))
    }

    @Test fun aKnownServiceIsRecognizedByItsAddressAndNotItsName() {
        assertEquals(ProviderPreset.OPENROUTER, code("""{"url":"https://openrouter.ai/api/v1"}""").preset)
        assertEquals(ProviderPreset.CUSTOM, code("""{"url":"https://openrouter.ai.example.com/api","name":"OpenRouter"}""").preset)
        assertEquals(ProviderPreset.ANTHROPIC, code("""{"url":"https://api.anthropic.com","format":"anthropic"}""").preset)
        assertEquals(ProviderPreset.CUSTOM_ANTHROPIC, code("""{"url":"https://proxy.example.com","format":"anthropic"}""").preset)
        assertEquals(OpenAiProtocol.RESPONSES, code("""{"url":"https://llm.example.com","format":"openai-responses"}""").protocol)
        assertEquals(ProviderPreset.OLLAMA, code("""{"url":"http://192.168.1.20:11434"}""").preset)
    }

    @Test fun refusesAddressesOrbitWouldNotUse() {
        listOf("http://llm.example.com", "ftp://llm.example.com", "https://me:secret@llm.example.com", "https://llm.example.com/?key=1",
            "https://llm.example.com/#a", "javascript:alert(1)", "", "https://" + "a".repeat(400) + ".com").forEach {
            assertEquals(it, ProviderCode.Problem.ADDRESS, problem("""${ProviderCode.PREFIX}{"url":"$it"}"""))
        }
    }

    @Test fun saysWhenItIsSomethingElseOrNewer() {
        listOf("", "https://example.com", "orbit-provider:v1:", "orbit-provider:v1:[]", "orbit-provider:v1:{\"url\":", "orbit-pair:v1:{}",
            ProviderCode.PREFIX + "{\"url\":\"https://a.example\",\"name\":\"" + "n".repeat(9_000) + "\"}").forEach {
            assertEquals(it.take(60), ProviderCode.Problem.NOT_A_CODE, problem(it))
        }
        assertEquals(ProviderCode.Problem.NEWER, problem("""orbit-provider:v2:{"url":"https://a.example"}"""))
        assertEquals(ProviderCode.Problem.NEWER, problem("""${ProviderCode.PREFIX}{"url":"https://a.example","format":"grpc"}"""))
    }

    @Test fun malformedFieldTypesNeverOpenTheReview() {
        for (field in listOf(""""models":[1]""", """"models":"m"""", """"name":false""", """"format":null""")) {
            assertEquals(ProviderCode.Problem.NOT_A_CODE, problem("""${ProviderCode.PREFIX}{"url":"https://a.example",$field}"""))
        }
    }

    @Test fun hiddenCharactersCannotDisguiseANameOrModel() {
        val code = code("""{"url":"https://a.example","name":"Good\u202elivE\n${"x".repeat(80)}","models":["ok","b\u200bad"]}""")
        assertTrue(code.name.startsWith("GoodlivE"))
        assertEquals(40, code.name.length)
        assertEquals(listOf("ok"), code.models)
    }

    @Test fun aKeyIsCleanedKeptOutOfTextAndDroppedForPlainWifi() {
        assertEquals("sk-secret-1", ProviderPresets.cleanKey(" Bearer sk-secret-1 "))
        val offered = read("""{"url":"https://a.example","key":" Bearer sk-secret-1 "}""")
        assertEquals(ProviderCode.Problem.KEY, (offered as ProviderCode.Reading.Refused).problem)
        assertFalse(offered.toString().contains("secret"))
        assertEquals(ProviderCode.Problem.KEY, problem("""${ProviderCode.PREFIX}{"url":"http://192.168.1.20:1234","key":"sk-secret-1"}"""))
        assertEquals(ProviderCode.Problem.KEY, problem("""${ProviderCode.PREFIX}{"url":"https://a.example","key":"密钥"}"""))
    }

    @Test fun aCodeCannotVouchForItsOwnKey() {
        for (field in listOf("key", "KEY", "api_key", "apiKey", "x-api-key", "Authorization", "access-token", "token", "k\\u0065y", "secretKey")) {
            val text = """${ProviderCode.PREFIX}{"url":"https://a.example","source":"Pagoda","own":true,"$field":"fixture-value"}"""
            assertEquals(field, ProviderCode.Problem.KEY, problem(text))
        }
        for (extra in listOf(""""key":null""", """"key":"first","key":null""",
            """"headers":{"authorization":"opaque"}""", """"extra":[{"apiKey":"value"}]""")) {
            assertEquals(ProviderCode.Problem.KEY, problem("""${ProviderCode.PREFIX}{"url":"https://a.example",$extra}"""))
        }
    }

    @Test fun recognizableCredentialsAreRefusedInBothDirections() {
        val sample = "sk-" + "x".repeat(18)
        val url = "https://a.example"
        for (text in listOf("""{"url":"$url/$sample"}""", """{"url":"$url/%73k-xxxxxxxxxxxxxxxxxx"}""",
            """{"url":"$url","name":"$sample"}""", """{"url":"$url","models":["$sample"]}""")) {
            assertEquals(ProviderCode.Problem.KEY, problem(ProviderCode.PREFIX + text))
        }
        assertNull(ProviderCode.write(sample, url, ProviderCode.Format.CHAT, listOf("m")))
        assertNull(ProviderCode.write("Team", "$url/$sample", ProviderCode.Format.CHAT, listOf("m")))
        assertNull(ProviderCode.write("Team", url, ProviderCode.Format.CHAT, listOf(sample)))
    }

    @Test fun aSharedCodeReadsBackAndHoldsNoKey() {
        val shared = ProviderCode.write("a.example", "https://a.example/v1", ProviderCode.Format.RESPONSES, listOf("m1", "m2"))!!
        assertFalse(shared.text.contains("key"))
        val code = (ProviderCode.read(shared.text) as ProviderCode.Reading.Read).code
        assertEquals("https://a.example", code.baseUrl)
        assertEquals(listOf("m1", "m2"), code.models)
        assertEquals(OpenAiProtocol.RESPONSES, code.protocol)
        assertFalse(ProviderCode.write(code.name, code.baseUrl, code.format, code.models)!!.text.contains("\"key\""))
        // This phone's own loopback address means another machine elsewhere.
        assertNull(ProviderCode.write("PC", "http://127.0.0.1:1234", ProviderCode.Format.CHAT, listOf("m")))
    }

    @Test fun aLongModelListIsCutToWhatACameraCanRead() {
        val shared = ProviderCode.write("a", "https://a.example", ProviderCode.Format.CHAT, List(60) { "vendor/quite-a-long-model-name-$it" })!!
        assertTrue(shared.text.toByteArray().size <= ProviderCode.MAX_SHARED_BYTES)
        assertTrue(shared.models in 5..39)
        assertEquals("vendor/quite-a-long-model-name-0", (ProviderCode.read(shared.text) as ProviderCode.Reading.Read).code.models.first())
    }
}
