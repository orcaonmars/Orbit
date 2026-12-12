package com.hydrogen.ai.network

import com.hydrogen.ai.model.GroundingSources
import com.hydrogen.ai.model.ProviderErrorCategory
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class WebSearchResponsesTest {
    private val citation = """{"type":"url_citation","title":"A guide","url":"https://News.Example/a(b)","start_index":0,"end_index":6}"""
    private val part = """{"type":"output_text","text":"🌍 News today.","annotations":[$citation]}"""
    private val item = """{"type":"message","role":"assistant","content":[$part]}"""
    private val search = """{"type":"web_search_call","status":"completed","action":{"query":"private query"}}"""
    private val response = """{"status":"completed","output":[$search,$item],"usage":{"input_tokens":10,"output_tokens":5}}"""

    @Test fun optInAddsOnlyTheHostedToolAndDoesNotDuplicateHistoryOrUploadLocation() {
        val input = Json.parseToJsonElement("""[{"role":"user","content":"recent news"}]""") as JsonArray
        val normal = OpenAiResponsesProtocol.requestBody("gpt-5", true, input, null, "low")
        val web = OpenAiResponsesProtocol.requestBody("gpt-5", true, input, null, "low", webSearch = true)
        assertEquals(normal, web - "tools" - "tool_choice")
        assertFalse(normal.containsKey("tools"))
        assertEquals("""[{"type":"web_search"}]""", web["tools"].toString())
        assertEquals("auto", web.getValue("tool_choice").jsonPrimitive.content)
        assertEquals("false", web.getValue("store").jsonPrimitive.content)
        assertEquals(input, web["input"])
    }

    private fun json(body: String = response, search: Boolean = true) =
        OpenAiResponsesProtocol.finishJsonBody(body, "gpt-5", false, "OpenAI", webSearch = search)

    private suspend fun stream(vararg events: String, search: Boolean = true,
        delta: suspend (StreamDelta) -> Unit = {}): ChatDispatchResult {
        val body = events.joinToString("") { "data: $it\n\n" }
        return OpenAiResponsesProtocol.readSuccess("text/event-stream", true, { body.byteInputStream() },
            "gpt-5", false, "OpenAI", webSearch = search, onStreamDelta = delta)
    }

    @Test fun streamingAndJsonProduceTheSameCitationsAndUnchangedReplyWithUnicode() = runBlocking {
        val direct = json() as ChatDispatchResult.Success
        val deltas = mutableListOf<String>()
        val sse = stream(
            """{"type":"response.output_text.delta","delta":"🌍 "}""",
            """{"type":"response.output_text.delta","delta":"News today."}""",
            """{"type":"response.output_text.annotation.added","annotation":$citation}""",
            """{"type":"response.output_item.done","item":$item}""",
            """{"type":"response.completed","response":$response}"""
        ) { deltas += it.textDelta } as ChatDispatchResult.Success
        assertEquals(direct.copy(wasStreamed = true), sse)
        assertEquals(listOf("🌍 ", "News today."), deltas)
        assertEquals("🌍 News today.", sse.assistantText)
        val evidence = sse.turnMetadata!!.webSearch!!
        assertEquals(listOf(7), evidence.sources.single().ends)
        assertEquals("🌍 News [\\[1\\]](https://News.Example/a%28b%29) today.", evidence.inlineMarkdown(sse.assistantText))
        assertFalse(sse.toString().contains("private query"))
        assertEquals(10, sse.usage?.inputTokens)
    }

    @Test fun ignoresUnsolicitedMetadataAndDistinguishesNoSearchFromFailedSearch() {
        assertNull((json(search = false) as ChatDispatchResult.Success).turnMetadata?.webSearch)
        val plain = """{"output":[{"type":"message","content":[{"type":"output_text","text":"Hi"}]}]}"""
        assertNull((json(plain) as ChatDispatchResult.Success).turnMetadata?.webSearch)
        val failed = plain.replace("\"output\":[", """ "output":[{"type":"web_search_call","status":"failed"},""")
        val info = (json(failed) as ChatDispatchResult.Success).turnMetadata!!.webSearch!!
        assertTrue(info.failed)
        assertTrue(info.sources.isEmpty())
        val rejected = OpenAiResponsesProtocol.httpError(400, "web_search is unsupported", null, "OpenAI", true)
        assertEquals(ProviderErrorCategory.UNSUPPORTED_CAPABILITY, rejected.category)
        assertTrue(rejected.userMessage.contains("Turn off Web"))
        assertEquals(ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401,
            OpenAiResponsesProtocol.httpError(401, "bad key for web_search", null, "OpenAI", true).category)
    }

    @Test fun citationPositionsArePartRelativeAndNeverIndexTheWrongStreamedAnswer() = runBlocking {
        val multiple = response.replace("\"content\":[", """ "content":[{"type":"output_text","text":"Intro. "},""")
        val done = json(multiple) as ChatDispatchResult.Success
        assertEquals(listOf(14), done.turnMetadata!!.webSearch!!.sources.single().ends)
        val mismatch = stream("""{"type":"response.output_text.delta","delta":"Something else."}""",
            """{"type":"response.completed","response":$multiple}""") as ChatDispatchResult.Success
        assertTrue(mismatch.turnMetadata!!.webSearch!!.sources.single().ends.isEmpty())
    }

    @Test fun sparseAndCutOffStreamsKeepUsableSourcesWithoutInventingASuccessfulCompletion() = runBlocking {
        val delta = """{"type":"response.output_text.delta","delta":"partial"}"""
        val reference = """{"type":"response.output_text.annotation.added","annotation":$citation}"""
        val sparse = stream(delta, reference, """{"type":"response.completed","response":{}}""") as ChatDispatchResult.Success
        assertEquals("news.example", sparse.turnMetadata!!.webSearch!!.sources.single().domain)
        val partial = stream(delta, reference) as ChatDispatchResult.Success
        assertEquals("partial", partial.assistantText)
        assertTrue(partial.turnMetadata!!.isTruncated)
        assertEquals(sparse.turnMetadata.webSearch, partial.turnMetadata.webSearch)
        assertNull((stream(delta, reference, search = false) as ChatDispatchResult.Success).turnMetadata?.webSearch)
        assertTrue(stream(delta, """{"type":"response.failed","response":{"error":{"message":"failed"}}}""") is ChatDispatchResult.Failure)
    }

    @Test fun dropsScriptsCredentialsMismatchedShapesAndFakeToolInstructions() {
        val malformed = listOf("null", "true", "{}", """{"type":"url_citation","url":{}}""",
            """{"type":"function_call","name":"run","url":"https://tool.example"}""",
            """{"type":"url_citation","url":"javascript:alert(1)"}""",
            """{"type":"url_citation","url":"https://hidden@news.example"}""",
            """{"type":"url_citation","url":"https://news.example/${"x".repeat(3000)}"}""",
            """{"type":"url_citation","url":"https://news.example:99999"}""",
            """{"type":"url_citation","url":"https://example.org","title":"a\u202Eb\n","start_index":-20,"end_index":999}""",
            """{"type":"url_citation","url":"https://EXAMPLE.org:443/"}""").joinToString(",")
        val value = json(response.replace(citation, malformed)) as ChatDispatchResult.Success
        val source = value.turnMetadata!!.webSearch!!.sources.single()
        assertEquals("example.org", source.domain)
        assertEquals("ab", source.title)
        assertTrue(source.ends.isEmpty())
        assertTrue(value.turnMetadata.toolCalls.isEmpty())
        assertTrue(json("{") is ChatDispatchResult.Failure)
    }

    @Test fun sourcesAndRepeatedMentionsAreBounded() {
        val many = (1..500).joinToString(",") { citation.replace("News.Example", "s$it.example") }
        val info = (json(response.replace(citation, many)) as ChatDispatchResult.Success).turnMetadata!!.webSearch!!
        assertEquals(GroundingSources.MAX_SOURCES, info.sources.size)
        val manyEnds = (1..12).joinToString(",") { citation.replace("\"end_index\":6", "\"end_index\":$it") }
        val repeated = (json(response.replace(citation, manyEnds)) as ChatDispatchResult.Success).turnMetadata!!.webSearch!!
        assertEquals(GroundingSources.MAX_MENTIONS, repeated.sources.single().ends.size)
    }

    @Test fun stopAndReadTimeoutAreNeverConvertedToSearchResults() {
        val cancelled = runCatching {
            runBlocking {
                stream("""{"type":"response.output_text.delta","delta":"first"}""",
                    """{"type":"response.completed","response":$response}""") { throw CancellationException("stop") }
            }
        }
        assertTrue(cancelled.exceptionOrNull() is CancellationException)
        val timeout = runCatching {
            runBlocking {
                OpenAiResponsesProtocol.readSuccess("text/event-stream", true, { throw SocketTimeoutException() },
                    "gpt-5", false, "OpenAI", true) {}
            }
        }
        assertTrue(timeout.exceptionOrNull() is SocketTimeoutException)
    }
}
