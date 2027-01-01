package com.hydrogen.ai.desktop

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskPullsTest {
    private fun works(json: String) = Json.parseToJsonElement(json).pulls()
    private val fix = works(PULLS_FIX).works.single()
    private val list = works(PULLS_LIST).works.single()
    private fun push(json: String = PULL_PUSH) = Json.parseToJsonElement(json).pullReview(fix)
    private fun merge(json: String = PULL_MERGE) = Json.parseToJsonElement(json).pullReview(list)

    @Test fun readsTheWorkAndWhatItWaitsFor() {
        assertTrue(works(PULLS_FIX).mayAllow)
        assertFalse(works(PULLS_FIX.replace("\"mayAllow\":true,", "")).mayAllow)
        assertFalse(works(PULLS_FIX.replace("\"mayAllow\":true", "\"mayAllow\":\"true\"")).mayAllow)
        assertEquals(listOf(DeskPullAsk.Push, 12, 1, 2), listOf(fix.asks, fix.current.number, fix.attempt, fix.attempts))
        assertEquals(listOf(DeskPullAsk.Merge, 13), listOf(list.asks, list.current.number))
        // Only work that waits can ask, and only for something this phone knows.
        assertNull(works(PULLS_FIX.replace("\"state\":\"review\"", "\"state\":\"working\"")).works.single().asks)
        assertNull(works(PULLS_FIX.replace("\"push\"", "\"delete\"")).works.single().asks)
    }

    @Test fun refusesAListItCanNotTrust() {
        val one = PULLS_FIX.substringAfter("[").dropLast(2)
        for (bad in listOf(PULLS_FIX.replace("\"at\":0", "\"at\":1"), PULLS_FIX.replace("\"w1\"", "\"../w1\""), """{"works":[$one,$one]}""", """{"works":[${List(101) { one }.joinToString(",")}]}"""))
            assertThrows(bad.take(80), IllegalArgumentException::class.java) { works(bad) }
    }

    @Test fun showsNewWorkFirstAndOnlyTheLastOneThatIsDone() {
        fun work(id: String, state: String) = fix.copy(id = id, state = state)
        val all = DeskPulls(listOf(work("a", "done"), work("b", "stopped"), work("c", "done"), work("d", "working")))
        assertEquals(listOf("d", "b", "c"), all.shown.map { it.id })
    }

    @Test fun offersAYesOnlyForWhatIsAllOnScreen() {
        assertEquals("push-review", push().review)
        assertEquals("merge-review", merge().review)
        val pushes = listOf(
            PULL_PUSH.replace("\"review\":\"push-review\"", "\"onPc\":true"), PULL_PUSH.replace("\"review\"", "\"onPc\":false,\"review\""),
            PULL_PUSH.replace(Regex("\"files\":\\[.*],"), "\"files\":[],"), PULL_PUSH.replace(Regex(",\"patch\":\"[^\"]*\""), ""),
            PULL_PUSH.replace("+right", "+right\\u202e"), PULL_PUSH.replace("\"path\":\"a.md\"", "\"path\":\"a\\u202e.md\""),
            PULL_PUSH.replace("\"branch\":\"receipt\"", "\"branch\":\"rec\\u202eeipt\""), PULL_PUSH.replace("\"base\":\"main\"", "\"base\":\"\""),
            PULL_PUSH.replace("@@ -1 +1 @@", "nothing")
        )
        pushes.forEachIndexed { index, json -> assertNull("push $index", push(json).review) }
        val merges = listOf(PULL_MERGE.replace("squash", "octopus"), PULL_MERGE.replace("passed", "failed"), PULL_MERGE.replace("\"branch\":\"print\"", "\"branch\":\"a\\nb\""))
        merges.forEachIndexed { index, json -> assertNull("merge $index", merge(json).review) }
    }

    @Test fun refusesAnAnswerAboutSomethingElse() {
        for (bad in listOf(PULL_PUSH.replace("\"w1\"", "\"w2\""), PULL_PUSH.replace("\"number\":12", "\"number\":13"), PULL_PUSH.replace("\"kind\":\"push\"", "\"kind\":\"merge\"")))
            assertThrows(bad.take(60), IllegalArgumentException::class.java) { push(bad) }
        assertTrue(push().matches(fix))
        assertFalse(merge().matches(list.copy(at = 0)))
        assertFalse(push().matches(fix.copy(asks = null)))
    }
}
