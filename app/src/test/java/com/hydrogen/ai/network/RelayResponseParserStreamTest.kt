package com.hydrogen.ai.network

import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.ToolCallRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Streaming deltas, native Gemini parts and turn metadata, beyond the complete-response cases. */
class RelayResponseParserStreamTest {

    @Test fun doneMarkerBlankAndMalformedEventsYieldNothing() {
        assertNull(RelayResponseParser.parseSseEventData(""))
        assertNull(RelayResponseParser.parseSseEventData("   \n"))
        assertNull(RelayResponseParser.parseSseEventData("[DONE]"))
        assertNull(RelayResponseParser.parseSseEventData("  [DONE] \n"))
        assertNull(RelayResponseParser.parseSseEventData("{\"choices\":"))
        assertNull(RelayResponseParser.parseSseEventData("[1,2,3]"))
    }

    @Test fun streamErrorEnvelopeIsNotAnEmptyDelta() {
        assertNull(
            RelayResponseParser.parseSseEventData(
                """{"error":{"message":"overloaded"},"choices":[{"delta":{"content":"x"}}]}"""
            )
        )
    }

    @Test fun objectWithNeitherChoicesNorCandidatesIsUnrecognised() {
        assertNull(RelayResponseParser.parseSseEventData("""{"id":"evt_1","object":"ping"}"""))
        assertNull(RelayResponseParser.parseCompleteResponse("""{}"""))
    }

    @Test fun emptyChoicesGiveAnEmptyChunkButNoReply() {
        assertEquals(ParsedAssistantChunk(), RelayResponseParser.parseSseEventData("""{"choices":[]}"""))
        assertNull(RelayResponseParser.extractAssistantText("""{"choices":[]}"""))
    }

    @Test fun deltaIsPreferredWhileStreamingAndMessageWhenComplete() {
        val payload = """{"choices":[{"delta":{"content":"D"},"message":{"content":"M"}}]}"""
        assertEquals("D", RelayResponseParser.parseSseEventData(payload)?.text)
        assertEquals("M", RelayResponseParser.parseCompleteResponse(payload)?.text)
    }

    @Test fun plainStringContentPartsAreJoined() {
        val parsed = RelayResponseParser.parseSseEventData("""{"choices":[{"delta":{"content":["Hel","lo ",{"text":"wörld 🌍"}]}}]}""")
        assertEquals("Hello wörld 🌍", parsed?.text)
    }

    @Test fun streamedToolCallsArriveAsFragmentsNotRecords() {
        val parsed = RelayResponseParser.parseSseEventData(
            """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_a","function":{"name":"lookup","arguments":"{\"q\""}}]}}]}"""
        )!!
        assertTrue(parsed.toolCalls.isEmpty())
        assertEquals(listOf(ToolCallFragment(0, "call_a", "lookup", "{\"q\"")), parsed.toolCallFragments)
    }

    @Test fun laterFragmentsMayOmitIdNameAndIndex() {
        val parsed = RelayResponseParser.parseSseEventData(
            """{"choices":[{"delta":{"tool_calls":[{"function":{"arguments":":1}"}}]}}]}"""
        )!!
        assertEquals(listOf(ToolCallFragment(0, null, null, ":1}")), parsed.toolCallFragments)
    }

    @Test fun negativeFragmentIndexIsDroppedAndExplicitIndexIsKept() {
        val parsed = RelayResponseParser.parseSseEventData(
            """{"choices":[{"delta":{"tool_calls":[{"index":-1,"function":{"arguments":"bad"}},{"index":2,"function":{"arguments":"ok"}}]}}]}"""
        )!!
        assertEquals(listOf(ToolCallFragment(2, null, null, "ok")), parsed.toolCallFragments)
    }

    @Test fun objectArgumentsInAFragmentAreSerialised() {
        val parsed = RelayResponseParser.parseSseEventData(
            """{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"name":"f","arguments":{"n":1}}}]}}]}"""
        )!!
        assertEquals("""{"n":1}""", parsed.toolCallFragments.single().arguments)
    }

    @Test fun streamEventCarryingAWholeMessageGivesCompleteToolCalls() {
        val parsed = RelayResponseParser.parseSseEventData(
            """{"choices":[{"message":{"content":"Hi","tool_calls":[{"id":"a1","function":{"name":"f","arguments":"{}"}}]}}]}"""
        )!!
        assertEquals("Hi", parsed.text)
        assertTrue(parsed.toolCallFragments.isEmpty())
        assertEquals(listOf(ToolCallRecord(id = "a1", name = "f", argumentsJson = "{}")), parsed.toolCalls)
    }

    @Test fun completeToolCallWithoutNameOrArgumentsIsHandled() {
        val parsed = RelayResponseParser.parseCompleteResponse(
            """{"choices":[{"message":{"content":"","tool_calls":[{"id":"x","function":{"arguments":"{}"}},{"id":"y","function":{"name":"g"}},"junk"]}}]}"""
        )!!
        assertEquals(listOf(ToolCallRecord(id = "y", name = "g", argumentsJson = "{}")), parsed.toolCalls)
    }

    @Test fun openAiFinishReasonsMapToTruncatedAndFiltered() {
        val truncated = RelayResponseParser.parseSseEventData("""{"choices":[{"delta":{},"finish_reason":"length"}]}""")!!
        assertEquals("length", truncated.finishReason)
        assertTrue(truncated.isTruncated)
        assertFalse(truncated.isContentFiltered)
        assertEquals("", truncated.text)

        val filtered = RelayResponseParser.parseSseEventData("""{"choices":[{"delta":{},"finish_reason":"CONTENT_FILTER"}]}""")!!
        assertTrue(filtered.isContentFiltered)
        assertFalse(filtered.isTruncated)

        val stopped = RelayResponseParser.parseSseEventData("""{"choices":[{"delta":{"content":"."},"finish_reason":"stop"}]}""")!!
        assertFalse(stopped.isContentFiltered)
        assertFalse(stopped.isTruncated)
        assertEquals("stop", stopped.finishReason)
    }

