package com.hydrogen.ai.network

import com.hydrogen.ai.model.ThinkingSplitter
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.Random
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Random replies, framings and cuts. The seeds are fixed, so a failure can be run again. */
class StreamPropertiesTest {
    private val pieces = listOf("Hello", " ", "\n", "\n\n", "data: x", "[DONE]", "{", "}", "\"", "\\", "é", "中文", "🙂", "👩‍🚀",
        "<think>", "</think>", "<thinking>", "</thinking>", "<", "think", ">", "`", "```", "a=1&b=2", "\t", " ")

    private fun reply(random: Random) = List(1 + random.nextInt(12)) { pieces[random.nextInt(pieces.size)] }

    private fun event(delta: String, finish: Boolean = false) =
        """{"choices":[{"delta":{"content":${JsonPrimitive(delta)}}${if (finish) ""","finish_reason":"stop"""" else ""}}]}"""

    /** Hands out a few bytes at a time, so a character or a line can be split between two reads. */
    private fun trickle(bytes: ByteArray, random: Random): InputStream = object : ByteArrayInputStream(bytes) {
        override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(len, 1 + random.nextInt(7)))
    }

    private fun wire(deltas: List<String>, random: Random): String {
        val end = listOf("\n", "\r\n")[random.nextInt(2)]
        return buildString {
            for ((index, delta) in deltas.withIndex()) {
                if (random.nextInt(4) == 0) append(": keep-alive").append(end).append(end)
                if (random.nextInt(4) == 0) append("event: message").append(end)
                if (random.nextInt(4) == 0) append("id: ").append(index).append(end)
                append(if (random.nextBoolean()) "data: " else "data:").append(event(delta)).append(end).append(end)
            }
            append("data: ").append(event("", finish = true)).append(end).append(end)
            append("data: [DONE]").append(end).append(end)
        }
    }

    @Test fun anyFramingGivesTheReplyTheModelWrote() = runTest {
        val random = Random(1)
        repeat(4_000) { round ->
            val deltas = reply(random)
            val shown = StringBuilder()
            val result = SseStreamReader.readSseStream(trickle(wire(deltas, random).toByteArray(), random), { shown.append(it.textDelta) })
            val expected = ThinkingSplitter.split(deltas.joinToString(""))
            assertEquals("round $round: $deltas", expected.answer, result.text)
            assertNull(result.streamError)
            assertEquals("round $round: $deltas", false, result.metadata?.isTruncated ?: false)
            // A lone closing tag is only known at the end, so that one reply may show more while it streams.
            if (ThinkingSplitter.splitOrphanClose(shown.toString()) == null) assertEquals("round $round: $deltas", result.text, shown.toString())
        }
    }

    @Test fun aReplyCutAnywhereIsNeverCalledComplete() = runTest {
        val random = Random(2)
        repeat(4_000) { round ->
            val deltas = List(1 + random.nextInt(6)) { "word$it " }
            val bytes = wire(deltas, random).toByteArray()
            val whole = deltas.joinToString("")
            val last = String(bytes).indexOf("\"finish_reason\"")
            val cut = random.nextInt(last)
            val result = SseStreamReader.readSseStream(trickle(bytes.copyOf(cut), random), {})
            assertTrue("round $round, cut at $cut: ${result.text}", whole.startsWith(result.text))
            if (result.text.isNotEmpty()) assertEquals("round $round, cut at $cut", true, result.metadata?.isTruncated)
        }
    }

    @Test(timeout = 60_000) fun damagedStreamsNeverThrow() = runTest {
        val random = Random(3)
        val scraps = listOf("data: {", "data: }", "data: null", "data: []", "data: 5", "data: \"x\"", "data:", "\n", "\r", "event: error\n",
            "data: {\"error\":null}\n\n", "data: {\"error\":{\"message\":5}}\n\n", "data: {\"choices\":{}}\n\n", "data: {\"choices\":[5]}\n\n",
            "data: {\"choices\":[{\"delta\":[]}]}\n\n", "data: {\"choices\":[{\"delta\":{\"content\":[1]}}]}\n\n",
            "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":\"a\",\"function\":3}]}}]}\n\n", "data: {\"candidates\":[{\"content\":[]}]}\n\n",
            "data: {\"candidates\":[{\"content\":{\"parts\":[null,{\"text\":{}}]}}]}\n\n", "data: {\"usage\":[]}\n\n", "<html>", "\u0000", "﻿")
        repeat(6_000) { round ->
            val bytes = buildString { repeat(1 + random.nextInt(8)) { append(scraps[random.nextInt(scraps.size)]) } }.toByteArray()
            repeat(random.nextInt(3)) { bytes[random.nextInt(bytes.size)] = random.nextInt(256).toByte() }
            try {
                SseStreamReader.readSseStream(trickle(bytes, random), {})
            } catch (error: Exception) {
                throw AssertionError("round $round: ${String(bytes)}", error)
            }
        }
    }
}
