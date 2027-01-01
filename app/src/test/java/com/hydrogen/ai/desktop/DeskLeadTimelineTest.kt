package com.hydrogen.ai.desktop

import com.hydrogen.ai.desktop.DeskLeadTimeline.Decision
import com.hydrogen.ai.desktop.DeskLeadTimeline.Event
import com.hydrogen.ai.desktop.DeskLeadTimeline.Phase
import com.hydrogen.ai.desktop.DeskLeadTimeline.Ready
import com.hydrogen.ai.desktop.DeskLeadTimeline.Worker
import com.hydrogen.ai.desktop.DeskLeadTimeline.WorkerState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.security.MessageDigest

class DeskLeadTimelineTest {
    private val fixturePath = "/desktop/fleet-lead-phone-timeline-v1.json"
    private val fixtureText = requireNotNull(javaClass.getResourceAsStream(fixturePath))
        .bufferedReader(Charsets.UTF_8).use { it.readText().replace("\r\n", "\n") }
    private val vectors = Json.parseToJsonElement(fixtureText).jsonObject.getValue("vectors").jsonObject

    private fun vector(name: String) = vectors.getValue(name).jsonObject

    @Test
    fun readsCanonicalDesktopVectors() {
        // orbit-desktop 21225fb3 projector; same reviewed bytes as test/fixtures/fleet-lead-phone-timeline-v1.json.
        val hash = MessageDigest.getInstance("SHA-256").digest(fixtureText.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        assertEquals("b6cd5ced00761a4ef53b8768d01745debc9068a03a7fbf61276cd84bc7e775f6", hash)
        val pending = listOf(Worker(1, WorkerState.Waiting, 0), Worker(2, WorkerState.Waiting, 0))
        val approved = Decision(1, 1001, Event.PlanApproved, null)
        val first = Decision(2, 1002, Event.AttemptReserved, 1)

        assertEquals(DeskLeadTimeline.Unavailable, vector("unavailable").deskLeadTimeline())
        assertEquals(Ready(Phase.Approved, listOf(approved), pending), vector("approved").deskLeadTimeline())
        assertEquals(
            Ready(Phase.Approved, listOf(approved, first, Decision(5, 1006, Event.RetryReserved, 1)),
                listOf(Worker(1, WorkerState.Unconfirmed, 2), pending[1])),
            vector("retry").deskLeadTimeline()
        )
        assertEquals(
            Ready(Phase.PcReview, listOf(approved, first, Decision(3, 1003, Event.AttemptReserved, 2),
                Decision(4, 1010, Event.WorkerFinished, 1), Decision(6, 1012, Event.WorkerFinished, 2)),
                listOf(Worker(1, WorkerState.Reviewed, 1), Worker(2, WorkerState.Reviewed, 1))),
            vector("final-review").deskLeadTimeline()
        )
        assertEquals(
            Ready(Phase.Stopped, listOf(approved, first, Decision(3, 1006, Event.Stopped, null)), listOf(pending[1])),
            vector("stopped").deskLeadTimeline()
        )
    }

    @Test
    fun readsOnlyTheVersionedReadyAndUnavailableEnvelopeShapes() {
        val revision = "0123456789abcdef0123456789abcdef"
        val approved = vector("approved")
        val ready = JsonObject(mapOf(
            "version" to JsonPrimitive(1),
            "revision" to JsonPrimitive(revision),
            "timeline" to approved
        ))
        val unavailable = JsonObject(mapOf("version" to JsonPrimitive(1), "timeline" to vector("unavailable")))

        assertEquals(
            DeskLeadTimelineEnvelope.Ready(revision, approved.deskLeadTimeline() as Ready),
            ready.deskLeadTimelineEnvelope()
        )
        assertEquals(DeskLeadTimelineEnvelope.Unavailable, unavailable.deskLeadTimelineEnvelope())

        listOf(
            JsonObject(ready - "revision"),
            JsonObject(ready - "timeline"),
            JsonObject(ready - "version"),
            unavailable.withField("revision", JsonPrimitive(revision)),
            ready.withField("timeline", vector("unavailable")),
            ready.withField("timeline", approved.withField("approval", JsonPrimitive("test-only"))),
            unavailable.withField("timeline", approved),
            unavailable.withField("timeline", JsonPrimitive("unavailable")),
            ready.withField("scope", JsonPrimitive("test-only")),
            ready.withField("approval", JsonPrimitive("test-only")),
            unavailable.withField("reason", JsonPrimitive("test-only")),
            approved,
            JsonArray(emptyList())
        ).forEach { assertNull(it.deskLeadTimelineEnvelope()) }
    }

    @Test
    fun acceptsOnlyLiteralVersionOneAndCanonicalDisplayRevisions() {
        val revision = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val ready = JsonObject(mapOf(
            "version" to JsonPrimitive(1),
            "revision" to JsonPrimitive(revision),
            "timeline" to vector("approved")
        ))

        listOf(
            JsonPrimitive("1"), Json.parseToJsonElement("1.0"), Json.parseToJsonElement("1e0"),
            JsonPrimitive(true), JsonPrimitive(0), JsonPrimitive(2), JsonNull
        ).forEach { assertNull("version $it", ready.withField("version", it).deskLeadTimelineEnvelope()) }
        listOf(
            JsonPrimitive(""), JsonPrimitive(revision.dropLast(1)), JsonPrimitive(revision + "a"),
            JsonPrimitive("A" + revision.drop(1)), JsonPrimitive("g" + revision.drop(1)),
            JsonPrimitive(" " + revision), JsonPrimitive(revision + "\n"),
            JsonPrimitive(1), JsonNull
        ).forEach { assertNull("revision $it", ready.withField("revision", it).deskLeadTimelineEnvelope()) }
    }

    @Test
    fun stoppedRowsMayAllBeHiddenButRendererOnlyStatesStayOffTheWire() {
        val stopped = vector("stopped")
        val events = stopped.getValue("decisions").jsonArray
        val secondReservation = events[1].jsonObject.withField("seq", JsonPrimitive(3))
            .withField("worker", JsonPrimitive(2))
        val stop = events[2].jsonObject.withField("seq", JsonPrimitive(4))
        val allHidden = stopped.withField("decisions", JsonArray(listOf(events[0], events[1], secondReservation, stop)))
            .withField("workers", JsonArray(emptyList()))
        assertEquals(emptyList<Worker>(), (allHidden.deskLeadTimeline() as Ready).workers)
        assertNull(stopped.withField("workers", JsonArray(emptyList())).deskLeadTimeline())
        val stopBeforeApproval = stopped.withField("decisions", JsonArray(listOf(stop)))
            .withField("workers", vector("approved").getValue("workers"))
        assertEquals(Phase.Stopped, (stopBeforeApproval.deskLeadTimeline() as Ready).phase)
        assertNull(allHidden.withField("decisions", JsonArray(listOf(events[1], secondReservation, stop))).deskLeadTimeline())
        assertNull(stopped.withField("state", JsonPrimitive("stale")).deskLeadTimeline())
        assertNull(stopped.withField("phase", JsonPrimitive("budget-paused")).deskLeadTimeline())
    }

    @Test
    fun rejectsLifecycleContradictionsWithoutRejectingEqualTimesOrSequenceGaps() {
        val approved = vector("approved")
        val retry = vector("retry")
        val final = vector("final-review")
        val finalEvents = final.getValue("decisions").jsonArray
        val stoppedEvents = vector("stopped").getValue("decisions").jsonArray
        val noEvents = JsonArray(emptyList())
        val draft = approved.withField("phase", JsonPrimitive("draft"))

        assertEquals(Phase.Draft, (draft.withField("decisions", noEvents).deskLeadTimeline() as Ready).phase)
        assertNull(draft.deskLeadTimeline())
        assertNull(draft.withField("decisions", noEvents)
            .withField("workers", final.getValue("workers")).deskLeadTimeline())
        assertNull(approved.withField("decisions", noEvents).deskLeadTimeline())
        assertNull(approved.withField("decisions", stoppedEvents).deskLeadTimeline())
        assertNull(final.withField("decisions", noEvents).deskLeadTimeline())
        assertNull(final.withField("decisions", JsonArray(finalEvents.drop(1))).deskLeadTimeline())
        assertNull(final.withField("decisions", JsonArray(finalEvents.dropLast(1))).deskLeadTimeline())
        assertNull(final.withField("phase", JsonPrimitive("approved")).deskLeadTimeline())

        val recent = retry.getValue("decisions").jsonArray
        fun at(time: Int) = JsonArray(listOf(recent[0], recent[1].jsonObject.withField("at", JsonPrimitive(time)), recent[2]))
        assertNull(retry.withField("decisions", at(1000)).deskLeadTimeline())
        assertEquals(listOf(1L, 2L, 5L), (retry.withField("decisions", at(1001)).deskLeadTimeline() as Ready)
            .decisions.map { it.seq })
    }

    @Test
    fun rejectsFieldsThatAreNotPartOfTheDisplayContract() {
        val retry = vector("retry")
        val first = retry.getValue("decisions").jsonArray.first().jsonObject
        val worker = retry.getValue("workers").jsonArray.first().jsonObject
        val invalid = listOf(
            retry.withField("approval", JsonPrimitive("test-only")),
            retry.withField("reviewedBase", JsonPrimitive("test-only")),
            retry.withField("planRevision", JsonPrimitive(1)),
            retry.withField("decisions", JsonArray(listOf(first.withField("worker", JsonPrimitive(1))))),
            retry.withField("workers", JsonArray(listOf(worker.withField("workspace", JsonPrimitive("test-only")), worker))),
            vector("unavailable").withField("decisions", JsonArray(emptyList())),
            JsonObject(retry - "workers"),
            JsonArray(emptyList())
        )
        invalid.forEach { assertNull(it.deskLeadTimeline()) }
    }

    @Test
    fun rejectsWrongTypesBoundsOrderAndIncompleteDecisionRows() {
        val retry = vector("retry")
        val decisions = retry.getValue("decisions").jsonArray
        val first = decisions[0].jsonObject
        val second = decisions[1].jsonObject
        val workers = retry.getValue("workers").jsonArray
        val worker = workers[0].jsonObject
        val wrongDecisions = listOf(
            JsonArray(listOf(second, first)),
            JsonArray(listOf(first, first)),
            JsonArray(List(65) { first }),
            JsonArray(listOf(first.withField("seq", JsonPrimitive("1")))),
            JsonArray(listOf(first.withField("seq", JsonPrimitive(9_007_199_254_740_992L)))),
            JsonArray(listOf(first.withField("at", JsonPrimitive(0.5)))),
            JsonArray(listOf(first.withField("at", JsonPrimitive(8_640_000_000_000_001L)))),
            JsonArray(listOf(first.withField("decision", JsonPrimitive("putative-event")))),
            JsonArray(listOf(JsonObject(second - "worker"))),
            JsonArray(listOf(second.withField("worker", JsonPrimitive(3))))
        )
        wrongDecisions.forEach { assertNull(retry.withField("decisions", it).deskLeadTimeline()) }

        val wrongWorkers = listOf(
            JsonArray(workers.reversed()),
            JsonArray(listOf(worker, worker)),
            JsonArray(List(7) { worker }),
            JsonArray(listOf(worker.withField("attempt", JsonPrimitive(3)), workers[1])),
            JsonArray(listOf(worker.withField("attempt", JsonPrimitive(0)), workers[1])),
            JsonArray(listOf(worker.withField("state", JsonPrimitive("working")), workers[1]))
        )
        wrongWorkers.forEach { assertNull(retry.withField("workers", it).deskLeadTimeline()) }
        assertNull(vector("final-review").withField("workers", workers).deskLeadTimeline())
    }
}

private fun JsonObject.withField(key: String, value: JsonElement) = JsonObject(this + (key to value))
