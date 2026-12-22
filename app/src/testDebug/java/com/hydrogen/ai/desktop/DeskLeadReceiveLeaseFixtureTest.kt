package com.hydrogen.ai.desktop

import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Test

class DeskLeadReceiveLeaseFixtureTest {
    private class Done : Exception()

    // The binding and generation come from the fixture's locally selected connection, never the payload.
    private data class Lease(val pairing: Any, val generation: Int, val revision: String)
    private data class Buffered(val lease: Lease, val pairing: Any, val revision: String, val snapshot: JsonElement)

    private class DisplayFixture {
        private var active: Lease? = null
        var phase: DeskLeadTimeline.Phase? = null
            private set

        fun select(lease: Lease) {
            active = lease
            phase = null
        }

        fun close(lease: Lease) {
            if (active === lease) {
                active = null
                phase = null
            }
        }

        fun deliver(buffered: Buffered) {
            val selected = active ?: return
            if (selected !== buffered.lease || selected.pairing !== buffered.pairing ||
                selected.revision != buffered.revision
            ) return
            phase = (buffered.snapshot.deskLeadTimeline() as? DeskLeadTimeline.Ready)?.phase
        }
    }

    private class View(
        private val fixture: DisplayFixture,
        private val client: DeskClient,
        private val pairing: Any,
        private val lease: AtomicReference<Lease?>,
        private val inbox: Channel<Buffered>
    ) {
        fun select(revision: String): Lease = Lease(pairing, generation = 7, revision = revision).also {
            lease.set(it)
            fixture.select(it)
        }

        // An ordinary read gives the peer a deterministic barrier; this is not a timeline pull verb.
        suspend fun read() = client.folders()
        suspend fun receive(): Buffered = inbox.receive()
    }

    private suspend fun evaluate(
        peer: DeskTestPeer,
        identity: DeskIdentity,
        pairing: Any,
        fixture: DisplayFixture,
        batches: List<List<JsonObject>>,
        initialPair: Boolean = true,
        scenario: suspend View.() -> Unit
    ) = coroutineScope {
        val lease = AtomicReference<Lease?>(null)
        val inbox = Channel<Buffered>(4)
        val host = async(Dispatchers.IO) {
            peer.accept(pairing = initialPair) {
                for (batch in batches) {
                    assertEquals(setOf("id", "type"), read("folders.list").keys)
                    reply(TEST_FOLDERS)
                    batch.forEach { send(it.toString()) }
                }
                expectClose()
            }
        }
        val client = DeskClient()
        try {
            client.run(peer.target, identity, peer.offer.takeIf { initialPair }, { envelope ->
                check(envelope.keys == setOf("type", "event", "revision", "snapshot"))
                check(envelope.string("event") == "fixture-lead-display")
                val captured = Buffered(checkNotNull(lease.get()), pairing, envelope.string("revision"),
                    envelope.getValue("snapshot"))
                check(inbox.trySend(captured).isSuccess)
            }) { info ->
                assertEquals("Studio PC", info.name)
                scenario(View(fixture, client, pairing, lease, inbox))
                throw Done()
            }
        } catch (_: Done) { }
        finally {
            lease.get()?.let(fixture::close)
            inbox.close()
        }
        host.await()
    }

    private val workers = """[{"number":1,"state":"waiting","attempt":0},{"number":2,"state":"waiting","attempt":0}]"""
    private val draft = """{"state":"ready","phase":"draft","decisions":[],"workers":$workers}"""
    private val approved = """{"state":"ready","phase":"approved","decisions":[{"seq":1,"at":1,"decision":"plan-approved"}],"workers":$workers}"""
    private val malformed = approved.dropLast(1) + """, "permit":"not-a-real-permit"}"""

    // A sealed, synthetic event is just a delivery carrier for this test's callback.
    private fun event(revision: String, snapshot: String) = buildJsonObject {
        put("type", "event")
        put("event", "fixture-lead-display")
        put("revision", revision)
        put("snapshot", Json.parseToJsonElement(snapshot))
    }

    @Test fun newAuthenticatedAttemptRejectsDelayedCallbackWithSamePairingGenerationAndRevision() = runBlocking {
        withTimeout(15_000) {
            val fixture = DisplayFixture()
            val pairing = Any()
            lateinit var old: Buffered
            lateinit var oldMalformed: Buffered
            DeskTestPeer().use { peer ->
                DeskIdentity.create().use { identity ->
                    evaluate(peer, identity, pairing, fixture,
                        listOf(listOf(event("r1", approved), event("r1", approved), event("r1", malformed)))) {
                        select("r1")
                        read()
                        fixture.deliver(receive())
                        assertEquals(DeskLeadTimeline.Phase.Approved, fixture.phase)
                        old = receive()
                        oldMalformed = receive()
                    }
                    assertNull(fixture.phase)
                    evaluate(peer, identity, pairing, fixture, listOf(listOf(event("r1", draft))), initialPair = false) {
                        val second = select("r1")
                        assertEquals(old.lease, second)
                        assertNotSame(old.lease, second)
                        read()
                        fixture.deliver(receive())
                        assertEquals(DeskLeadTimeline.Phase.Draft, fixture.phase)
                        fixture.deliver(old)
                        fixture.deliver(oldMalformed)
                        assertEquals(DeskLeadTimeline.Phase.Draft, fixture.phase)
                    }
                }
            }
            assertNull(fixture.phase)
        }
    }

    @Test fun changedRevisionAndSameLabelDifferentPairCannotReplaceTheCurrentDisplay() = runBlocking {
        withTimeout(15_000) {
            val fixture = DisplayFixture()
            lateinit var fromA: Buffered
            DeskTestPeer().use { peer ->
                DeskIdentity.create().use { identity ->
                    evaluate(peer, identity, Any(), fixture, listOf(listOf(event("r1", draft)),
                        listOf(event("r2", approved), event("r1", draft)))) {
                        select("r1")
                        read()
                        val old = receive()
                        select("r2")
                        read()
                        fromA = receive()
                        fixture.deliver(fromA)
                        fixture.deliver(old)
                        fixture.deliver(receive())
                        assertEquals(DeskLeadTimeline.Phase.Approved, fixture.phase)
                    }
                }
            }
            DeskTestPeer().use { peer ->
                DeskIdentity.create().use { identity ->
                    evaluate(peer, identity, Any(), fixture,
                        listOf(listOf(event("r2", draft), event("r2", malformed)))) {
                        select("r2")
                        read()
                        fixture.deliver(receive())
                        fixture.deliver(fromA)
                        assertEquals(DeskLeadTimeline.Phase.Draft, fixture.phase)
                        fixture.deliver(receive())
                        assertNull(fixture.phase)
                    }
                }
            }
        }
    }
}
