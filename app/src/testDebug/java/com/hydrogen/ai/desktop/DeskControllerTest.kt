package com.hydrogen.ai.desktop

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskControllerTest {
    private class TestStorage : DeskStorage {
        private var binding: DeskPair? = null
        val saves = AtomicInteger()
        override var generation = 0L
        private fun DeskPair.clonePair() = DeskPair(target, DeskIdentity(identity.privateKey.copyOf()))
        override fun save(pair: DeskPair, expectedGeneration: Long) {
            check(generation++ == expectedGeneration)
            saves.incrementAndGet()
            binding = pair.clonePair()
        }
        override fun load() = binding?.clonePair()
        override fun forget() {
            binding?.close()
            binding = null
            generation++
        }
    }

    private suspend fun until(condition: () -> Boolean) {
        withTimeout(3000) { while (!condition()) delay(10) }
    }

    @Test fun buffersInFlightChangesRefreshesGapsAndNeverApprovesAChangedStep() = runBlocking {
        withTimeout(12_000) {
            DeskTestPeer().use { peer ->
                val vault = TestStorage()
                val controller = DeskController(this, vault)
                val gap = CountDownLatch(1)
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("tasks.list")
                        reply("[{$TEST_SUMMARY}]")
                        read("task.get")
                        send("""{"type":"event","task":"t1","seq":6,"event":"text","message":"m2","delta":"In flight"}""")
                        reply(TEST_TASK)
                        check(gap.await(5, TimeUnit.SECONDS))
                        send("""{"type":"event","task":"t1","seq":8,"event":"text","message":"m2","delta":"Missing one"}""")
                        read("task.get")
                        val snapshot = TEST_TASK.replace("\"seq\":5", "\"seq\":8").replace("\"steps\":[]", "\"steps\":[$TEST_STEP]")
                        reply(snapshot)
                        read("task.get")
                        reply(snapshot.replace("Friday", "Saturday"))
                        // No step.decide is sent, and the second tap is ignored during the refresh.
                        expectClose()
                    }
                    peer.accept(pairing = false) {
                        read("tasks.list")
                        reply("[{$TEST_SUMMARY}]")
                        check(read("task.get").string("task") == "t1")
                        reply(TEST_TASK)
                        expectClose()
                    }
                }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                until { !controller.busy && controller.tasks.isNotEmpty() }
                assertEquals(1, vault.saves.get())
                controller.open("t1")
                until { !controller.busy && controller.task?.seq == 6L }
                assertEquals("In flight", controller.task!!.messages.last().text)
                gap.countDown()
                until { !controller.busy && controller.task?.seq == 8L }
                val review = DeskReview("t1", controller.task!!.steps.single())
                repeat(2) { controller.decide(review, true, false, "") }
                until { !controller.busy && controller.problem != null }
                assertTrue(controller.problem!!.contains("changed"))
                assertTrue(controller.task!!.steps.single().diff!!.contains("Saturday"))
                controller.disconnect()
                assertNull(controller.task)
                assertTrue(controller.tasks.isEmpty())
                controller.connect()
                until { !controller.busy && controller.task?.seq == 5L }
                assertTrue(controller.task!!.steps.isEmpty())
                assertEquals(1, vault.saves.get())
                controller.disconnect()
                controller.forget()
                until { !controller.busy && controller.saved == null }
                host.await()
            }
        }
    }

    @Test fun pairingIsNeverSavedWhenTheAuthenticatedHelloIsForAnotherPhone() = runBlocking {
        withTimeout(5000) {
            DeskTestPeer().use { peer ->
                val vault = TestStorage()
                val controller = DeskController(this, vault)
                val host = async(Dispatchers.IO) { peer.accept(wrongHelloId = true) }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                until { !controller.busy }
                assertFalse(controller.connecting)
                assertNull(controller.saved)
                assertEquals(0, vault.saves.get())
                assertTrue(controller.problem != null)
                host.await()
            }
        }
    }
}
