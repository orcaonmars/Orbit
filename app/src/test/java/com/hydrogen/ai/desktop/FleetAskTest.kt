package com.hydrogen.ai.desktop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FleetAskTest {
    private val id = "0b9f1f52-6d1b-4b6e-9a51-3d6a0f6f2c11"
    private val command = """{"id":"$id","kind":"run_command","status":"pending","title":"npm test","command":"npm test","risks":["The agent runs this itself"]}"""
    private val edit = """{"id":"$id","kind":"edit_file","status":"pending","title":"notes.md","diff":"--- a/notes.md\n+++ b/notes.md\n@@ -1 +1 @@\n-old\n+new\n"}"""

    private fun item(approval: String, status: String = "needs-attention") = Json.parseToJsonElement(
        """[{"id":"t","title":"Tidy","status":"$status","maxTurns":10,"turns":0,"healthNote":"","approval":$approval}]"""
    ).fleetItems().single()
    private fun ask(step: String) = item("""{"id":"$id","step":$step}""").ask!!

    @Test fun aWholeCommandNeedsASecondYesAndNamesItsRequest() {
        val ask = ask(command)
        assertEquals("npm test", ask.step!!.command)
        assertThrows(IllegalArgumentException::class.java) { ask.answer(approve = true, confirmRisk = false) }
        assertEquals("""{"task":"t","approval":"$id","approve":true,"confirmRisk":true}""", ask.answer(approve = true, confirmRisk = true).toString())
        assertEquals("""{"task":"t","approval":"$id","approve":false}""", ask.answer(approve = false, confirmRisk = true).toString())
    }

    @Test fun anEditIsShownAsADiff() {
        val ask = ask(edit)
        assertTrue("+new" in ask.step!!.diff!!)
        assertEquals("""{"task":"t","approval":"$id","approve":true}""", ask.answer(approve = true, confirmRisk = false).toString())
    }

    @Test fun whatIsNotShownWholeCanOnlyBeDeclined() {
        val asks = listOf(
            item("""{"id":"$id"}""").ask!!, ask("null"), ask("[]"), ask("{}"),
            ask(command.replace(id, "1$id".take(36))), ask(command.replace("pending", "done")),
            ask(command.replace("\"command\":\"npm test\"", "\"command\":\"npm\\u202e test\"")),
            ask(command.replace("run_command", "browse_page")), ask(edit.replace("\"title\"", "\"diffTruncated\":true,\"title\""))
        )
        for (ask in asks) {
            assertNull(ask.step)
            assertThrows(IllegalArgumentException::class.java) { ask.answer(approve = true, confirmRisk = true) }
            assertFalse("true" in ask.answer(approve = false, confirmRisk = false).toString())
        }
    }

    @Test fun aRequestExistsOnlyWhileTheTaskWaitsAndWithAnExactId() {
        assertNull(item("""{"id":"$id","step":$command}""", status = "running").ask)
        for (bad in listOf("null", "[]", "\"$id\"", "{}", """{"id":1}""", """{"id":"../x"}""")) assertNull(item(bad).ask)
        // Another preview under the same id is another request to the phone.
        assertNotEquals(ask(command), ask(command.replace("npm test", "npm run build")))
        assertEquals("Waiting for your answer", item("""{"id":"$id","step":$command}""").statusLabel)
        assertEquals("Review on PC", item("""{"id":"$id"}""").statusLabel)
    }

    @Test fun eachRequestAlertsOnce() {
        fun rows(approval: String) = alertRows(listOf(item("""{"id":"$approval"}""")), emptyList())
        val changes = DesktopAlertTransitions()
        assertTrue(changes.update(rows(id)).alerts.isEmpty())
        assertTrue(changes.update(rows(id)).alerts.isEmpty())
        val next = changes.update(rows(id.replace("0b9f", "1c2d")))
        assertEquals(listOf(DesktopAlert(DesktopTaskKey(AlertArea.FLEET, "t"), AlertKind.ATTENTION, "Tidy")), next.alerts)
    }

    @Test fun onlyTheLiteralCapabilityOffersAnswers() {
        fun info(extra: String) = Json.parseToJsonElement(
            """{"protocol":1,"device":{"id":"d"},"desk":{"name":"PC","version":"9"},"folders":[]$extra}"""
        ).jsonObject.info("d")
        assertTrue(info(""","fleetDecide":true""").fleetDecide)
        for (extra in listOf("", ""","fleetDecide":false""", ""","fleetDecide":"true"""", ""","fleetDecide":1""")) assertFalse(info(extra).fleetDecide)
    }
}
