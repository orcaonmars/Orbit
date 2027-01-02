package com.hydrogen.ai.desktop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskMessagesTest {
    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private val summaryJson =
        """{"id":"t1","title":"Fix tests","folder":"repo","mode":"plan","state":"idle","pending":0}"""

    private fun baseTask(): DeskTask = obj(
        """{"seq":3,"task":{"id":"t1","title":"Fix tests","folder":"repo","mode":"plan","state":"idle","pending":0,
            "messages":[{"id":"m1","role":"user","text":"hi","status":"done"}],
            "steps":[],"planReady":true}}"""
    ).snapshot("t1")

    private fun step(
        kind: String = "run_command",
        status: String = "pending",
        title: String = "Run tests",
        command: String? = "gradle test",
        diff: String? = null,
        diffTruncated: Boolean = false,
        risks: List<String> = emptyList()
    ) = DeskStep("s1", kind, status, title, command, diff, diffTruncated, risks, null, null)

    private val validDiff = "--- a/x.txt\n+++ b/x.txt\n@@ -1 +1 @@\n-a\n+b"

    @Test fun summaryReadsEveryField() {
        assertEquals(DeskSummary("t1", "Fix tests", "repo", "plan", "idle", 0), obj(summaryJson).summary())
    }

    @Test fun summaryRejectsUnknownModeStateAndStringNumbers() {
        assertThrows(IllegalArgumentException::class.java) {
            obj(summaryJson.replace("\"plan\"", "\"auto\"")).summary()
        }
        assertThrows(IllegalArgumentException::class.java) {
            obj(summaryJson.replace("\"idle\"", "\"sleeping\"")).summary()
        }
        assertThrows(IllegalArgumentException::class.java) {
            obj(summaryJson.replace("\"pending\":0", "\"pending\":\"0\"")).summary()
        }
        assertThrows(IllegalArgumentException::class.java) {
            obj(summaryJson.replace("\"pending\":0", "\"pending\":-1")).summary()
        }
    }

    @Test fun summaryRejectsUnsafeIdsAndClipsLongTitles() {
        assertThrows(IllegalArgumentException::class.java) {
            obj(summaryJson.replace("\"t1\"", "\"t 1\"")).summary()
        }
        val long = obj(summaryJson.replace("Fix tests", "x".repeat(700))).summary()
        assertEquals(500, long.title.length)
    }

    @Test fun foldersCleanLabelsAndRejectDuplicateIds() {
        val folders = Json.parseToJsonElement(
            """[{"id":"f1","name":"  Repo\u0007 "},{"id":"f2","name":""}]"""
        ).folders()
        assertEquals(listOf(DeskFolder("f1", "Repo"), DeskFolder("f2", "Pagoda Desktop")), folders)
        assertTrue(Json.parseToJsonElement("[]").folders().isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            Json.parseToJsonElement("""[{"id":"f1","name":"A"},{"id":"f1","name":"B"}]""").folders()
        }
    }

    @Test fun fleetRequiresAnExplicitBooleanGrantAndTheWholeUnchangedName() {
        fun row(name: String, flag: String = "true") = Json.parseToJsonElement(
            """[{"id":"f1","name":"$name","fleet":$flag}]"""
        ).folders().single()
        assertEquals(DeskFolder("f1", "A".repeat(80), true), row("A".repeat(80)))
        assertTrue(row("Notes 🌒").fleet)
        for (flag in listOf("false", "null", "1", "\"true\"", "{}", "[]")) {
            assertFalse(row("Notes", flag).fleet)
        }
        for (label in listOf(
            " Extra space", "Hidden\\u0007", "Hidden\\u202e", "A".repeat(81),
            "Line\\u2028break", "Tab\\tstop", "Hidden\\ud800", "[hidden]", "[pairing code]", "",
            "parent/child", "parent\\\\child", "folder:path", ".", ".."
        )) assertFalse(row(label).fleet)
    }

    @Test fun fleetRejectsAmbiguousLabelsIncludingAnotherProjectsCleanedDisplayName() {
        val roster = """[
            {"id":"f1","name":"Caf\u00e9","fleet":true},
            {"id":"f2","name":"CAFE\u0301","fleet":true},
            {"id":"f3","name":"Notes","fleet":true},
            {"id":"f4","name":"Notes\u0007"},
            {"id":"f5","name":"Reports","fleet":true}
        ]"""
        val info = obj("""{"protocol":1,"device":{"id":"dev"},"desk":{"name":"PC","version":"1"},
            "folders":$roster}""").info("dev")
        assertEquals(5, info.folders.size)
        assertEquals(listOf("f5"), info.folders.filter { it.fleet }.map { it.id })
    }

    @Test fun infoChecksProtocolAndDevice() {
        val json = """{"protocol":1,"device":{"id":"dev"},"desk":{"name":"Office PC","version":"1.2.3"},
            "folders":[{"id":"f1","name":"Repo"}]}"""
        assertEquals(
            DeskInfo("Office PC", "1.2.3", listOf(DeskFolder("f1", "Repo"))),
            obj(json).info("dev")
        )
        assertThrows(IllegalArgumentException::class.java) { obj(json).info("other") }
        assertThrows(IllegalArgumentException::class.java) {
            obj(json.replace("\"protocol\":1", "\"protocol\":2")).info("dev")
        }
    }

    @Test fun snapshotBuildsTaskAndAllowsActingOnAReadyPlan() {
        val task = baseTask()
        assertEquals(3L, task.seq)
        assertEquals(DeskSummary("t1", "Fix tests", "repo", "plan", "idle", 0), task.summary)
        assertEquals(listOf(DeskMessage("m1", "user", "hi", "done")), task.messages)
        assertTrue(task.steps.isEmpty())
        assertTrue(task.todos.isEmpty())
        assertTrue(task.planReady)
        assertTrue(task.canAct)
        assertEquals("", task.output)
        assertFalse(task.thinking)
        assertNull(task.error)
    }

    @Test fun snapshotRejectsAnotherTaskAndUnknownRoles() {
        val json = """{"seq":0,"task":{"id":"t1","title":"","folder":"repo","mode":"act","state":"idle","pending":0,
            "messages":[{"id":"m1","role":"system","text":"x","status":"done"}],"steps":[],"planReady":false}}"""
        assertThrows(IllegalArgumentException::class.java) { obj(json).snapshot("t1") }
        assertThrows(IllegalArgumentException::class.java) {
            obj(json.replace("\"system\"", "\"user\"")).snapshot("t2")
        }
    }

    @Test fun canActNeedsPlanModeAndNoPendingOrRunningSteps() {
        val summary = DeskSummary("t1", "T", "repo", "plan", "idle", 0)
        val ready = DeskTask(summary, 1, emptyList(), emptyList(), emptyList(), planReady = true)
        assertTrue(ready.canAct)
        assertFalse(ready.copy(planReady = false).canAct)
        assertFalse(ready.copy(summary = summary.copy(mode = "act")).canAct)
        assertFalse(ready.copy(summary = summary.copy(state = "working")).canAct)
        assertFalse(ready.copy(summary = summary.copy(pending = 1)).canAct)
        assertFalse(ready.copy(steps = listOf(step(status = "pending"))).canAct)
        assertFalse(ready.copy(steps = listOf(step(status = "running"))).canAct)
        assertTrue(ready.copy(steps = listOf(step(status = "done"))).canAct)
    }

    @Test fun thePlanRevisionFollowsTheReadyPlanOnly() {
        val snapshot = obj(
            """{"seq":3,"task":{"id":"t1","title":"Fix tests","folder":"repo","mode":"plan","state":"idle","pending":0,
                "messages":[],"steps":[],"planReady":true,"planRevision":"plan-1"}}"""
        ).snapshot("t1")
        assertEquals("plan-1", snapshot.planRevision)
        assertNull(baseTask().planRevision)

        val revised = snapshot.applyEvent(obj(
            """{"type":"event","seq":4,"event":"task","task":$summaryJson,"planReady":true,"planRevision":"plan-2"}"""
        ))!!
        assertEquals("plan-2", revised.planRevision)
        val waiting = revised.applyEvent(obj(
            """{"type":"event","seq":5,"event":"task","task":$summaryJson,"planReady":false,"planRevision":"plan-2"}"""
        ))!!
        assertNull(waiting.planRevision)
        val stepped = revised.applyEvent(obj(
            """{"type":"event","task":"t1","seq":5,"event":"step","step":{"id":"s1","kind":"command","status":"pending","title":"Run"}}"""
        ))!!
        assertNull(stepped.planRevision)
        assertThrows(IllegalArgumentException::class.java) {
            snapshot.applyEvent(obj(
                """{"type":"event","seq":4,"event":"task","task":$summaryJson,"planReady":true,"planRevision":"not valid!"}"""
            ))
        }
    }

    @Test fun staleOrForeignEventsLeaveTheTaskUnchanged() {
        val task = baseTask()
        assertSame(task, task.applyEvent(obj("""{"type":"event","task":"t1","seq":3,"event":"thinking"}""")))
        assertSame(task, task.applyEvent(obj("""{"type":"event","task":"t2","seq":4,"event":"thinking"}""")))
    }

    @Test fun aSequenceGapOrUnknownEventAsksForAFreshSnapshot() {
        val task = baseTask()
        assertNull(task.applyEvent(obj("""{"type":"event","task":"t1","seq":5,"event":"thinking"}""")))
        assertNull(task.applyEvent(obj("""{"type":"event","task":"t1","seq":4,"event":"mystery"}""")))
    }

    @Test fun nonEventEnvelopesAndZeroSequencesAreRejected() {
        val task = baseTask()
        assertThrows(IllegalArgumentException::class.java) {
            task.applyEvent(obj("""{"type":"reply","task":"t1","seq":4,"event":"thinking"}"""))
        }
        assertThrows(IllegalArgumentException::class.java) {
            task.applyEvent(obj("""{"type":"event","task":"t1","seq":0,"event":"thinking"}"""))
        }
    }

    @Test fun thinkingWorksInSpreadAndNestedForm() {
        val task = baseTask()
        val spread = task.applyEvent(obj("""{"type":"event","task":"t1","seq":4,"event":"thinking"}"""))!!
        assertTrue(spread.thinking)
        assertEquals(4L, spread.seq)
        val nested = task.applyEvent(obj("""{"type":"event","task":"t1","seq":4,"event":{"event":"thinking"}}"""))!!
        assertTrue(nested.thinking)
        assertEquals(4L, nested.seq)
    }

    @Test fun textDeltasStreamIntoOneAssistantMessageAndReplySetsStatus() {
        val first = baseTask().applyEvent(
            obj("""{"type":"event","task":"t1","seq":4,"event":"thinking"}""")
        )!!
        val second = first.applyEvent(
            obj("""{"type":"event","task":"t1","seq":5,"event":"text","message":"m2","delta":"Hel"}""")
        )!!
        assertFalse(second.thinking)
        assertEquals(DeskMessage("m2", "assistant", "Hel", "streaming"), second.messages.last())
        val third = second.applyEvent(
            obj("""{"type":"event","task":"t1","seq":6,"event":"text","message":"m2","delta":"lo"}""")
        )!!
        val done = third.applyEvent(
            obj("""{"type":"event","task":"t1","seq":7,"event":"reply","message":"m2","status":"done"}""")
        )!!
        assertEquals(
            listOf(DeskMessage("m1", "user", "hi", "done"), DeskMessage("m2", "assistant", "Hello", "done")),
            done.messages
        )
        assertEquals(7L, done.seq)
    }

    @Test fun textEventsCannotRewriteTheUsersMessage() {
        assertThrows(IllegalArgumentException::class.java) {
            baseTask().applyEvent(
                obj("""{"type":"event","task":"t1","seq":4,"event":"text","message":"m1","delta":"x"}""")
            )
        }
    }

    @Test fun outputAppendsAndErrorClearsThePlan() {
        val output = baseTask()
            .applyEvent(obj("""{"type":"event","task":"t1","seq":4,"event":"output","delta":"line 1\n"}"""))!!
            .applyEvent(obj("""{"type":"event","task":"t1","seq":5,"event":"output","delta":"line 2"}"""))!!
        assertEquals("line 1\nline 2", output.output)
        val failed = output.applyEvent(
            obj("""{"type":"event","task":"t1","seq":6,"event":"error","message":"Model unavailable"}""")
        )!!
        assertEquals("Model unavailable", failed.error)
        assertFalse(failed.planReady)
        assertFalse(failed.thinking)
        assertFalse(failed.canAct)
    }

    @Test fun taskEventReplacesSummaryTodosAndPlanFlag() {
        val updated = baseTask().applyEvent(obj(
            """{"type":"event","seq":4,"event":"task",
                "task":{"id":"t1","title":"Fix tests","folder":"repo","mode":"act","state":"working","pending":0},
                "todos":[{"text":"Run suite","state":"in_progress"}],"planReady":false}"""
        ))!!
        assertEquals("working", updated.summary.state)
        assertEquals("act", updated.summary.mode)
        assertEquals(listOf(DeskTodo("Run suite", "in_progress")), updated.todos)
        assertFalse(updated.planReady)
        assertEquals(4L, updated.seq)
    }

    @Test fun stepEventsInsertThenReplaceByIdAndClearThePlan() {
        val pending = baseTask().applyEvent(obj(
            """{"type":"event","task":"t1","seq":4,"event":"step",
                "step":{"id":"s1","kind":"run_command","status":"pending","title":"Run tests","command":"gradle test"}}"""
        ))!!
        assertFalse(pending.planReady)
        assertEquals(1, pending.steps.size)
        val step = pending.steps.single()
        assertEquals("gradle test", step.command)
        assertNull(step.diff)
        assertFalse(step.diffTruncated)
        assertTrue(step.risks.isEmpty())
        assertNull(step.exitCode)
        assertTrue(step.pending)
        assertTrue(step.reviewable)

        val finished = pending.applyEvent(obj(
            """{"type":"event","task":"t1","seq":5,"event":"step",
                "step":{"id":"s1","kind":"run_command","status":"done","title":"Run tests","command":"gradle test",
                "output":"ok","exitCode":2}}"""
        ))!!
        assertEquals(1, finished.steps.size)
        assertEquals("done", finished.steps.single().status)
        assertEquals("ok", finished.steps.single().output)
        assertEquals(2L, finished.steps.single().exitCode)
        assertFalse(finished.steps.single().reviewable)
    }

    @Test fun oversizedStepFieldsAreClippedAndMarkedTruncated() {
        val task = baseTask().applyEvent(obj(
            """{"type":"event","task":"t1","seq":4,"event":"step",
                "step":{"id":"s1","kind":"run_command","status":"pending","title":"${"t".repeat(16_001)}",
                "command":"ls"}}"""
        ))!!
        val step = task.steps.single()
        assertEquals(16_000, step.title.length)
        assertTrue(step.diffTruncated)
        assertFalse(step.reviewable)
    }

    @Test fun runCommandIsReviewableOnlyWithAPlainCommand() {
        assertTrue(step().reviewable)
        assertTrue(step(command = "echo a\r\necho b").reviewable)
        assertTrue(step(risks = listOf("network")).reviewable)
        assertFalse(step(command = null).reviewable)
        assertFalse(step(command = " ").reviewable)
        assertFalse(step(command = "x".repeat(16_001)).reviewable)
        assertFalse(step(diff = validDiff).reviewable)
        assertFalse(step(status = "done").reviewable)
        assertFalse(step(diffTruncated = true).reviewable)
        assertFalse(step(risks = listOf(" ")).reviewable)
    }

    @Test fun hiddenControlsAndRedactionMarkersBlockReview() {
        assertFalse(step(command = "ls\u001b[2J").reviewable)
        assertFalse(step(command = "echo a\rb").reviewable)
        assertFalse(step(command = "rm ‮fdp.exe").reviewable)
        assertFalse(step(title = "Send [hidden]").reviewable)
        assertFalse(step(risks = listOf("[pairing code]")).reviewable)
    }

    @Test fun fileStepsNeedAUnifiedDiffAndNoCommand() {
        assertTrue(step(kind = "write_file", command = null, diff = validDiff).reviewable)
        assertTrue(step(kind = "edit_file", command = null, diff = validDiff).reviewable)
        assertFalse(step(kind = "edit_file", command = "x", diff = validDiff).reviewable)
        assertFalse(step(kind = "edit_file", command = null, diff = "--- a/x\n+++ b/x\n-a\n+b").reviewable)
        assertFalse(step(kind = "edit_file", command = null, diff = null).reviewable)
        assertFalse(step(kind = "delete_file", command = null, diff = validDiff).reviewable)
    }
}
