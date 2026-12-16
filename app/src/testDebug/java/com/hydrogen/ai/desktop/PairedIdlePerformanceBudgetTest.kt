package com.hydrogen.ai.desktop

import kotlinx.coroutines.*
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Real encrypted loopback frames; only the phone's coroutine timers use virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
class PairedIdlePerformanceBudgetTest {
    @Test fun optionalWatchHasAtMostAnHourOfScheduledReads() = runTest {
        val snapshots = mutableListOf<Long>()
        val result = watchDesktopAlerts(
            read = { emit ->
                // Zero-cost synthetic responses model the highest steady-state request rate.
                while (true) {
                    check(snapshots.size < 180) { "Watch exceeded the hourly read budget" }
                    snapshots += testScheduler.currentTime
                    emit("local", emptyList())
                    delay(ALERT_POLL_MS)
                }
            },
            status = {}, changes = { _, _ -> }
        )
        assertEquals(DesktopAlertStatus.ENDED, result)
        assertEquals(3_600_000L, testScheduler.currentTime)
        assertEquals((0L until 3_600_000L step 20_000L).toList(), snapshots)
        println("ORBIT_ALERTS virtualMs=${testScheduler.currentTime} snapshots=${snapshots.size}")
    }

    @Test fun connectedPanelsOnlyWakeForTheExpectedHeartbeatAndVisibleFleetReads() = runBlocking {
        val clock = TestCoroutineScheduler()
        val scope = CoroutineScope(StandardTestDispatcher(clock) + Job())
        val vault = object : DeskStorage {
            override val generation = 0L
            override fun load(): DeskPair? = null
            override fun save(pair: DeskPair, expectedGeneration: Long) = Unit
            override fun forget() = Unit
        }
        val controller = DeskController(scope, vault)
        // Pump IO completions without advancing the clock. This is a hang guard, not a time budget.
        suspend fun settle(ready: () -> Boolean) = withTimeout(15_000) {
            while (true) {
                clock.runCurrent()
                if (ready()) break
                delay(1)
            }
        }
        suspend fun show(open: Boolean) {
            controller.showFleet(open)
            settle { !controller.busy }
            assertNull(controller.problem)
            assertEquals(open, controller.showingFleet)
        }
        DeskTestPeer().use { peer ->
            val host = async(Dispatchers.IO) {
                peer.accept {
                    fun tasks() { read("tasks.list"); reply("[]") }
                    fun fleet(turn: Int) {
                        val query = read("fleet.list")
                        assertEquals(setOf("type", "id"), query.keys)
                        reply("""[{"id":"one","title":"Notes","status":"running","turns":$turn,"maxTurns":12,"healthNote":"","updated":$turn}]""")
                    }
                    tasks()
                    fleet(1) // No earlier heartbeat or task poll.
                    read("ping"); reply()
                    tasks()
                    fleet(1)
                    tasks() // A short visit ends before the first scheduled read.
                    fleet(1)
                    for (turn in 2..6) fleet(turn)
                    tasks()
                    read("ping"); reply()
                    fleet(1)
                    tasks()
                    fleet(1) // Reopened explicitly after 29,999 ms with no periodic reads.
                    expectClose()
                }
            }
            try {
                controller.load()
                settle { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                settle { !controller.busy && controller.info != null }
                clock.advanceTimeBy(29_999)
                show(true)
                clock.advanceTimeBy(1)
                clock.runCurrent()
                show(false) // Queue behind the heartbeat. The server verifies the exact order.
                show(true)
                clock.advanceTimeBy(4_999)
                show(false)
                show(true)
                for (turn in 2L..6L) {
                    clock.advanceTimeBy(5_000)
                    settle { controller.fleetItems.singleOrNull()?.turns == turn }
                }
                show(false)
                clock.advanceTimeBy(1)
                clock.runCurrent()
                show(true)
                show(false)
                clock.advanceTimeBy(29_999)
                show(true)
                assertEquals(89_999L, clock.currentTime)
                controller.disconnect()
                settle { scope.coroutineContext.job.children.none() }
                host.await()
                clock.advanceTimeBy(3_600_000)
                clock.runCurrent()
                assertNull(controller.info)
                assertEquals(0, scope.coroutineContext.job.children.count())
                println("ORBIT_PAIRED virtualMs=89999 heartbeats=2 scheduledFleetReads=5 disconnectedHour=0")
            } finally {
                controller.disconnect()
                scope.cancel()
                clock.runCurrent()
            }
        }
    }
}
