package com.hydrogen.ai.desktop

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskFleetTest {
    private fun items(text: String) = Json.parseToJsonElement(text).fleetItems()

    private fun row(
        id: String = "a",
        title: String = "Build docs",
        status: String = "running",
        maxTurns: Int = 10,
        turns: Int = 3,
        note: String = ""
    ) = """{"id":"$id","title":"$title","status":"$status","maxTurns":$maxTurns,"turns":$turns,"healthNote":"$note"}"""

    private fun item(status: String) = FleetItem("x", "Task", status, 0, 1, "")

    @Test fun parsesARow() {
        assertEquals(listOf(FleetItem("a", "Build docs", "running", 3, 10, "")), items("[${row()}]"))
    }

    @Test fun emptyListIsAllowed() {
        assertTrue(items("[]").isEmpty())
    }

    @Test fun cleansTitlesAndNotes() {
        val parsed = items("[${row(title = "  ", note = " Slow \\u0007key ")}]").single()
        assertEquals("Orbit Desktop", parsed.title)
        assertEquals("Slow key", parsed.note)
        assertEquals("", items("[${row(note = "   ")}]").single().note)
    }

    @Test fun keepsEveryKnownStatus() {
        val statuses = listOf("running", "queued", "paused", "stopped", "needs-attention", "waiting-key", "done")
        val parsed = items(statuses.mapIndexed { i, s -> row(id = "r$i", status = s) }.joinToString(",", "[", "]"))
        assertEquals(statuses, parsed.map { it.status })
    }

    @Test fun rejectsUnknownStatus() {
        assertThrows(IllegalArgumentException::class.java) { items("[${row(status = "exploded")}]") }
    }

    @Test fun keepsTheSetLimitAfterAFollowUpRunsPastIt() {
        assertEquals(6, items("[${row(maxTurns = 5, turns = 6)}]").single().turns)
        assertEquals("6 turns · limit 5", turnCount(6, 5))
        assertEquals("1 of 1 turn", turnCount(1, 1))
        assertEquals("3 of 10 turns", turnCount(3, 10))
    }

    @Test fun rejectsTurnCountsOutsideTheLimit() {
        assertThrows(IllegalArgumentException::class.java) { items("[${row(maxTurns = 0, turns = 0)}]") }
        assertThrows(IllegalArgumentException::class.java) { items("[${row(maxTurns = 201, turns = 0)}]") }
        assertThrows(IllegalArgumentException::class.java) { items("[${row(maxTurns = 5, turns = 1001)}]") }
        assertThrows(IllegalArgumentException::class.java) { items("[${row(turns = -1)}]") }
        assertEquals(200L, items("[${row(maxTurns = 200, turns = 200)}]").single().turns)
    }

    @Test fun rejectsDuplicateAndUnsafeIds() {
        assertThrows(IllegalArgumentException::class.java) { items("[${row(id = "a")},${row(id = "a")}]") }
        assertThrows(IllegalArgumentException::class.java) { items("[${row(id = "a/b")}]") }
        assertThrows(IllegalArgumentException::class.java) { items("[${row(id = "")}]") }
    }

    @Test fun rejectsMoreThanFiftyRows() {
        val fifty = (1..50).joinToString(",", "[", "]") { row(id = "r$it") }
        assertEquals(50, items(fifty).size)
        val fiftyOne = (1..51).joinToString(",", "[", "]") { row(id = "r$it") }
        assertThrows(IllegalArgumentException::class.java) { items(fiftyOne) }
    }

    @Test fun actionsFollowStatus() {
        assertEquals(listOf("pause", "stop"), item("running").actions)
        assertEquals(listOf("pause", "stop"), item("queued").actions)
        assertEquals(listOf("pause", "stop"), item("waiting-key").actions)
        assertEquals(listOf("resume", "stop"), item("paused").actions)
        assertEquals(listOf("resume"), item("stopped").actions)
        assertEquals(listOf("stop"), item("needs-attention").actions)
        assertTrue(item("done").actions.isEmpty())
        assertTrue(item("unknown").actions.isEmpty())
    }

    @Test fun providerChoicesStartWithAny() {
        assertEquals(
            listOf("any", "openai", "anthropic", "google", "openrouter", "custom", "lmstudio", "ollama"),
            fleetProviders.keys.toList()
        )
        assertEquals("OpenRouter", fleetProviders["openrouter"])
    }

    @Test fun readsTheQuestionATaskWaitsOn() {
        val waiting = """{"id":"q1","title":"Plan","status":"needs-attention","maxTurns":10,"turns":2,"healthNote":"","question":"Which database?\n‮Use staging or\u0007 prod?"}"""
        val item = Json.parseToJsonElement("[$waiting]").fleetItems().single()
        assertEquals("Which database?\nUse staging or prod?", item.question)
        assertTrue(item.answerable)
        assertEquals("Waiting for your answer", item.statusLabel)
        val running = item.copy(status = "running")
        assertFalse(running.answerable)
        assertEquals("Running", running.statusLabel)
        val approval = items("""[{"id":"q2","title":"Edit","status":"needs-attention","maxTurns":10,"turns":2,"healthNote":""}]""").single()
        assertEquals("", approval.question)
        assertFalse(approval.answerable)
        assertEquals("Review on PC", approval.statusLabel)
        assertEquals(FLEET_QUESTION_LIMIT, ("x".repeat(3000)).questionText().length)
        assertEquals("a\n\nb", "a\n\n\n\n\nb".questionText())
    }

    @Test fun localProvidersSayNoKeyIsNeeded() {
        assertEquals("Runs on LM Studio on your PC. No API key is needed.", newTaskHint("lmstudio"))
        assertEquals("Runs on Ollama on your PC. No API key is needed.", newTaskHint("ollama"))
        assertTrue(newTaskHint("openrouter").startsWith("Uses an API key saved on your PC."))
        assertTrue(localFleetProviders.all { it in fleetProviders })
    }
}
