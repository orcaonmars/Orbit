package com.hydrogen.ai.desktop

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskGoalTest {
    private fun read(json: String = GOAL_OFFER) = Json.parseToJsonElement(json).goalOffer()
    private fun form(offer: DeskGoalOffer = read()) = DeskGoalForm(1).apply { show(offer); goal = "Add a total"; cap = "2" }

    @Test fun readsProjectsModelsAndLimits() {
        val offer = read()
        assertEquals(listOf("Observatory", "Greenhouse"), offer.projects.map { it.folder.name })
        val use = checkNotNull(offer.projects.first().use)
        assertEquals("choice-1", use.choice)
        assertTrue(use.paid && use.localFirst)
        assertEquals(listOf(true, false), use.workers.map { it.onPc })
        assertNull(offer.projects.last().use)
        assertFalse(offer.busy)
        assertNull(offer.last)
        assertEquals(1000, offer.goalLength)
    }

    @Test fun neverCallsACloudModelLocal() {
        val offer = read(GOAL_OFFER.replace("\"provider\":\"LM Studio\",\"model\":\"local/reader-7b\"", "\"provider\":\"Ollama\",\"model\":\"big:cloud\""))
        assertFalse(offer.projects.first().use!!.workers.first().onPc)
    }

    @Test fun refusesADamagedAnswerAsAWhole() {
        val broken = listOf(
            GOAL_OFFER.replace("\"paid\":true", "\"paid\":1"),
            GOAL_OFFER.replace("\"min\":0.01", "\"min\":\"0.01\""),
            GOAL_OFFER.replace("\"max\":1000", "\"max\":0.001"),
            GOAL_OFFER.replace("\"goalLength\":1000", "\"goalLength\":0"),
            GOAL_OFFER_LAST.replace("\"count\":3", "\"count\":0"),
            GOAL_OFFER_LAST.replace("\"task\":2,", ""),
            GOAL_OFFER_LAST.replace("[\"src/receipt.ts\"]", "[1]")
        )
        for (json in broken) assertTrue(json, runCatching { read(json) }.isFailure)
    }

    @Test fun choosesTheFirstUsableProjectAndNeverAnotherOneLater() {
        val form = form()
        assertEquals("f1", form.project?.folder?.id)
        form.choose(form.offer!!.projects.last())
        assertEquals("f1", form.project?.folder?.id)
        form.show(read(GOAL_OFFER.replace("\"folder\":\"f1\"", "\"folder\":\"f9\"")))
        assertNull(form.project)
        assertNull(form.ready())
        assertEquals("Add a total", form.goal)
    }

    @Test fun needsACapInRangeWithNoHiddenDefault() {
        val form = form(read(GOAL_OFFER.replace("\"min\":0.01", "\"min\":0.5").replace("\"max\":1000", "\"max\":10")))
        for (text in listOf("", " ", "0", "0.49", "10.01", "2.001", "-2", "two")) {
            form.cap = text
            assertNull(text, form.ready())
        }
        for ((text, value) in listOf("0.5" to 0.5, "10" to 10.0, "2,50" to 2.5)) {
            form.cap = text
            assertEquals(text, value, form.ready()!!.capUsd, 0.0)
        }
    }

    @Test fun countsTheGoalAsOneLineLikeThePc() {
        val form = form()
        form.goal = "  Add a total\n\n and\ttest it "
        assertEquals("Add a total and test it", form.ready()!!.goal)
        form.goal = "a".repeat(1000) + "\n"
        assertNotNull(form.ready())
        form.goal = "a".repeat(1003)
        assertEquals(3, form.over)
        assertNull(form.ready())
        form.goal = " \n "
        assertNull(form.ready())
    }

    @Test fun deletingTheLastCopiesNeedsItsOwnAgreementForThatExactList() {
        val form = form(read(GOAL_OFFER_LAST))
        val last = form.offer!!.last!!
        assertEquals(listOf(listOf("src/receipt.ts"), null), last.copies.map { it.files })
        assertEquals(3, last.copies.first().count)
        assertNull(form.ready())
        form.agree(last, true)
        assertEquals("clear-1", form.ready()!!.clear)
        form.agree(last, false)
        assertNull(form.ready())
        form.agree(last, true)
        form.show(read(GOAL_OFFER_LAST.replace("clear-1", "clear-2")))
        assertFalse(form.clearing)
        assertNull(form.ready())
        // An agreement to a list that is no longer on screen counts for nothing.
        form.agree(last, true)
        assertNull(form.ready())
    }

    @Test fun aLastRunWithoutAClearNameOrARunUnderWayStartsNothing() {
        val stuck = form(read(GOAL_OFFER_LAST.replace("\"clear\":\"clear-1\",", "")))
        stuck.agree(stuck.offer!!.last!!, true)
        assertNull(stuck.ready())
        assertNull(form(read(GOAL_OFFER.dropLast(1) + ",\"busy\":true}")).ready())
    }
}
