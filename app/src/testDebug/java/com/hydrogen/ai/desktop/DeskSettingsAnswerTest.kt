package com.hydrogen.ai.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class DeskSettingsAnswerTest {
    private class Memory : DeskStorage {
        private var binding: DeskPair? = null
        override var generation = 0L
        private fun DeskPair.copyPair() = DeskPair(target, DeskIdentity(identity.privateKey.copyOf()))
        override fun save(pair: DeskPair, expectedGeneration: Long) {
            check(generation++ == expectedGeneration)
            binding = pair.copyPair()
        }
        override fun load() = binding?.copyPair()
        override fun forget() {
            binding?.close()
            binding = null
            generation++
        }
    }

    private suspend fun until(condition: () -> Boolean) = withTimeout(30_000) { while (!condition()) delay(10) }
    private fun DeskEndpoint.lists(settings: String?) {
        read("tasks.list"); reply("[]")
        if (settings != null) { assertEquals(setOf("type", "id"), read("settings.proposal.get").keys); reply(settings) }
    }

    private fun scenario(vararg hosts: DeskTestPeer.() -> Unit, phone: suspend CoroutineScope.(DeskController) -> Unit) = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, Memory(), fleetRefreshMs = 60_000L)
                val host = async(Dispatchers.IO) { hosts.forEach { peer.it() } }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                until { !controller.busy && controller.info != null }
                phone(controller)
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun aPcWithoutTheFlagIsNeverAsked() = scenario({
        accept { lists(null); expectClose() }
    }) { phone -> assertNull(phone.settingsProposal) }

    @Test fun approvesExactlyTheChangeOnScreenOnceAndOnlyWithTheSecondYes() = scenario({
        accept(settingsApprovals = true) {
            lists(SETTINGS_REPLY)
            val answer = read("settings.proposal.decide")
            assertEquals(setOf("type", "id", "proposal", "approve", "confirmRisk"), answer.keys)
            assertEquals("change-1", answer.string("proposal"))
            assertEquals(JsonPrimitive(true), answer["approve"])
            reply()
            expectClose()
        }
    }) { phone ->
        val change = phone.settingsProposal!!
        phone.decideSettings(change, approve = true, confirmedRisk = false)
        phone.decideSettings(change.copy(id = "other"), approve = true, confirmedRisk = true)
        assertFalse(phone.busy)
        repeat(2) { phone.decideSettings(change, approve = true, confirmedRisk = true) }
        until { !phone.busy && phone.settingsAnswer == true }
        assertNull(phone.settingsProposal)
        assertNull(phone.problem)
    }

    @Test fun aChangeForThePcCanOnlyBeDeclinedHere() = scenario({
        accept(settingsApprovals = true) {
            lists(SETTINGS_REPLY.replace("\"theme\"", "\"somethingNew\""))
            val answer = read("settings.proposal.decide")
            assertEquals(setOf("type", "id", "proposal", "approve"), answer.keys)
            assertEquals(JsonPrimitive(false), answer["approve"])
            reply()
            expectClose()
        }
    }) { phone ->
        val change = phone.settingsProposal!!
        phone.decideSettings(change, approve = true, confirmedRisk = true)
        assertFalse(phone.busy)
        phone.decideSettings(change, approve = false, confirmedRisk = false)
        until { !phone.busy && phone.settingsAnswer == false }
    }

    @Test fun aRefusalSaysTheChangeIsGoneAndARefreshShowsTheNewOne() = scenario({
        accept(settingsApprovals = true) {
            lists(SETTINGS_LOW)
            read("settings.proposal.decide"); deny("denied")
            read("folders.list"); reply(TEST_FOLDERS)
            lists(SETTINGS_REPLY)
            expectClose()
        }
    }) { phone ->
        phone.decideSettings(phone.settingsProposal!!, approve = true, confirmedRisk = false)
        until { !phone.busy && phone.problem != null }
        assertEquals(SETTINGS_GONE, phone.problem)
        assertNull(phone.settingsProposal)
        assertNull(phone.settingsAnswer)
        phone.refresh()
        until { !phone.busy && phone.settingsProposal?.id == "change-1" }
    }

    @Test fun aLostAnswerIsNeverSentAgain() = scenario({
        accept(settingsApprovals = true) {
            lists(SETTINGS_LOW)
            read("settings.proposal.decide")
        }
    }, {
        // Only reads are expected, so a second answer would fail here.
        accept(pairing = false, settingsApprovals = true) { lists("{}"); expectClose() }
    }) { phone ->
        val before = phone.draftSession
        phone.decideSettings(phone.settingsProposal!!, approve = true, confirmedRisk = false)
        until { !phone.busy && phone.info != null && phone.draftSession !== before }
        assertNull(phone.settingsProposal)
        assertNull(phone.settingsAnswer)
    }

    @Test fun aFailedReadLeavesTheTaskListAlone() = scenario({
        accept(settingsApprovals = true) {
            read("tasks.list"); reply("[{$TEST_SUMMARY}]")
            read("settings.proposal.get"); deny("failed")
            expectClose()
        }
    }) { phone ->
        assertEquals(1, phone.tasks.size)
        assertNull(phone.settingsProposal)
        assertNull(phone.problem)
    }
}
