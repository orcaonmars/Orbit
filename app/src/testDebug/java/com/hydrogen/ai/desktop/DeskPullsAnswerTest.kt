package com.hydrogen.ai.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskPullsAnswerTest {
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

    private suspend fun until(condition: () -> Boolean) = withTimeout(5000) { while (!condition()) delay(10) }
    private fun DeskEndpoint.fleet(pulls: String?) {
        read("fleet.list"); reply("[]")
        if (pulls != null) get(pulls)
    }
    private fun DeskEndpoint.get(pulls: String) {
        assertEquals(setOf("type", "id"), read("fleet.pulls.get").keys)
        reply(pulls)
    }
    private fun DeskEndpoint.review(work: String, json: String) {
        val asked = read("fleet.pulls.review")
        assertEquals(setOf("type", "id", "work"), asked.keys)
        assertEquals(work, asked.string("work"))
        reply(json)
    }

    private fun scenario(vararg hosts: DeskTestPeer.() -> Unit, phone: suspend CoroutineScope.(DeskController) -> Unit) = runBlocking {
        withTimeout(20_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, Memory(), fleetRefreshMs = 60_000L)
                val host = async(Dispatchers.IO) { hosts.forEach { peer.it() } }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                until { !controller.busy && controller.info != null }
                controller.showFleet(true)
                until { !controller.busy }
                phone(controller)
                controller.disconnect()
                host.await()
            }
        }
    }
    private fun DeskTestPeer.fleetHost(pairing: Boolean = true, flag: Boolean = true, scenario: DeskEndpoint.() -> Unit) =
        accept(pairing = pairing, pullRequests = flag) { read("tasks.list"); reply("[]"); scenario(); expectClose() }

    @Test fun aPcWithoutTheFlagIsNeverAsked() = scenario({ fleetHost(flag = false) { fleet(null) } }) { phone ->
        assertTrue(phone.pulls.works.isEmpty())
    }

    @Test fun allowsExactlyWhatIsOnScreenOnce() = scenario({
        fleetHost {
            fleet(PULLS_FIX)
            review("w1", PULL_PUSH)
            val answer = read("fleet.pulls.allow")
            assertEquals(setOf("type", "id", "work", "review"), answer.keys)
            assertEquals(listOf("w1", "push-review"), listOf(answer.string("work"), answer.string("review")))
            reply()
            get(PULLS_PUSHING)
        }
    }) { phone ->
        phone.openPull(phone.pulls.works.single())
        until { !phone.busy && phone.pullReview != null }
        val shown = phone.pullReview!!
        phone.allowPull(shown.copy(review = "another"))
        assertFalse(phone.busy)
        repeat(2) { phone.allowPull(shown) }
        until { !phone.busy && phone.pullAllowed }
        assertNull(phone.pullReview)
        assertNull(phone.problem)
        assertNull(phone.pulls.works.single().asks)
    }

    @Test fun withoutTheOwnersPermissionNothingOpens() = scenario({
        fleetHost { fleet(PULLS_FIX.replace("\"mayAllow\":true,", "")) }
    }) { phone ->
        assertEquals(DeskPullAsk.Push, phone.pulls.works.single().asks)
        phone.openPull(phone.pulls.works.single())
        assertFalse(phone.busy)
    }

    @Test fun whatOnlyThePcMayAllowIsNeverSent() = scenario({
        fleetHost { fleet(PULLS_FIX); review("w1", PULL_PUSH.replace("\"review\":\"push-review\"", "\"onPc\":true")) }
    }) { phone ->
        phone.openPull(phone.pulls.works.single())
        until { !phone.busy && phone.pullReview != null }
        phone.allowPull(phone.pullReview!!)
        assertFalse(phone.busy)
    }

    @Test fun aRefusalClosesTheQuestionAndShowsTheLatestState() = scenario({
        fleetHost {
            fleet(PULLS_LIST)
            review("w2", PULL_MERGE)
            read("fleet.pulls.allow"); deny("denied")
            get("""{"works":[]}""")
        }
    }) { phone ->
        phone.openPull(phone.pulls.works.single())
        until { !phone.busy && phone.pullReview != null }
        phone.allowPull(phone.pullReview!!)
        until { !phone.busy && phone.problem != null }
        assertEquals(PULL_CHANGED, phone.problem)
        assertNull(phone.pullReview)
        assertFalse(phone.pullAllowed)
        assertTrue(phone.pulls.works.isEmpty())
    }

    @Test fun aQuestionThatWasAnsweredOnThePcCloses() = scenario({
        fleetHost { fleet(PULLS_FIX); review("w1", PULL_PUSH); fleet(PULLS_PUSHING) }
    }) { phone ->
        phone.openPull(phone.pulls.works.single())
        until { !phone.busy && phone.pullReview != null }
        phone.refresh()
        until { !phone.busy }
        assertNull(phone.pullReview)
        assertNotNull(phone.pulls.works.single())
    }

    @Test fun aLostAnswerIsNeverSentAgain() = scenario({
        accept(pullRequests = true) {
            read("tasks.list"); reply("[]")
            fleet(PULLS_FIX)
            review("w1", PULL_PUSH)
            read("fleet.pulls.allow")
        }
    }, {
        // Only reads are expected, so a second answer would fail here.
        fleetHost(pairing = false) { fleet(PULLS_PUSHING) }
    }) { phone ->
        phone.openPull(phone.pulls.works.single())
        until { !phone.busy && phone.pullReview != null }
        val before = phone.draftSession
        phone.allowPull(phone.pullReview!!)
        until { !phone.busy && phone.info != null && phone.draftSession !== before }
        assertNull(phone.pullReview)
        assertFalse(phone.pullAllowed)
    }

    @Test fun aRefusedReadLeavesTheTasksAlone() = scenario({
        fleetHost { fleet(null); read("fleet.pulls.get"); deny("failed") }
    }) { phone ->
        assertTrue(phone.pulls.works.isEmpty())
        assertNull(phone.problem)
    }
}
