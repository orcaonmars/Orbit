package com.hydrogen.ai.model

import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveVoiceTest {
    private fun read(text: String) = LiveProtocol.read(text, LiveModel.MINI)
    private fun message(role: MessageRole, text: String, status: MessageStatus = MessageStatus.COMPLETED) =
        ChatMessage(id = text, correlationId = "c", role = role, content = text, createdAtEpochMs = 1, status = status)

    @Test fun onlyOpenAisOwnAddressHasLiveModels() {
        assertEquals(LiveModel.entries, LiveModel.offered(RelayConfig(baseUrl = "https://api.openai.com/v1")))
        for (other in listOf("https://openrouter.ai/api/v1", "https://api.openai.com.example.org/v1", "http://127.0.0.1:11434"))
            assertTrue(other, LiveModel.offered(RelayConfig(baseUrl = other)).isEmpty())
        assertTrue(LiveModel.offered(RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES)).isEmpty())
    }

    @Test fun theSetupAsksForSpeechBothWaysAndLimitsWhatIsReadAgain() {
        val session = Json.parseToJsonElement(LiveProtocol.setup(LiveModel.MINI, "Call me Kim.")).jsonObject["session"]!!.jsonObject
        assertEquals("gpt-realtime-2.1-mini", session["model"]!!.jsonPrimitive.content)
        assertTrue(session["instructions"]!!.jsonPrimitive.content.startsWith("Call me Kim.\n\nYou are talking"))
        val audio = session["audio"]!!.jsonObject
        for (side in listOf("input", "output")) assertEquals("24000", audio[side]!!.jsonObject["format"]!!.jsonObject["rate"]!!.jsonPrimitive.content)
        assertEquals("semantic_vad", audio["input"]!!.jsonObject["turn_detection"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("12000", session["truncation"]!!.jsonObject["token_limits"]!!.jsonObject["post_instructions"]!!.jsonPrimitive.content)
    }

    @Test fun onlyRecentFinishedWordsGoAlong() {
        val kept = LiveProtocol.history(listOf(
            message(MessageRole.SYSTEM, "secret"), message(MessageRole.USER, "x".repeat(11_990)), message(MessageRole.USER, "question"),
            message(MessageRole.ASSISTANT, "half", MessageStatus.CANCELLED), message(MessageRole.ASSISTANT, "answer"),
            message(MessageRole.ASSISTANT, "other model").copy(comparison = true), message(MessageRole.USER, "")))
        assertEquals(listOf("question", "answer"), kept.map { it.content })
        assertEquals(30, LiveProtocol.history(List(40) { message(MessageRole.USER, "m$it") }).size)
        val sent = Json.parseToJsonElement(LiveProtocol.message(kept.last())).jsonObject["item"]!!.jsonObject
        assertEquals("assistant", sent["role"]!!.jsonPrimitive.content)
        assertEquals("output_text", sent["content"]!!.jsonArray[0].jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test fun readsTheEventsItUses() {
        assertEquals(LiveEvent.Ready, read("""{"type":"session.updated","session":{}}"""))
        assertEquals(LiveEvent.TurnKept("a"), read("""{"type":"input_audio_buffer.committed","item_id":"a"}"""))
        assertArrayEquals(byteArrayOf(1, 2), (read("""{"type":"response.output_audio.delta","item_id":"b","delta":"AQI="}""") as LiveEvent.Sound).pcm)
        assertEquals(LiveEvent.Words("b", "Hi"), read("""{"type":"response.output_audio_transcript.delta","item_id":"b","delta":"Hi"}"""))
        // US$0.0045 a minute, by the second or by ten audio tokens a second.
        assertEquals(LiveEvent.Heard("a", "Hello", 150_000), read(
            """{"type":"conversation.item.input_audio_transcription.completed","item_id":"a","transcript":" Hello ","usage":{"type":"duration","seconds":2}}"""))
        assertEquals(LiveEvent.Heard("a", null, 150_000), read(
            """{"type":"conversation.item.input_audio_transcription.completed","item_id":"a","transcript":"","usage":{"type":"tokens","input_tokens":20}}"""))
        assertEquals("rate_limit_exceeded", (read("""{"type":"response.done","response":{"status":"failed","status_details":{"error":{"code":"rate_limit_exceeded"}}}}""")
            as LiveEvent.AnswerDone).failure)
        assertNull((read("""{"type":"response.done","response":{"status":"cancelled"}}""") as LiveEvent.AnswerDone).failure)
        assertEquals(LiveEvent.Problem("x", "no"), read("""{"type":"error","error":{"code":"x","message":"no"}}"""))
        assertEquals(LiveEvent.Other, read("""{"type":"rate_limits.updated"}"""))
        for (broken in listOf("", "[]", "{", "{}", """{"type":"response.output_audio.delta","delta":"%%"}""")) assertNull(broken, read(broken))
    }

    @Test fun addsUpWhatAnAnswerCost() {
        val done = """{"type":"response.done","response":{"status":"completed","usage":{"input_tokens":132,"output_tokens":121,
            "input_token_details":{"text_tokens":119,"audio_tokens":13,"cached_tokens":64,"cached_tokens_details":{"text_tokens":64,"audio_tokens":0}},
            "output_token_details":{"text_tokens":30,"audio_tokens":91}}}}"""
        val cost = (read(done) as LiveEvent.AnswerDone).cost!!
        assertEquals(LiveCost(132, 121, 64, 55L * 600 + 64 * 60 + 13 * 10_000 + 30 * 2_400 + 91 * 20_000), cost)
        // Without a breakdown everything counts as sound, at the full rate.
        assertEquals(10L * 10_000 + 5 * 20_000, LiveProtocol.cost(Json.parseToJsonElement(
            """{"input_tokens":10,"output_tokens":5,"input_token_details":{"cached_tokens":9}}""").jsonObject, LiveModel.MINI)!!.nanoUsd)
        assertNull(LiveProtocol.cost(null, LiveModel.MINI))
    }

    @Test fun aMinuteIsPricedForBothSpeakers() {
        assertEquals(17_250_000L, LiveModel.MINI.minuteNanoUsd)
        assertEquals(50_250_000L, LiveModel.FULL.minuteNanoUsd)
    }

    @Test fun soundIsSentAsItIs() {
        val sent = Json.parseToJsonElement(LiveProtocol.sound(byteArrayOf(5, 6, 7, 8))).jsonObject
        assertEquals("input_audio_buffer.append", sent["type"]!!.jsonPrimitive.content)
        assertArrayEquals(byteArrayOf(5, 6, 7, 8), Base64.getDecoder().decode(sent["audio"]!!.jsonPrimitive.content))
    }
}
