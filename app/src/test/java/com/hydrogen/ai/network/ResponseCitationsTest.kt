package com.hydrogen.ai.network

import com.hydrogen.ai.model.GroundingSources
import com.hydrogen.ai.model.WebSearchResult
import com.hydrogen.ai.model.WebSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponseCitationsTest {
    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun citation(url: String, title: String = "Title", start: Int? = null, end: Int? = null): String {
        val range = if (start != null && end != null) ""","start_index":$start,"end_index":$end""" else ""
        return """{"type":"url_citation","url":"$url","title":"$title"$range}"""
    }

    private fun response(text: String, vararg annotations: String) = obj(
        """{"output":[{"type":"web_search_call","status":"completed"},
            {"type":"message","role":"assistant","content":[{"type":"output_text","text":"$text",
            "annotations":[${annotations.joinToString(",")}]}]}]}"""
    )

    @Test fun nothingObservedMeansNoSearchResult() {
        assertNull(ResponseCitations().finish(null, ""))
        assertNull(ResponseCitations().finish(obj("""{"output":[]}"""), "answer"))
    }

    @Test fun aCompletedSearchWithoutCitationsStillReportsASearch() {
        val citations = ResponseCitations()
        citations.observe("response.web_search_call.completed", obj("{}"))
        assertEquals(WebSearchResult(emptyList(), failed = false), citations.finish(null, ""))
    }

    @Test fun aFailedSearchCallIsReported() {
        val citations = ResponseCitations()
        citations.observe(
            "response.output_item.done",
            obj("""{"item":{"type":"web_search_call","status":"failed"}}""")
        )
        assertEquals(WebSearchResult(emptyList(), failed = true), citations.finish(null, ""))
    }

    @Test fun sparseAnnotationsSupplySourcesWithoutPositions() {
        val citations = ResponseCitations()
        citations.observe(
            "response.output_text.annotation.added",
            obj("""{"annotation":${citation("https://www.example.com/a", "Example", 0, 3)}}""")
        )
        assertEquals(
            WebSearchResult(listOf(WebSource("Example", "https://www.example.com/a", "example.com"))),
            citations.finish(null, "abc")
        )
    }

    @Test fun missingTitleFallsBackToTheDomain() {
        val citations = ResponseCitations()
        citations.observe(
            "response.output_text.annotation.added",
            obj("""{"annotation":{"type":"url_citation","url":"https://news.example.org/story"}}""")
        )
        assertEquals("news.example.org", citations.finish(null, "")!!.sources.single().title)
    }

    @Test fun unsafeOrForeignAnnotationsAreIgnored() {
        val citations = ResponseCitations()
        citations.observe(
            "response.output_text.annotation.added",
            obj("""{"annotation":${citation("javascript:alert(1)")}}""")
        )
        citations.observe(
            "response.output_text.annotation.added",
            obj("""{"annotation":{"type":"file_citation","url":"https://example.com/file"}}""")
        )
        citations.observe("response.unrelated", obj("""{"annotation":${citation("https://example.com/x")}}"""))
        assertNull(citations.finish(null, ""))
    }

    @Test fun finalOutputRecordsWhereEachCitationEnds() {
        val answer = "Paris is the capital."
        val result = ResponseCitations().finish(
            response(answer, citation("https://example.com/paris", "Paris", 0, 5)),
            answer
        )
        assertEquals(
            WebSearchResult(listOf(WebSource("Paris", "https://example.com/paris", "example.com", listOf(5)))),
            result
        )
    }

    @Test fun laterPartsAreOffsetByEarlierText() {
        val response = obj(
            """{"output":[{"type":"message","role":"assistant","content":[
                {"type":"output_text","text":"Hello ","annotations":[]},
                {"type":"output_text","text":"world","annotations":[${citation("https://example.com/w", "W", 0, 5)}]}
            ]}]}"""
        )
        val result = ResponseCitations().finish(response, "Hello world")!!
        assertEquals(listOf(11), result.sources.single().ends)
    }

    @Test fun refusalTextCountsTowardTheOffset() {
        val response = obj(
            """{"output":[{"type":"message","role":"assistant","content":[
                {"type":"refusal","refusal":"No. "},
                {"type":"output_text","text":"Yes","annotations":[${citation("https://example.com/y", "Y", 0, 3)}]}
            ]}]}"""
        )
        assertEquals(listOf(7), ResponseCitations().finish(response, "No. Yes")!!.sources.single().ends)
    }

    @Test fun codePointIndexesBecomeUtf16Offsets() {
        val answer = "😀 ok"
        val result = ResponseCitations().finish(
            response(answer, citation("https://example.com/e", "E", 0, 4)),
            answer
        )!!
        assertEquals(listOf(5), result.sources.single().ends)
    }

    @Test fun misalignedOrOutOfRangeIndexesAreDropped() {
        val text = "Paris is the capital."
        val misaligned = ResponseCitations().finish(
            response(text, citation("https://example.com/p", "P", 0, 5)),
            "Something else entirely."
        )!!
        assertTrue(misaligned.sources.single().ends.isEmpty())

        val outOfRange = ResponseCitations().finish(
            response(text, citation("https://example.com/p", "P", 0, 500)),
            text
        )!!
        assertTrue(outOfRange.sources.single().ends.isEmpty())

        val reversed = ResponseCitations().finish(
            response(text, citation("https://example.com/p", "P", 5, 5)),
            text
        )!!
        assertTrue(reversed.sources.single().ends.isEmpty())
    }

    @Test fun repeatedUrlsCollectEveryMention() {
        val text = "Paris is the capital."
        val result = ResponseCitations().finish(
            response(
                text,
                citation("https://example.com/p", "P", 0, 5),
                citation("https://EXAMPLE.com:443/p", "P again", 9, 12),
                citation("https://example.com/p", "P", 0, 5)
            ),
            text
        )!!
        val source = result.sources.single()
        assertEquals("https://example.com/p", source.url)
        assertEquals("P", source.title)
        assertEquals(listOf(5, 12), source.ends)
    }

    @Test fun userMessagesAreNotTreatedAsCitations() {
        val response = obj(
            """{"output":[{"type":"message","role":"user","content":[
                {"type":"output_text","text":"Hi","annotations":[${citation("https://example.com/u", "U", 0, 2)}]}
            ]}]}"""
        )
        assertNull(ResponseCitations().finish(response, "Hi"))
    }

    @Test fun finalSourcesComeFirstAndSparseOnesFillIn() {
        val citations = ResponseCitations()
        citations.observe(
            "response.output_text.annotation.added",
            obj("""{"annotation":${citation("https://sparse.example.com/", "Sparse")}}""")
        )
        citations.observe(
            "response.output_text.annotation.added",
            obj("""{"annotation":${citation("https://example.com/paris", "Paris")}}""")
        )
        val answer = "Paris is the capital."
        val result = citations.finish(response(answer, citation("https://example.com/paris", "Paris", 0, 5)), answer)!!
        assertEquals(listOf("https://example.com/paris", "https://sparse.example.com/"), result.sources.map { it.url })
        assertEquals(listOf(5), result.sources.first().ends)
        assertTrue(result.sources[1].ends.isEmpty())
    }

    @Test fun sourcesAreCappedAtTheGroundingLimit() {
        val citations = ResponseCitations()
        repeat(GroundingSources.MAX_SOURCES + 4) {
            citations.observe(
                "response.output_text.annotation.added",
                obj("""{"annotation":${citation("https://example.com/$it", "S$it")}}""")
            )
        }
        val result = citations.finish(null, "")!!
        assertEquals(GroundingSources.MAX_SOURCES, result.sources.size)
        assertEquals("https://example.com/0", result.sources.first().url)
    }
}
