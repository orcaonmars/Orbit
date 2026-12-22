package com.hydrogen.ai.desktop

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskLeadTest {
    private fun read(change: (String) -> String = { it }) = Json.parseToJsonElement(change(LEAD_REPLY)).leadRun()

    @Test fun readsThePlanAndOffersOnlyADecisionWhileItWaits() {
        val run = checkNotNull(read())
        assertEquals("Add a receipt column", run.goal)
        assertEquals(listOf(1), run.tasks.last().after)
        assertEquals("plan-1", run.revision)
        assertEquals(listOf(DeskLeadAction.Approve, DeskLeadAction.Decline), run.actions)
        assertFalse(run.reviewOnPc)
        assertNull(Json.parseToJsonElement("{}").leadRun())
    }

    @Test fun offersTheActionsOfEachPhaseAndNoneForAnUnknownOne() {
        val expected = mapOf(
            "planning" to listOf(DeskLeadAction.Stop), "running" to listOf(DeskLeadAction.Stop),
            "interrupted" to listOf(DeskLeadAction.Continue, DeskLeadAction.Stop),
            "ready" to emptyList(), "failed" to emptyList(), "stopped" to emptyList(), "applied" to emptyList(), "paused-by-newer-pc" to emptyList()
        )
        for ((phase, actions) in expected) {
            val run = checkNotNull(read { it.replace("\"plan-review\"", "\"$phase\"") })
            assertEquals(phase, run.phase)
            assertEquals(phase, actions, run.actions)
            // A revision is only a decision while the plan waits.
            assertNull(phase, run.revision)
        }
    }

    @Test fun leavesTheDecisionToThePcWhenAnyPartOfThePlanIsNotShownWhole() {
        val changes = listOf<(String) -> String>(
            { it.replace("\"revision\":\"plan-1\"", "\"reviewOnPc\":true") },
            { it.replace("Add a receipt column", "Add [hidden] column") },
            { it.replace("Add a receipt column", "x".repeat(1001)) },
            { it.replace("Add a receipt column", "Add \\u202ea column") },
            { it.replace("Write the column", "Write\\u200b the column") },
            { it.replace("\"scope\":\"src\"", "\"scope\":\"${"s".repeat(301)}\"") }
        )
        for (change in changes) {
            val run = checkNotNull(read(change))
            assertTrue(run.reviewOnPc)
            assertEquals(listOf(DeskLeadAction.Stop), run.actions)
            assertFalse(run.goal.contains('‮'))
        }
    }

    @Test fun tellsPlansApartByWhatTheyWouldDoNotByProgress() {
        val run = checkNotNull(read())
        assertEquals(run.plan, checkNotNull(read { it.replace("\"spentUsd\":0.01", "\"spentUsd\":0.02") }).plan)
        for ((from, to) in listOf("plan-1" to "plan-2", "\"scope\":\"src\"" to "\"scope\":\"docs\"", "\"capUsd\":2" to "\"capUsd\":20", "gpt-5-mini" to "gpt-5")) {
            assertNotEquals(run.plan, checkNotNull(read { it.replace(from, to) }).plan)
        }
    }

    private fun picks(change: (String) -> String = { it }) = checkNotNull(Json.parseToJsonElement(change(LEAD_PICKS_REPLY)).leadRun())

    @Test fun eachTasksModelIsPartOfThePlanAndMustBeShownWhole() {
        val run = picks()
        assertEquals(DeskLeadModel("OpenAI", "gpt-5.5", "high", false), run.models[1])
        assertEquals(0.16 to 3.6, run.tasks[0].estimateUsd)
        for ((from, to) in listOf("\"model\":1" to "\"model\":0", "gpt-5.5" to "gpt-5.4", "Changes the export" to "Something else", "\"role\":\"test\"" to "\"role\":\"scout\"")) {
            assertNotEquals(to, run.plan, picks { it.replace(from, to) }.plan)
        }
        assertTrue(picks { it.replace("gpt-5.5", "gpt-[hidden]") }.reviewOnPc)
        assertTrue(picks { it.replace("Changes the export", "Changes\\u202e") }.reviewOnPc)
        for ((from, to) in listOf("\"model\":1" to "\"model\":2", "[0.16,3.6]" to "[3.6,0.16]", "[0.16,3.6]" to "[1]")) {
            assertTrue(to, runCatching { picks { it.replace(from, to) } }.isFailure)
        }
    }

    @Test fun aModelCanBeChangedOnlyWhileTheWorkIsOpen() {
        fun open(phase: String, state: String, extra: String = "") = picks {
            it.replace("plan-review", phase).replaceFirst("\"state\":\"waiting\"", "\"state\":\"$state\"$extra")
        }.let { it.canAssign(it.tasks[0]) }
        assertTrue(open("plan-review", "waiting"))
        for (state in listOf("waiting", "running")) assertTrue(open("running", state))
        assertTrue(open("running", "asking", ",\"raise\":1"))
        for (state in listOf("asking", "reviewing", "done", "failed", "new-state")) assertFalse(state, open("running", state))
        assertFalse(open("ready", "waiting"))
        assertFalse(checkNotNull(read()).let { it.canAssign(it.tasks[0]) })
        assertFalse(picks { it.replace("\"revision\":\"plan-1\"", "\"reviewOnPc\":true") }.let { it.canAssign(it.tasks[0]) })
    }

    @Test fun refusesAMalformedRun() {
        for ((from, to) in listOf("\"number\":2" to "\"number\":1", "\"turns\":20" to "\"turns\":\"20\"", "\"capUsd\":2" to "\"capUsd\":-1",
            "\"run\":\"run-1\"" to "\"run\":\"../run\"", "\"full\":false" to "\"full\":\"no\"")) {
            assertTrue(to, runCatching { read { it.replace(from, to) } }.isFailure)
        }
    }

    @Test fun anAlertStillFindsItsTaskBelowTheLeadRun() {
        val items = listOf(FleetItem("a", "A", "running", 1, 5, ""))
        assertEquals(3, items.fleetFocusRow("a", creating = false)!!.index)
        assertEquals(4, items.fleetFocusRow("a", creating = false, lead = "run-1")!!.index)
        assertEquals(5, items.fleetFocusRow("a", creating = true, lead = "run-1")!!.index)
    }
}
