package com.hydrogen.ai.desktop

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class DeskProgramPlanTest {
    private fun read(text: String = PROGRAM_PLAN_REPLY, negotiated: Boolean = true) =
        checkNotNull(Json.parseToJsonElement(text).leadRun(negotiated))

    @Test fun showsTheAssignmentAndCompletionPointsWithoutGuessingAWorkerModel() {
        val run = read()
        assertEquals("Local tool", run.tasks.first().program)
        assertNull(run.tasks.first().model)
        assertFalse(run.canAssign(run.tasks.first()))
        assertEquals(listOf("Column exists"), run.tasks.first().done)
        assertEquals("plan-1", run.revision)
        assertNotEquals(run.plan, read(PROGRAM_PLAN_REPLY.replace("Local tool","Other tool")).plan)
        assertNotEquals(run.plan, read(PROGRAM_PLAN_REPLY.replace("Column exists","Column saved")).plan)
    }

    @Test fun requiresNegotiatedChargesAndTheEntireUnmodifiedPlan() {
        assertTrue(read(negotiated = false).reviewOnPc)
        for (text in listOf(PROGRAM_PLAN_REPLY.replace("outside-cap","other"), PROGRAM_PLAN_REPLY.replace("Local tool","[hidden]"),
            PROGRAM_PLAN_REPLY.replace("Column exists","Column\\u2028exists"), PROGRAM_PLAN_REPLY.replace("\"agent\":","\"model\":1,\"agent\":"),
            PROGRAM_PLAN_REPLY.replace("\"revision\":","\"reviewOnPc\":true,\"revision\":"))) {
            assertTrue(text, read(text).reviewOnPc)
        }
    }
}
