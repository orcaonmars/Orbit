package com.hydrogen.ai.desktop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Views and events from PROTOCOL.md: optional fields may be missing, unknown fields are ignored. */
class DeskViewFieldsTest {
    private fun String.obj(): JsonObject = Json.parseToJsonElement(this).jsonObject
    private val base get() = TEST_TASK.obj().snapshot("t1")
    private fun event(seq: Long, body: String) = """{"type":"event","task":"t1","seq":$seq,"event":{$body}}""".obj()
    private fun throws(block: () -> Unit) = assertTrue(runCatching(block).exceptionOrNull() is Exception)

    @Test fun stepWithOnlyRequiredFieldsUsesSafeDefaults() {
        val step = base.applyEvent(event(6, """"event":"step","step":{"id":"s2","kind":"read_file","status":"done","title":"notes.md"}"""))!!
            .steps.single()
        assertNull(step.command)
        assertNull(step.diff)
        assertNull(step.output)
        assertNull(step.exitCode)
        assertFalse(step.diffTruncated)
        assertTrue(step.risks.isEmpty())
        assertFalse(step.reviewable)
    }

    @Test fun optionalFieldsSentAsNullMeanAbsent() {
        val nulls = """{"id":"s2","kind":"run_command","status":"pending","title":"List files","command":"ls",""" +
            """"diff":null,"risks":null,"diffTruncated":null,"output":null,"exitCode":null}"""
        val step = base.applyEvent(event(6, """"event":"step","step":$nulls"""))!!.steps.single()
        assertEquals("ls", step.command)
        assertNull(step.diff)
        assertNull(step.exitCode)
        assertFalse(step.diffTruncated)
        assertTrue(step.reviewable)
        val updated = base.applyEvent(event(6, """"event":"task","task":{$TEST_SUMMARY},"planReady":true,"todos":null"""))!!
        assertTrue(updated.todos.isEmpty())
        val snapshot = """{"task":{$TEST_SUMMARY,"planReady":false,"messages":[],"steps":[$nulls],"todos":null},"seq":3}"""
            .obj().snapshot("t1")
        assertEquals("ls", snapshot.steps.single().command)
    }

    @Test fun unknownFieldsAreIgnoredEverywhere() {
        val extra = """"future":{"nested":[1,2,3]},"flags":null"""
        val task = """{"task":{$TEST_SUMMARY,$extra,"planReady":true,"messages":[{"id":"m1","role":"user","text":"Hi","status":"done",$extra}],""" +
            """"steps":[{"id":"s1","kind":"write_file","status":"done","title":"a.md",$extra}]},"seq":2,$extra}"""
        val snapshot = task.obj().snapshot("t1")
        assertEquals(2, snapshot.seq)
        assertEquals("Hi", snapshot.messages.single().text)
        val next = snapshot.applyEvent(event(3, """"event":"text","message":"m2","delta":"Hello",$extra"""))!!
        assertEquals("Hello", next.messages.last().text)
        val info = """{"protocol":1,"desk":{"name":"PC","version":"0.9.0",$extra},"device":{"id":"phone-1","name":"Pixel"},""" +
            """"folders":[{"id":"f1","name":"Site",$extra}],$extra}"""
        assertEquals("Site", info.obj().info("phone-1").folders.single().name)
    }

