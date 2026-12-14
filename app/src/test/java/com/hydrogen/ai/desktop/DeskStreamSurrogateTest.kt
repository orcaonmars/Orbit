package com.hydrogen.ai.desktop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class DeskStreamSurrogateTest {
    private val moon = "🌒"

    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun baseTask(): DeskTask = obj(
        """{"seq":3,"task":{"id":"t1","title":"Fix tests","folder":"repo","mode":"plan","state":"idle","pending":0,
            "messages":[{"id":"m1","role":"user","text":"hi","status":"done"}],
            "steps":[],"planReady":true}}"""
    ).snapshot("t1")

    @Test fun longStreamedReplyKeepsWholeEmojiAtItsStart() {
        val delta = "a" + moon.repeat(10_000) + "b"
        val task = baseTask().applyEvent(
            obj("""{"type":"event","task":"t1","seq":4,"event":"text","message":"m2","delta":"$delta"}""")
        )!!
        val text = task.messages.last().text
        assertEquals(moon.repeat(9_999) + "b", text)
    }

    @Test fun longOutputKeepsWholeEmojiAtItsStart() {
        val delta = moon.repeat(4_000) + "z"
        val task = baseTask().applyEvent(
            obj("""{"type":"event","task":"t1","seq":4,"event":"output","delta":"$delta"}""")
        )!!
        assertEquals(moon.repeat(3_999) + "z", task.output)
    }

    @Test fun longErrorNeverEndsOnHalfAnEmoji() {
        val message = "e".repeat(499) + moon + " more"
        val task = baseTask().applyEvent(
            obj("""{"type":"event","task":"t1","seq":4,"event":"error","message":"$message"}""")
        )!!
        assertEquals("e".repeat(499), task.error)
    }

    @Test fun longTaskTitleNeverEndsOnHalfAnEmoji() {
        val title = "t".repeat(499) + moon
        val summary = obj(
            """{"id":"t1","title":"$title","folder":"repo","mode":"plan","state":"idle","pending":0}"""
        ).summary()
        assertEquals("t".repeat(499), summary.title)
    }
}
