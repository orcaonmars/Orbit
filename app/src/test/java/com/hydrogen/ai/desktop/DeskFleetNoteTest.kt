package com.hydrogen.ai.desktop

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class DeskFleetNoteTest {

    private fun row(noteJson: String) = Json.parseToJsonElement(
        """[{"id":"task-1","title":"Fix docs","status":"running","maxTurns":10,"turns":2,"healthNote":$noteJson}]"""
    )

    @Test
    fun controlCharacterOnlyNoteIsMissing() {
        assertEquals("", row("\"\\u0000\"").fleetItems().single().note)
    }

    @Test
    fun formatCharacterOnlyNoteIsMissing() {
        assertEquals("", row("\"\\u200b\\u0007\"").fleetItems().single().note)
    }

    @Test
    fun blankNoteStaysMissingAndRealNoteIsCleaned() {
        assertEquals("", row("\"   \"").fleetItems().single().note)
        assertEquals("Slow replies", row("\"Slow\\u0000 replies \"").fleetItems().single().note)
        assertEquals("Fix docs", row("\"ok\"").fleetItems().single().title)
    }

    @Test
    fun budgetIsOptionalAndCleaned() {
        val base = """{"id":"task-1","title":"Fix docs","status":"running","maxTurns":10,"turns":2,"healthNote":"""""
        assertEquals("", Json.parseToJsonElement("[$base}]").fleetItems().single().budget)
        assertEquals("2 h left", Json.parseToJsonElement("[$base,\"budget\":\"2 h\\u0000 left\"}]").fleetItems().single().budget)
        assertEquals("", Json.parseToJsonElement("[$base,\"budget\":7}]").fleetItems().single().budget)
    }
}
