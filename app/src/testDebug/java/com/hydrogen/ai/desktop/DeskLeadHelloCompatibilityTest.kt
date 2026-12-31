package com.hydrogen.ai.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class DeskLeadHelloCompatibilityTest {
    private class Done : Exception()

    @Test fun newPhoneOffersOnlyPlanApprovalForASeparatelyBilledProgram() = runBlocking {
        withTimeout(12_000) {
            DeskTestPeer().use { peer ->
                val host = async(Dispatchers.IO) {
                    peer.accept(fleetLead = true, leadPicks = true, programReview = true) {
                        val get = read("fleet.lead.get")
                        assertEquals(setOf("id", "type", "picks", "programReview"), get.keys)
                        assertEquals(JsonPrimitive(true), get["programReview"])
                        reply(PROGRAM_PLAN_REPLY)
                        val approve = read("fleet.lead.act")
                        assertEquals(setOf("id", "type", "run", "action", "revision", "picks", "programReview"), approve.keys)
                        assertEquals("approve", approve.string("action"))
                        assertEquals("plan-1", approve.string("revision"))
                        assertEquals(JsonPrimitive(true), approve["programReview"])
                        reply()
                        expectClose()
                    }
                }
                DeskIdentity.create().use { identity ->
                    val client = DeskClient()
                    try {
                        client.run(peer.target, identity, peer.offer, { error("Unexpected event") }) { info ->
                            val run = checkNotNull(client.leadRun(info.fleetLeadPicks, info.fleetLeadProgramReview))
                            assertEquals("Local tool", run.tasks.first().program)
                            client.actOnLead(run, DeskLeadAction.Approve)
                            throw Done()
                        }
                    } catch (_: Done) { }
                }
                host.await()
            }
        }
    }

    @Test fun ignoresUnknownLeadAvailabilityInTheAuthenticatedHello() = runBlocking {
        val variants = listOf(null, JsonNull, JsonPrimitive(true), buildJsonObject { put("version", 2) })
        for (availability in variants) withTimeout(12_000) {
            DeskTestPeer().use { peer ->
                val host = async(Dispatchers.IO) {
                    peer.accept(fixtureLeadTimelineAvailability = availability) {
                        assertEquals(setOf("id", "type"), read("fleet.list").keys)
                        reply("[]")
                        assertEquals(setOf("id", "type"), read("folders.list").keys)
                        reply(TEST_FOLDERS)
                        expectClose()
                    }
                }
                DeskIdentity.create().use { identity ->
                    val client = DeskClient()
                    try {
                        client.run(peer.target, identity, peer.offer, { error("Unexpected event") }) { info ->
                            assertEquals("Studio PC", info.name)
                            assertFalse(info.fleetReadPage)
                            assertFalse(info.fileReview)
                            assertNull(client.fileReads)
                            assertEquals(emptyList<FleetItem>(), client.fleet())
                            assertEquals(info.folders, client.folders())
                            throw Done()
                        }
                    } catch (_: Done) { }
                }
                host.await()
            }
        }
    }
}