    @Test fun unknownEventTypesRequestAFreshSnapshotInsteadOfFailing() {
        // A newer desktop may add events. The phone cannot apply them, so it reports a gap and reloads.
        assertNull(base.applyEvent(event(6, """"event":"attachment","name":"report.pdf"""")))
        // Replays and events for other tasks stay ignored whatever their type.
        val task = base
        assertSame(task, task.applyEvent(event(5, """"event":"attachment"""")))
        val other = """{"type":"event","task":"t9","seq":6,"event":{"event":"attachment"}}""".obj()
        assertSame(task, task.applyEvent(other))
    }

    @Test fun streamedEventsWithoutOptionalTodosOrNestedLayout() {
        val thinking = base.applyEvent(event(6, """"event":"thinking","message":"m2","delta":"…""""))!!
        assertTrue(thinking.thinking)
        val text = thinking.applyEvent("""{"type":"event","task":"t1","seq":7,"event":"text","message":"m2","delta":"Done"}""".obj())!!
        assertFalse(text.thinking)
        val reply = text.applyEvent(event(8, """"event":"reply","message":"m2","status":"done""""))!!
        assertEquals("done", reply.messages.last().status)
        val summary = reply.applyEvent(event(9, """"event":"task","task":{$TEST_SUMMARY},"planReady":true"""))!!
        assertTrue(summary.todos.isEmpty())
        assertTrue(summary.planReady)
        val error = summary.applyEvent(event(10, """"event":"error","message":"${"x".repeat(900)}""""))!!
        assertEquals(500, error.error!!.length)
        assertFalse(error.planReady)
    }

    @Test fun malformedEventsAndViewsAreRejectedNotGuessed() {
        // Missing or invalid sequence and ids.
        throws { base.applyEvent("""{"type":"event","task":"t1","event":{"event":"thinking"}}""".obj()) }
        throws { base.applyEvent("""{"type":"event","task":"t1","seq":0,"event":{"event":"thinking"}}""".obj()) }
        throws { base.applyEvent("""{"type":"event","task":"t1","seq":"6","event":{"event":"thinking"}}""".obj()) }
        throws { base.applyEvent("""{"type":"event","task":"../t1","seq":6,"event":{"event":"thinking"}}""".obj()) }
        throws { base.applyEvent("""{"type":"reply","task":"t1","seq":6}""".obj()) }
        // Missing required fields inside a known event.
        throws { base.applyEvent(event(6, """"event":"text","message":"m2"""")) }
        throws { base.applyEvent(event(6, """"event":"step","step":{"id":"s1","kind":"run_command","status":"pending"}""")) }
        throws { base.applyEvent(event(6, """"event":"task","task":{$TEST_SUMMARY}""")) }
        // Wrong types for optional fields that are present.
        throws { base.applyEvent(event(6, """"event":"step","step":{"id":"s1","kind":"run_command","status":"pending","title":"x","command":7}""")) }
        throws { base.applyEvent(event(6, """"event":"step","step":{"id":"s1","kind":"run_command","status":"pending","title":"x","exitCode":"1"}""")) }
        throws { base.applyEvent(event(6, """"event":"step","step":{"id":"s1","kind":"run_command","status":"pending","title":"x","risks":"rm"}""")) }
        // A streamed reply cannot rewrite the phone user's own message.
        val withUser = """{"task":{$TEST_SUMMARY,"planReady":false,"messages":[{"id":"m1","role":"user","text":"Hi","status":"done"}],"steps":[]},"seq":5}"""
            .obj().snapshot("t1")
        throws { withUser.applyEvent(event(6, """"event":"text","message":"m1","delta":" more"""")) }
        // Enum-like summary fields stay strict.
        throws { """{"task":{${TEST_SUMMARY.replace("\"plan\"", "\"auto\"")},"planReady":false,"messages":[],"steps":[]},"seq":1}""".obj().snapshot("t1") }
        throws { """{"task":{$TEST_SUMMARY,"planReady":false,"messages":[]},"seq":1}""".obj().snapshot("t1") }
        throws { """{"task":{$TEST_SUMMARY,"planReady":false,"messages":[],"steps":[]},"seq":-1}""".obj().snapshot("t1") }
    }

    @Test fun helloResultIsCheckedAndLabelsAreCleaned() {
        fun info(protocol: Int = 1, device: String = "phone-1", folders: String = """[{"id":"f1","name":"‮Site\u0007"}]""") =
            """{"protocol":$protocol,"desk":{"name":"  ","version":"${"9".repeat(60)}"},"device":{"id":"$device"},"folders":$folders}""".obj()
        val ok = info().info("phone-1")
        assertEquals("Pagoda Desktop", ok.name)
        assertEquals(40, ok.version.length)
        assertEquals("Site", ok.folders.single().name)
        throws { info(protocol = 2).info("phone-1") }
        throws { info(device = "phone-2").info("phone-1") }
        throws { info(folders = """[{"id":"f1","name":"A"},{"id":"f1","name":"B"}]""").info("phone-1") }
        throws { info(folders = """[{"id":"f 1","name":"A"}]""").info("phone-1") }
        throws { """{"protocol":1,"desk":{"name":"PC","version":"1"},"device":{"id":"phone-1"}}""".obj().info("phone-1") }
        assertNotNull(info(folders = "[]").info("phone-1"))
    }
}