    @Test fun geminiPromptBlockIsReportedAsFiltered() {
        val parsed = RelayResponseParser.parseSseEventData("""{"promptFeedback":{"blockReason":"SAFETY"}}""")
        assertEquals(ParsedAssistantChunk(finishReason = "SAFETY", isContentFiltered = true), parsed)
    }

    @Test fun geminiBlankBlockReasonFallsThroughToCandidates() {
        val parsed = RelayResponseParser.parseSseEventData(
            """{"promptFeedback":{"blockReason":" "},"candidates":[{"content":{"parts":[{"text":"ok"}]}}]}"""
        )!!
        assertEquals("ok", parsed.text)
        assertFalse(parsed.isContentFiltered)
    }

    @Test fun geminiThoughtPartsAreSeparatedFromAnswerText() {
        val parsed = RelayResponseParser.parseSseEventData(
            """{"candidates":[{"finishReason":"STOP","content":{"parts":[{"text":"plan A","thought":true},{"text":"plan B","thought":true},{"text":"Answer"}]}}]}"""
        )!!
        assertEquals("Answer", parsed.text)
        assertEquals("plan A\nplan B", parsed.thinkingText)
        assertEquals("STOP", parsed.finishReason)
        assertFalse(parsed.isTruncated)
        assertFalse(parsed.isContentFiltered)
    }

    @Test fun geminiFinishReasonsMapToTruncatedAndFiltered() {
        val truncated = RelayResponseParser.parseSseEventData("""{"candidates":[{"finishReason":"MAX_TOKENS","content":{"parts":[{"text":"cut"}]}}]}""")!!
        assertTrue(truncated.isTruncated)
        assertFalse(truncated.isContentFiltered)
        for (reason in listOf("SAFETY", "RECITATION", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII")) {
            val filtered = RelayResponseParser.parseSseEventData("""{"candidates":[{"finishReason":"$reason"}]}""")!!
            assertTrue(reason, filtered.isContentFiltered)
            assertFalse(reason, filtered.isTruncated)
        }
    }

    @Test fun geminiFunctionCallsCarryIdsArgumentsAndTheLatestSignature() {
        val parsed = RelayResponseParser.parseSseEventData(
            """{"candidates":[{"content":{"parts":[{"thoughtSignature":"sigA","functionCall":{"name":"search","args":{"q":"x"}}},{"functionCall":{"name":"open","args":{}}},{"functionCall":{"name":"noArgs"}}]}}]}"""
        )!!
        assertEquals("", parsed.text)
        assertEquals("sigA", parsed.thoughtSignature)
        assertEquals(
            listOf(
                ToolCallRecord(id = "gemini_call_search_0", name = "search", argumentsJson = """{"q":"x"}""", thoughtSignature = "sigA"),
                ToolCallRecord(id = "gemini_call_open_1", name = "open", argumentsJson = "{}", thoughtSignature = "sigA"),
                ToolCallRecord(id = "gemini_call_noArgs_2", name = "noArgs", argumentsJson = "{}", thoughtSignature = "sigA")
            ),
            parsed.toolCalls
        )
    }

    @Test fun geminiBlankFunctionNameIsIgnored() {
        val parsed = RelayResponseParser.parseSseEventData(
            """{"candidates":[{"content":{"parts":[{"functionCall":{"name":"  ","args":{}}},{"text":"t"}]}}]}"""
        )!!
        assertTrue(parsed.toolCalls.isEmpty())
        assertEquals("t", parsed.text)
    }

    @Test fun geminiSnakeCaseSignatureIsReadAndNewestWins() {
        val parsed = RelayResponseParser.parseSseEventData(
            """{"candidates":[{"content":{"parts":[{"text":"a","thought_signature":"s1"},{"text":"b","thoughtSignature":"s2"}]}}]}"""
        )!!
        assertEquals("s2", parsed.thoughtSignature)
        assertEquals("a\nb", parsed.text)
    }

    @Test fun geminiEmptyCandidateListGivesEmptyChunk() {
        assertEquals(ParsedAssistantChunk(), RelayResponseParser.parseSseEventData("""{"candidates":[]}"""))
    }

    @Test fun metadataIsNullWhenThereIsNothingToKeep() {
        assertNull(RelayResponseParser.toMetadata(null, null, emptyList(), null, false))
        assertNull(RelayResponseParser.toMetadata(" ", "\n", emptyList(), "", false))
    }

    @Test fun metadataKeepsWhatIsPresentAndDropsBlankSummary() {
        assertEquals(
            GeminiTurnMetadata(isTruncated = true),
            RelayResponseParser.toMetadata(null, null, emptyList(), null, true)
        )
        assertEquals(
            GeminiTurnMetadata(thoughtSignature = "sig", thinkingSummary = null, finishReason = "STOP"),
            RelayResponseParser.toMetadata("sig", "   ", emptyList(), "STOP", false)
        )
        val call = ToolCallRecord(id = "c", name = "n")
        assertEquals(
            GeminiTurnMetadata(thinkingSummary = "why", toolCalls = listOf(call)),
            RelayResponseParser.toMetadata(null, "why", listOf(call), null, false)
        )
    }
}
