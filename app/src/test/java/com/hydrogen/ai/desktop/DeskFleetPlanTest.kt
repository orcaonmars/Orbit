package com.hydrogen.ai.desktop

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeskFleetPlanTest {
    private val plan = "e912d538-af81-44a0-8bb5-5d29df810c47"

    private fun row(id: String, status: String = "running", planJson: String? = null) =
        """{"id":"$id","title":"Task $id","status":"$status","maxTurns":10,"turns":2,"healthNote":""""" +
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
