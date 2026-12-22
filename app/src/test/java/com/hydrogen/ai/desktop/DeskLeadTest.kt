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

    private fun capped(value: String, phase: String = "running", extra: String = "") = picks {
        it.replace("plan-review", phase).replaceFirst("\"state\":\"waiting\"", "\"state\":\"capped\",\"capped\":$value$extra")
    }

    @Test fun aCappedTaskOffersExactlyTheAmountsThePcSent() {
        val run = capped("""{"spentMicros":90000,"capMicros":100000,"raise":{"addMicros":100000,"runCapMicros":2500000}}""")
        val task = run.tasks[0]
        assertEquals(DeskLeadCapped(90_000, 100_000, DeskLeadRaise(100_000, 2_500_000)), task.capped)
        assertEquals(DeskLeadRaise(100_000, 2_500_000), run.raiseFor(task))
        assertTrue(run.canAssign(task) && run.canLeaveOut(task))
        assertEquals(DeskLeadRaise(100_000), capped("""{"spentMicros":0,"capMicros":0,"raise":{"addMicros":100000}}""").tasks[0].capped?.raise)

        val most = capped("""{"spentMicros":90000,"capMicros":100000}""")
        assertNull(most.raiseFor(most.tasks[0]))
        assertTrue(most.canLeaveOut(most.tasks[0]))
        val raced = capped("""{"spentMicros":90000,"capMicros":100000}""", extra = ",\"race\":1")
        assertFalse(raced.canAssign(raced.tasks[0]))
        assertTrue(raced.canLeaveOut(raced.tasks[0]))
        val ended = capped("""{"spentMicros":90000,"capMicros":100000,"raise":{"addMicros":100000}}""", "stopped")
        assertNull(ended.raiseFor(ended.tasks[0]))
        assertFalse(ended.canLeaveOut(ended.tasks[0]))
        // An older PC sends neither the state nor the amounts.
        assertNull(picks().tasks[0].capped)
    }

    @Test fun refusesMalformedCapAmounts() {
        for (value in listOf("1", "null", "{}", """{"spentMicros":-1,"capMicros":1}""", """{"spentMicros":1.5,"capMicros":2}""", """{"spentMicros":"1","capMicros":2}""",
            """{"spentMicros":1}""", """{"spentMicros":1,"capMicros":2,"raise":{}}""", """{"spentMicros":1,"capMicros":2,"raise":{"addMicros":0}}""",
            """{"spentMicros":1,"capMicros":2,"raise":{"addMicros":1,"runCapMicros":-1}}""", """{"spentMicros":1,"capMicros":2,"raise":{"addMicros":1000000001}}""")) {
            assertTrue(value, runCatching { capped(value) }.isFailure)
        }
    }

    @Test fun showsEveryDigitOfAnAmountToAllow() {
        for ((micros, text) in listOf(100_000L to "0.10", 2_500_000L to "2.50", 20_000_000L to "20.00", 105_001L to "0.105001")) assertEquals(text, exactDollars(micros))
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
