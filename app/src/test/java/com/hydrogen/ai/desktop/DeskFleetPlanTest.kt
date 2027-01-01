package com.hydrogen.ai.desktop

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskFleetPlanTest {
    private val plan = "e912d538-af81-44a0-8bb5-5d29df810c47"

    private fun row(id: String, status: String = "running", planJson: String? = null, title: String = "Task $id") =
        """{"id":"$id","title":"$title","status":"$status","maxTurns":10,"turns":2,"healthNote":""""" +
            (planJson?.let { ""","plan":$it""" } ?: "") + "}"

    private fun items(vararg rows: String) = Json.parseToJsonElement(rows.joinToString(",", "[", "]")).fleetItems()

    @Test
    fun readsAPlanPlaceAndKeepsItsTasksTogetherInOrder() {
        val list = items(
            row("solo"),
            row("third", planJson = """{"id":"$plan","number":3,"total":3}"""),
            row("other"),
            row("first", planJson = """{"id":"$plan","number":1,"total":3}""")
        )
        assertEquals(FleetPlanRef(plan, 3, 3), list[1].plan)
        assertEquals(listOf("solo", "first", "third", "other"), list.planOrdered().map { it.id })
    }

    @Test
    fun focusesTheExactWorkerWithoutBreakingEitherPlanGroup() {
        val otherPlan = "d9ba4e38-53d1-4c57-af60-789fe3975104"
        fun worker(id: String, planId: String, number: Int) = row(
            id, status = "needs-attention", title = "Review",
            planJson = """{"id":"$planId","number":$number,"total":2}"""
        )
        val ordered = items(
            row("solo"), worker("a2", plan, 2), worker("b2", otherPlan, 2),
            worker("b1", otherPlan, 1), worker("a1", plan, 1)
        ).planOrdered()
        assertEquals(listOf("solo", "a1", "a2", "b1", "b2"), ordered.map { it.id })
        assertEquals(FleetFocusRow("a2", 5), ordered.fleetFocusRow("a2", creating = false))
        assertEquals(FleetFocusRow("a2", 6), ordered.fleetFocusRow("a2", creating = true))

        // The same title and plan position are not a fallback for an absent task.
        val currentRows = ordered.filter { it.plan?.id == otherPlan }
        assertNull(currentRows.fleetFocusRow("a2", creating = true))
        assertEquals(FleetFocusRow("b2", 4), currentRows.fleetFocusRow("b2", creating = false))
        assertNull(emptyList<FleetItem>().fleetFocusRow("a2", creating = false))
        assertNull(ordered.fleetFocusRow(null, creating = false))
        assertEquals(FleetFocusRow("a2", 6), ordered.fleetFocusRow("a2", creating = false, lead = "run"))
        val run = checkNotNull(ordered.fleetFocusRow("run", creating = true, lead = "run"))
        assertTrue(run.matchesPlacement(run, 3, "lead"))
    }

    @Test
    fun aScrollIsCurrentOnlyAfterTheNewExactPlacementLands() {
        val task = row("focus", title = "Review")
        val other = row("other", title = "Review")
        val original = checkNotNull(items(task, other).planOrdered().fleetFocusRow("focus", creating = false))
        val moved = checkNotNull(items(other, task).planOrdered().fleetFocusRow("focus", creating = false))
        val withCard = checkNotNull(items(other, task).planOrdered().fleetFocusRow("focus", creating = true))

        assertEquals(3, original.index)
        assertEquals(4, moved.index)
        assertEquals(5, withCard.index)
        assertFalse(original.matchesPlacement(moved, 3, "task-focus"))
        assertFalse(moved.matchesPlacement(withCard, 4, "task-focus"))
        assertFalse(withCard.matchesPlacement(withCard, 4, "task-focus"))
        assertFalse(withCard.matchesPlacement(withCard, 5, "task-other"))
        assertFalse(withCard.matchesPlacement(null, 5, "task-focus"))
        assertTrue(withCard.matchesPlacement(withCard, 5, "task-focus"))
    }

    @Test
    fun ignoresAMalformedPlanInsteadOfDroppingTheTask() {
        val list = items(
            row("a", planJson = """{"id":"not-a-uuid","number":1,"total":2}"""),
            row("b", planJson = """{"id":"$plan","number":4,"total":3}"""),
            row("c", planJson = """{"id":"$plan","number":1,"total":99}"""),
            row("d", planJson = "\"plan\"")
        )
        assertEquals(4, list.size)
        list.forEach { assertNull(it.plan) }
    }

    @Test
    fun stoppingARunningPlanTaskSaysItStopsThePlan() {
        val (running, stopped) = items(
            row("a", planJson = """{"id":"$plan","number":1,"total":2}"""),
            row("b", status = "stopped", planJson = """{"id":"$plan","number":2,"total":2}""")
        )
        assertEquals("Stop plan", running.actionLabel("stop"))
        assertEquals("Pause", running.actionLabel("pause"))
        assertEquals("Resume", stopped.actionLabel("resume"))
        assertEquals("Stop", items(row("solo")).single().actionLabel("stop"))
    }
}
