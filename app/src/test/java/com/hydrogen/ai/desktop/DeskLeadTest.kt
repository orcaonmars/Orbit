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

    @Test fun whatTheModelSawInAScreenshotIsPartOfThePlan() {
        fun shot(text: String) = read { it.replace("\"commit\"", "\"shot\":\"$text\",\"commit\"") }!!
        val run = shot("The total is cut off")
        assertEquals("The total is cut off", run.shot)
        assertEquals("plan-1", run.revision)
        assertTrue(run.plan != read()!!.plan)
        assertEquals("", read()!!.shot)
        // An approval covers these words too, so a part that can't be shown leaves the decision to the PC.
        assertNull(shot("a".repeat(1501)).revision)
    }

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

    @Test fun readsTheUnknownPartOfTheSpendingWhenThePcSendsIt() {
        val run = checkNotNull(read())
        assertNull("An older PC doesn’t say", run.unknownUsd)
        val held = checkNotNull(read { it.replace("\"spentUsd\":0.01", "\"spentUsd\":0.21,\"unknownUsd\":0.2") })
        assertEquals(0.21, checkNotNull(held.spentUsd), 0.0)
        assertEquals(0.2, checkNotNull(held.unknownUsd), 0.0)
        assertEquals(0.0, checkNotNull(checkNotNull(read { it.replace("\"spentUsd\":0.01", "\"spentUsd\":0,\"unknownUsd\":0") }).unknownUsd), 0.0)
        // Progress, not part of what an approval covers.
        assertEquals(run.plan, held.plan)
        assertTrue(runCatching { read { it.replace("\"spentUsd\":0.01", "\"spentUsd\":0.21,\"unknownUsd\":-1") } }.isFailure)
    }

    @Test fun leavesOnlyTheUnknownCostSentenceOutOfAProblem() {
        val open = "Part of the cost is unknown. The Fleet lead tab on the PC shows for which model."
        fun shown(problem: String, amounts: String = "\"spentUsd\":0,\"unknownUsd\":0") =
            checkNotNull(read { it.replace("\"spentUsd\":0.01", "$amounts,\"problem\":\"$problem\"") }).shownProblem
        assertEquals("", shown(open))
        assertEquals("It stopped.", shown("It stopped. $open"))
        assertEquals("It stopped.", shown("It stopped."))
        // Shortened, changed or followed by something else, it is shown as it came.
        for (text in listOf("It stopped. ${open.dropLast(9)}", "$open It stopped.", "It stopped. Part of the cost is unknown."))
            assertEquals(text, shown(text))
        // The cost line says it only for 0. An amount held for one model doesn’t cover another without one.
        for (amounts in listOf("\"spentUsd\":0.01", "\"spentUsd\":0.21,\"unknownUsd\":0.2")) assertEquals("It stopped. $open", shown("It stopped. $open", amounts))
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

    @Test fun saysWhenAStrongerModelWouldTakeATaskOffThePc() {
        fun leaving(from: Pair<String, String>, to: Pair<String, String>) = picks {
            it.replace("plan-review", "running").replaceFirst("\"state\":\"waiting\"", "\"state\":\"asking\",\"raise\":1").replaceFirst("\"model\":1", "\"model\":0")
        }.copy(models = listOf(from, to).map { (provider, model) -> DeskLeadModel(provider, model, "", false) }).let { it.leavingPc(it.tasks[0]) }
        val local = "LM Studio" to "reader-7b"
        val hosted = "OpenAI" to "gpt-5.5"
        val cloud = "Ollama" to "gpt-oss:120b-cloud"
        val unknown = "New service" to "model-1"
        for (from in listOf(local, "Ollama" to "qwen3", "Ollama" to "cloud-notes:7b")) {
            for (to in listOf(hosted, cloud, "Ollama" to "glm-4.6:CLOUD")) assertEquals("$from $to", true, leaving(from, to)?.hosted)
            assertNull(leaving(from, "Ollama" to "qwen3:32b"))
            assertEquals(false, leaving(from, unknown)?.hosted)
        }
        for (from in listOf(hosted, cloud)) for (to in listOf("Anthropic" to "claude", cloud, unknown, local)) assertNull("$from $to", leaving(from, to))
        // A task that may be on the PC now is not said to be hosted already.
        assertEquals(true, leaving(unknown, hosted)?.hosted)
        assertNull(leaving(unknown, local))
        assertFalse(DeskLeadModel("New service", "model-1", "", true).onPc)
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

    private val patch = """===\n--- a/src/a.md\n+++ b/src/a.md\n@@ -1,2 +1,3 @@\n one\n-two\n+2\n+three\n"""

    private fun review(change: (String) -> String = { it }) = Json.parseToJsonElement(change(
        """{"run":"run-1","review":"review-1","expires":5,"branch":"main","from":"aaaaaaaaaaaa","to":"bbbbbbbbbbbb","moved":false,"tested":"passed","files":[{"path":"src/a.md","patch":"$patch"}]}"""
    )).leadReview("run-1")

    @Test fun onlyACompleteAndCheckedResultCanBeApproved() {
        assertEquals("review-1", review()?.review)
        assertEquals("review-1", review { it.replace("passed", "off") }?.review)
        assertNull(Json.parseToJsonElement("""{"applied":true}""").leadReview("run-1"))
        // Even when the PC still names a result.
        for ((from, to) in listOf("passed" to "needed", "passed" to "future", "\"moved\":false" to "\"moved\":false,\"applyOnPc\":true", "}]}" to "},{\"path\":\"logo.png\"}]}",
            "three" to "th\\u202eree", "three" to "th\\u0007ree", "src/a.md\",\"patch" to "src/\\u202ea.md\",\"patch", patch to "", "\"main\"" to "\"ma\\u202ein\"")) {
            val shown = checkNotNull(review { it.replaceFirst(from, to) }) { to }
            assertNull(to, shown.review)
        }
        assertTrue(checkNotNull(review { it.replace("}]}", "},{\"path\":\"logo.png\"}]}") }).partial)
        assertTrue(checkNotNull(review { it.replace(Regex("\"files\":.*"), "\"files\":[]}") }).partial)
    }

    @Test fun refusesAMalformedOrOversizedReview() {
        for ((from, to) in listOf("run-1" to "run-2", "review-1" to "../x", "\"main\"" to "\"\"", "false" to "1", "three" to "x".repeat(60_000), "src/a.md\",\"patch" to "x".repeat(301) + "\",\"patch")) {
            assertTrue(from, runCatching { review { it.replaceFirst(from, to) } }.isFailure)
        }
        val file = """{"path":"a","patch":"@@ -1 +1 @@\n+${"x".repeat(50_000)}"}"""
        assertTrue(runCatching { review { it.replace(Regex("\"files\":.*")) { "\"files\":[" + List(13) { file }.joinToString(",") + "]}" } } }.isFailure)
    }

    @Test fun namesChangedFilesThatTheChecksRelyOn() {
        fun touched(value: String) = review { it.replace("\"files\":", "\"touched\":$value,\"files\":") }
        assertEquals(emptyList<String>(), review()?.touched)
        assertEquals(listOf("src/a.test.ts", "package.json"), touched("""["src/a.test.ts","package.json"]""")?.touched)
        // It informs the owner and never withholds the approval.
        assertEquals("review-1", touched("""["src/a.test.ts"]""")?.review)
        assertEquals(listOf("a tset", "b c"), touched("""["a\u202etset","b\nc"]""")?.touched)
        assertEquals(50, touched(List(50) { "\"${"x".repeat(300)}\"" }.toString())?.touched?.size)
        for (value in listOf("null", "1", "{}", "\"a\"", "[1]", "[null]", "[[]]", "[\"\"]", "[\"${"x".repeat(301)}\"]", List(51) { "\"a\"" }.toString())) {
            assertTrue(value.take(40), runCatching { touched(value) }.isFailure)
        }
    }

    @Test fun numbersTheLinesOfTheNewFile() {
        val shown = deskPatch("===\n--- a/x\n+++ b/x\n@@ -1,3 +1,3 @@\n one\r\n-two\n+--- 2\n+++ three\n\\ No newline at end of file\n@@ -20 +21,2 @@ x\n-a\n+b\n+c\n")
        assertFalse(shown.added || shown.removed)
        assertEquals(listOf("@@ -1,3 +1,3 @@" to null, " one" to 1, "-two" to null, "+--- 2" to 2, "+++ three" to 3, "\\ No newline at end of file" to null,
            "@@ -20 +21,2 @@ x" to null, "-a" to null, "+b" to 21, "+c" to 22), shown.lines.map { it.text to it.line })
        assertTrue(deskPatch("--- /dev/null\n+++ b/x\n@@ -1,0 +1,1 @@\n+a").added)
        assertTrue(deskPatch("--- a/x\n+++ /dev/null\n@@ -1,1 +1,0 @@\n-a").removed)
    }

    @Test fun onlyAFinishedRunCanBeReviewedHere() {
        val ready = picks { it.replace("plan-review", "ready").replace("\"full\":", "\"canReview\":true,\"check\":\"failed\",\"full\":").replaceFirst("\"state\":\"waiting\"", "\"state\":\"done\"") }
        assertTrue(ready.canReview)
        assertEquals("failed", ready.check)
        assertEquals(listOf(1), ready.changeable.map { it.number })
        assertFalse(picks { it.replace("\"full\":", "\"canReview\":true,\"full\":") }.canReview)
        assertFalse(picks { it.replace("plan-review", "ready") }.canReview)
    }

    @Test fun readsGuidanceAnotherTryAndTheFilesInTheWay() {
        val run = checkNotNull(read { it.replace("plan-review", "running").replace("\"log\":", "\"notes\":[{\"text\":\"Keep it short\"},{\"text\":\"Use CSV\",\"task\":2}],\"log\":")
            .replaceFirst("\"state\":\"waiting\"", "\"state\":\"done\"") })
        assertEquals(listOf(DeskLeadNote("Keep it short", null), DeskLeadNote("Use CSV", 2)), run.notes)
        assertEquals(listOf(2), run.guidable.map { it.number })
        assertFalse(run.canRetry)
        assertTrue(run.clash.isEmpty())
        assertTrue(checkNotNull(read()).guidable.isEmpty())
        val clash = checkNotNull(read { it.replace("plan-review", "ready").replace("\"full\":", "\"canReview\":true,\"canRetry\":true,\"clash\":[\"src/a.md\"],\"full\":") })
        assertEquals(listOf("src/a.md"), clash.clash)
        assertTrue(clash.canRetry)
    }

    @Test fun anotherTryMakesANewPlanOnlyWhenNoneWasApproved() {
        val stopped = { text: String -> text.replace("plan-review", "stopped").replace("\"state\":\"waiting\"", "\"state\":\"skipped\"") }
        assertTrue(checkNotNull(read(stopped)).planless)
        assertFalse(checkNotNull(read { stopped(it).replaceFirst("\"attempt\":0", "\"attempt\":1") }).planless)
        assertFalse(checkNotNull(read { stopped(it).replace("\"kind\":\"plan-drafted\"", "\"kind\":\"plan-approved\"") }).planless)
    }

    @Test fun aPlanWithOtherGuidanceIsAnotherPlan() {
        assertNotEquals(checkNotNull(read()).plan, checkNotNull(read { it.replace("\"log\":", "\"notes\":[{\"text\":\"Use CSV\"}],\"log\":") }).plan)
        // Text that isn't shown whole leaves the decision to the PC.
        assertTrue(checkNotNull(read { it.replace("\"log\":", "\"notes\":[{\"text\":\"" + "x".repeat(501) + "\"}],\"log\":") }).reviewOnPc)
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
