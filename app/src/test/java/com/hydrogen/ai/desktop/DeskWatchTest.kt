package com.hydrogen.ai.desktop

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskWatchTest {
    private fun fleetWord(status: String?, health: String? = null) = DeskWatch.fleet(status, health).label.text

    @Test
    fun fleetStatusesUseTheDesktopWords() {
        assertEquals("Watching", fleetWord("running", "healthy"))
        assertEquals("Watching", fleetWord("queued"))
        assertEquals("Watching", fleetWord("waiting-key"))
        assertEquals("Needs you", fleetWord("needs-attention"))
        assertEquals("Paused", fleetWord("paused"))
        assertEquals("Paused", fleetWord("stopped"))
        assertEquals("Done", fleetWord("done", "finished"))
    }

    @Test
    fun aStalledRunningTaskReadsAsRestarted() {
        val view = DeskWatch.fleet("running", "stalled")
        assertEquals(WatchLabel.Restarted, view.label)
        assertEquals(WatchTone.Active, view.tone)
        // Stalled health on a task that is no longer running keeps the status word.
        assertEquals("Paused", fleetWord("paused", "stalled"))
    }

    @Test
    fun tonesMatchTheDesktop() {
        assertEquals(WatchTone.Active, DeskWatch.fleet("running").tone)
        assertEquals(WatchTone.Quiet, DeskWatch.fleet("queued").tone)
        assertEquals(WatchTone.Attention, DeskWatch.fleet("needs-attention").tone)
        assertEquals(WatchTone.Quiet, DeskWatch.fleet("done").tone)
    }

    @Test
    fun unknownOrMissingValuesDegradeToOff() {
        listOf(null, "", "   ", "archived", "RUNNING").forEach {
            val view = DeskWatch.fleet(it, "whatever")
            assertEquals(WatchLabel.Off, view.label)
            assertEquals(WatchTone.Quiet, view.tone)
        }
        assertEquals(WatchLabel.Watching, DeskWatch.fleet("running", null).label)
        assertEquals(WatchLabel.Watching, DeskWatch.fleet("running", "unknown-health").label)
        assertEquals(WatchLabel.Off, DeskWatch.task(null).label)
        assertEquals(WatchLabel.Off, DeskWatch.task("sleeping").label)
    }

    @Test
    fun codingTasksUseTheSameWords() {
        assertEquals("Watching", DeskWatch.task("working").label.text)
        assertEquals("Needs you", DeskWatch.task("waiting").label.text)
        assertEquals("Done", DeskWatch.task("finished").label.text)
        assertEquals("Paused", DeskWatch.task("idle").label.text)
        val review = DeskWatch.task("working", 2)
        assertEquals(WatchLabel.NeedsYou, review.label)
        assertEquals("2 steps need your review.", review.detail)
        assertEquals("1 step needs your review.", DeskWatch.task("finished", 1).detail)
    }

    @Test
    fun everyViewHasAnAccessibleSentence() {
        val views = listOf("running", "queued", "waiting-key", "needs-attention", "paused", "stopped", "done", null)
            .map { DeskWatch.fleet(it) } + DeskWatch.fleet("running", "stalled")
        views.forEach {
            assertTrue(it.accessibleLabel.startsWith("Status: ${it.label.text}. "))
            assertTrue(it.detail.isNotBlank() && it.detail.endsWith("."))
        }
        assertEquals(WatchLabel.entries.toSet(), views.map { it.label }.toSet())
    }

    @Test
    fun fleetListKeepsRowsWithUnknownOrMissingStatus() {
        val rows = Json.parseToJsonElement(
            """
            [
              {"id":"a1","title":"Known","status":"running","health":"stalled","healthNote":"Silent step","turns":3,"maxTurns":10},
              {"id":"b2","title":"Newer","status":"archived","healthNote":"","turns":0,"maxTurns":5},
              {"id":"c3","title":"Bare","turns":1,"maxTurns":2},
              {"id":"d4","title":"Odd","status":7,"health":null,"turns":0,"maxTurns":1}
            ]
            """
        ).fleetItems()
        assertEquals(listOf("Restarted", "Off", "Off", "Off"), rows.map { it.watch.label.text })
        assertEquals("Silent step", rows[0].note)
        assertEquals(listOf("pause", "stop"), rows[0].actions)
        assertTrue(rows.drop(1).all { it.actions.isEmpty() })
    }

    @Test
    fun taskSummaryAcceptsAnUnknownState() {
        val summary = Json.parseToJsonElement(
            """{"id":"t1","title":"Fix","folder":"app","mode":"act","state":"rebuilding","pending":0}"""
        ).let { kotlinx.serialization.json.JsonArray(listOf(it)) }.summaries().single()
        assertEquals(WatchLabel.Off, DeskWatch.task(summary.state, summary.pending).label)
    }
}
