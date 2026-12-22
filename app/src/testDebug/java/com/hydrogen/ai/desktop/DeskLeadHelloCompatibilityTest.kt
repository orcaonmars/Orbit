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
