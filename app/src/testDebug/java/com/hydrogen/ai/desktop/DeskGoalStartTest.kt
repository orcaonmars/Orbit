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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskGoalStartTest {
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

    private val started = LEAD_REPLY.replace("run-1", "run-2").replace("Add a receipt column", "Add a total")
    private suspend fun until(condition: () -> Boolean) = withTimeout(30_000) { while (!condition()) delay(10) }
    private suspend fun DeskController.idle() = until { !busy }

    private fun DeskEndpoint.fleet(run: String = "{}") {
        read("fleet.list"); reply("[]")
        read("fleet.lead.get"); reply(run)
    }
    private fun DeskEndpoint.offer(reply: String = GOAL_OFFER) {
        assertEquals(setOf("type", "id"), read("fleet.lead.projects").keys)
        reply(reply)
    }

    private suspend fun DeskController.open(peer: DeskTestPeer) {
        load(); idle()
        connect(peer.offer, peer.target.address)
        until { !busy && info != null }
        showFleet(true)
        until { !busy && showingFleet }
    }
    private suspend fun DeskController.write(goal: String = "Add a total"): DeskGoalForm {
        openGoal()
        until { !busy && goalForm?.offer != null }
        return goalForm!!.also { it.goal = goal; it.cap = "2" }
    }

    private fun scenario(vararg hosts: DeskTestPeer.() -> Unit, phone: suspend CoroutineScope.(DeskTestPeer, DeskController) -> Unit) = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, Memory(), fleetRefreshMs = 60_000L)
                val host = async(Dispatchers.IO) { hosts.forEach { peer.it() } }
                phone(peer, controller)
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun sendsExactlyWhatIsOnScreenOnceAndOpensTheRun() = scenario({
        accept(fleetLead = true, leadStart = true) {
            read("tasks.list"); reply("[]")
            fleet()
            offer(GOAL_OFFER_LAST)
            val start = read("fleet.lead.start")
            assertEquals(setOf("type", "id", "folder", "folderName", "goal", "choice", "capUsd", "clear"), start.keys)
            assertEquals(listOf("f1", "Observatory", "Add a total", "choice-1", "clear-1"),
                listOf("folder", "folderName", "goal", "choice", "clear").map(start::string))
            assertEquals(2.0, (start.getValue("capUsd") as JsonPrimitive).content.toDouble(), 0.0)
            reply("""{"run":"run-2"}""")
            fleet(started)
            expectClose()
        }
    }) { peer, phone ->
        phone.open(peer)
        val form = phone.write()
        assertNull(form.ready())
        form.agree(form.offer!!.last!!, true)
        val start = form.ready()!!
        repeat(2) { phone.startGoal(form, start) }
        until { !phone.busy && phone.lead?.id == "run-2" }
        assertNull(phone.goalForm)
        assertNull(phone.problem)
        assertEquals("run-2", phone.alertFocus)
        // The plan still waits for its own approval.
        assertEquals(listOf(DeskLeadAction.Approve, DeskLeadAction.Decline), phone.lead!!.actions)
    }

    private val shot = DeskGoalPicture(byteArrayOf(1, 2, 3, 4))

    @Test fun aSharedScreenshotConnectsOpensTheGoalAndGoesOutOnOnePress() = scenario({
        accept(fleetLead = true, leadStart = true, leadPicture = true) {
            read("tasks.list"); reply("[]")
            expectClose()
        }
    }, {
        accept(pairing = false, fleetLead = true, leadStart = true, leadPicture = true) {
            read("tasks.list"); reply("[]")
            fleet()
            offer(GOAL_OFFER_LOOK)
            val start = read("fleet.lead.start")
            assertEquals(setOf("type", "id", "folder", "folderName", "goal", "choice", "capUsd", "picture"), start.keys)
            assertEquals("AQIDBA==", start.string("picture"))
            assertEquals("Fix it", start.string("goal"))
            reply("""{"run":"run-2"}""")
            fleet(started)
            expectClose()
        }
    }) { peer, phone ->
        phone.load(); phone.idle()
        phone.connect(peer.offer, peer.target.address)
        until { !phone.busy && phone.info != null }
        phone.disconnect()
        phone.load(); phone.idle()
        var taken = 0
        phone.openFix(shot, "Fix it") { taken++ }
        until { !phone.busy && phone.goalForm?.offer != null }
        assertEquals(1, taken)
        val form = phone.goalForm!!
        assertSame(shot, form.picture)
        assertEquals("local/reader-7b", form.project!!.look!!.model)
        assertNull(form.ready())
        form.cap = "2"
        phone.startGoal(form, form.ready()!!)
        until { !phone.busy && phone.lead?.id == "run-2" }
        assertNull(phone.goalForm)
    }

    @Test fun aSharedScreenshotKeepsWordsTheOwnerWrote() = scenario({
        accept(fleetLead = true, leadStart = true, leadPicture = true) {
            read("tasks.list"); reply("[]")
            fleet()
            offer(GOAL_OFFER_LOOK)
            fleet()
            offer(GOAL_OFFER_LOOK)
            expectClose()
        }
    }) { peer, phone ->
        phone.open(peer)
        val form = phone.write("The total is cut off")
        phone.closeGoal()
        phone.openFix(shot, "Fix it") {}
        until { !phone.busy && phone.goalForm != null }
        assertSame(form, phone.goalForm)
        assertEquals("The total is cut off", form.goal)
        assertSame(shot, form.picture)
    }

    @Test fun aPcThatTakesNoScreenshotsIsNotAsked() = scenario({
        accept(fleetLead = true, leadStart = true) {
            read("tasks.list"); reply("[]")
            expectClose()
        }
    }) { peer, phone ->
        phone.load(); phone.idle()
        phone.connect(peer.offer, peer.target.address)
        until { !phone.busy && phone.info != null }
        var taken = 0
        phone.openFix(shot, "Fix it") { taken++ }
        until { !phone.busy && taken == 1 }
        assertEquals(FIX_UNSUPPORTED, phone.problem)
        assertNull(phone.goalForm)
    }

    @Test fun aPcWithoutTheFlagIsNeverAsked() = scenario({
        accept(fleetLead = true) {
            read("tasks.list"); reply("[]")
            fleet()
            expectClose()
        }
    }) { peer, phone ->
        phone.open(peer)
        assertFalse(phone.canStartGoal)
        phone.openGoal()
        assertFalse(phone.busy)
        assertNull(phone.goalForm)
    }

    @Test fun fleetAccessTurnedOffHidesTheButton() = scenario({
        accept(fleetLead = true, leadStart = true) {
            read("tasks.list"); reply("[]")
            read("fleet.list"); deny("fleet-disabled")
            expectClose()
        }
    }) { peer, phone ->
        phone.open(peer)
        assertFalse(phone.canStartGoal)
    }

    @Test fun aRefusalKeepsTheWordsShowsWhatChangedAndWaitsForAnotherPress() = scenario({
        accept(fleetLead = true, leadStart = true) {
            read("tasks.list"); reply("[]")
            fleet()
            offer()
            read("fleet.lead.start")
            deny("denied", "The models for this project changed. Look at them again.")
            offer(GOAL_OFFER.replace("choice-1", "choice-2").replace("gpt-5.5", "gpt-6"))
            assertEquals("choice-2", read("fleet.lead.start").string("choice"))
            reply("""{"run":"run-2"}""")
            fleet(started)
            expectClose()
        }
    }) { peer, phone ->
        phone.open(peer)
        val form = phone.write()
        val old = form.ready()!!
        phone.startGoal(form, old)
        until { !phone.busy && form.problem != null }
        assertSame(form, phone.goalForm)
        assertEquals("The models for this project changed. Look at them again.", form.problem)
        assertEquals("Add a total", form.goal)
        assertEquals("gpt-6", form.project!!.use!!.lead.model)
        // What was on screen before can no longer be sent.
        phone.startGoal(form, old)
        assertFalse(phone.busy)
        phone.startGoal(form, form.ready()!!)
        until { !phone.busy && phone.lead?.id == "run-2" }
    }

    @Test fun aRunUnderWayShowsNoFormAndOpensThatRun() = scenario({
        accept(fleetLead = true, leadStart = true) {
            read("tasks.list"); reply("[]")
            fleet(LEAD_REPLY)
            offer(GOAL_OFFER.dropLast(1) + ",\"busy\":true}")
            expectClose()
        }
    }) { peer, phone ->
        phone.open(peer)
        val form = phone.write()
        assertTrue(form.offer!!.busy)
        assertNull(form.ready())
        phone.openLeadRun()
        assertNull(phone.goalForm)
        assertEquals("run-1", phone.alertFocus)
    }

    @Test fun aLostAnswerReadsTheRunAndFindsItStarted() = scenario({
        accept(fleetLead = true, leadStart = true) {
            read("tasks.list"); reply("[]")
            fleet()
            offer()
            read("fleet.lead.start")
        }
    }, {
        // A second start would fail here, because only reads are expected.
        accept(pairing = false, fleetLead = true, leadStart = true) {
            read("tasks.list"); reply("[]")
            fleet(started)
            expectClose()
        }
    }) { peer, phone ->
        phone.open(peer)
        val form = phone.write()
        phone.startGoal(form, form.ready()!!)
        // The phone connects again by itself.
        until { !phone.busy && phone.lead != null }
        assertEquals("run-2", phone.lead!!.id)
        assertEquals("run-2", phone.alertFocus)
        assertNull(phone.goalForm)
        assertNull(phone.problem)
    }

    @Test fun aLostAnswerWithoutARunKeepsTheWordsAndSendsNothing() = scenario({
        accept(fleetLead = true, leadStart = true) {
            read("tasks.list"); reply("[]")
            fleet()
            offer()
            read("fleet.lead.start")
        }
    }, {
        accept(pairing = false, fleetLead = true, leadStart = true) {
            read("tasks.list"); reply("[]")
            fleet()
            offer()
            expectClose()
        }
    }) { peer, phone ->
        phone.open(peer)
        val form = phone.write()
        phone.startGoal(form, form.ready()!!)
        // The phone connects again by itself.
        until { !phone.busy && phone.goalForm != null }
        assertSame(form, phone.goalForm)
        assertEquals("Add a total", form.goal)
        assertEquals(GOAL_UNSURE, form.problem)
    }

    @Test fun aFailedReadCanBeTriedAgainAndClosingKeepsTheWords() = scenario({
        accept(fleetLead = true, leadStart = true) {
            read("tasks.list"); reply("[]")
            fleet()
            read("fleet.lead.projects"); deny("failed")
            offer()
            offer()
            expectClose()
        }
    }) { peer, phone ->
        phone.open(peer)
        phone.openGoal()
        until { !phone.busy && phone.goalForm?.problem != null }
        val form = phone.goalForm!!
        assertEquals(GOAL_UNREAD, form.problem)
        phone.rereadGoal(form)
        until { !phone.busy && form.offer != null }
        assertNull(form.problem)
        form.goal = "Half a thought"
        phone.closeGoal()
        assertNull(phone.goalForm)
        phone.openGoal()
        until { !phone.busy && phone.goalForm != null }
        assertEquals("Half a thought", phone.goalForm!!.goal)
        assertNotNull(phone.goalForm!!.offer)
    }
}
