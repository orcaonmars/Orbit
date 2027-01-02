package com.hydrogen.ai.desktop

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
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
        withTimeout(30_000) { while (!condition()) delay(10) }
    }

    @Test fun buffersInFlightChangesRefreshesGapsAndNeverApprovesAChangedStep() = runBlocking {
        withTimeout(60_000) {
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
                        check(gap.await(60, TimeUnit.SECONDS))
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

    @Test fun fileRequestsBindToOneScreenAndLeaveNoPreviewOnBackOrDisconnect() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage())
                val host = async(Dispatchers.IO) {
                    peer.accept(fileReview = true) {
                        read("tasks.list"); reply("[]")
                        read("folders.list"); reply(REVIEW_ROOTS)
                        read("folders.list"); reply(REVIEW_ROOTS)
                        read("files.list"); reply(REVIEW_RECEIPT)
                        read("files.poll"); reply(REVIEW_LIST)
                        read("folders.list"); reply(REVIEW_ROOTS)
                        read("files.preview"); reply(REVIEW_RECEIPT)
                        read("files.poll"); reply(REVIEW_TEXT)
                        read("folders.list"); reply(REVIEW_ROOTS)
                        read("folders.list"); reply(REVIEW_ROOTS)
                        read("files.list"); reply(REVIEW_RECEIPT)
                        read("files.cancel"); reply()
                        expectClose()
                    }
                }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                until { controller.info != null && !controller.busy }
                val current = checkNotNull(controller.info)
                controller.openFiles(current.copy())
                assertFalse(controller.busy)
                controller.openFiles(current)
                until { !controller.busy }
                val roots = controller.filePage as DeskFilePage.Options
                val selected = roots.choices.single()
                controller.requestFile(roots, DeskFileChoice(selected.root))
                assertFalse(controller.busy)
                repeat(2) { controller.requestFile(roots, selected) }
                until { !controller.busy }
                val waiting = controller.filePage as DeskFilePage.Waiting
                controller.refresh()
                controller.showFleet(true)
                controller.requestFile(roots, selected)
                assertFalse(controller.busy)
                controller.checkFile(waiting)
                until { !controller.busy }
                val list = controller.filePage as DeskFilePage.Options
                controller.requestFile(list, list.choices.last())
                until { !controller.busy }
                controller.checkFile(waiting)
                assertFalse(controller.busy)
                controller.checkFile(controller.filePage as DeskFilePage.Waiting)
                until { !controller.busy }
                val preview = controller.filePage as DeskFilePage.Preview
                assertEquals("Friday\n10:00", preview.text)
                controller.closeFiles(preview)
                assertNull(controller.filePage)
                controller.openFiles(current)
                until { !controller.busy }
                val latest = controller.filePage as DeskFilePage.Options
                controller.requestFile(latest, latest.choices.single())
                until { !controller.busy }
                controller.closeFiles(controller.filePage as DeskFilePage.Waiting)
                until { !controller.busy }
                assertNull(controller.filePage)
                assertNull(controller.problem)
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun losingAFileReceiptNeverReplaysItOrOpensFilesOnAnOlderPc() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage()) { }
                val host = async(Dispatchers.IO) {
                    peer.accept(fileReview = true) {
                        read("tasks.list"); reply("[]")
                        read("folders.list"); reply(REVIEW_ROOTS)
                        read("folders.list"); reply(REVIEW_ROOTS)
                        read("files.list"); reply(REVIEW_RECEIPT)
                        read("files.poll")
                    }
                    peer.accept(pairing = false) {
                        read("tasks.list"); reply("[]")
                        expectClose()
                    }
                }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                until { !controller.busy && controller.info != null }
                val old = checkNotNull(controller.info)
                controller.openFiles(old)
                until { !controller.busy }
                val roots = controller.filePage as DeskFilePage.Options
                controller.requestFile(roots, roots.choices.single())
                until { !controller.busy }
                val waiting = controller.filePage as DeskFilePage.Waiting
                controller.checkFile(waiting)
                until { !controller.busy && controller.info?.fileReview == false }
                assertNull(controller.filePage)
                controller.checkFile(waiting)
                controller.openFiles(old)
                controller.openFiles(checkNotNull(controller.info))
                assertFalse(controller.busy)
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun modelAddressOnlyComesFromTheCurrentAuthenticatedConnection() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val vault = TestStorage()
                val controller = DeskController(this, vault)
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("tasks.list")
                        reply("[]")
                        expectClose()
                    }
                }
                controller.load()
                until { !controller.busy }
                val unverified = DeskInfo("PC", "1", emptyList())
                assertNull(controller.connectedHost(unverified))
                controller.connect(peer.offer, peer.target.address)
                assertNull(controller.connectedHost(unverified))
                until { controller.info != null && !controller.busy }
                val current = requireNotNull(controller.info)
                assertEquals(peer.target.address.host, controller.connectedHost(current))
                assertNull(controller.connectedHost(current.copy()))
                vault.forget()
                assertNull(controller.connectedHost(current))
                controller.disconnect()
                assertNull(controller.connectedHost(current))
                host.await()
            }
        }
    }

    @Test fun pairingIsNeverSavedWhenTheAuthenticatedHelloIsForAnotherPhone() = runBlocking {
        withTimeout(60_000) {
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

    @Test fun reconnectKeepsAnUnsentFollowUpOnlyForTheSameSharedTask() = runBlocking {
        withTimeout(60_000) {
            for (sameTask in listOf(true, false)) DeskTestPeer().use { peer ->
                val drop = CountDownLatch(1)
                val retry = CompletableDeferred<Unit>()
                val controller = DeskController(this, TestStorage()) { retry.await() }
                val draft = "Inspect the updated viewing guide. 检查更新后的指南。"
                val anotherSummary = TEST_SUMMARY.replace("\"t1\"", "\"t2\"")
                val anotherTask = TEST_TASK.replace("\"t1\"", "\"t2\"")
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("tasks.list")
                        reply("[{$TEST_SUMMARY}]")
                        assertEquals("t1", read("task.get").string("task"))
                        reply(TEST_TASK)
                        check(drop.await(60, TimeUnit.SECONDS))
                    }
                    peer.accept(pairing = false) {
                        read("tasks.list")
                        reply(if (sameTask) "[{$TEST_SUMMARY}]" else "[{$anotherSummary}]")
                        assertEquals(if (sameTask) "t1" else "t2", read("task.get").string("task"))
                        reply(if (sameTask) TEST_TASK.replace("\"seq\":5", "\"seq\":8") else anotherTask)
                        // Restoring a draft must never send it. Only the reads above are allowed.
                        expectClose()
                    }
                }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                until { !controller.busy && controller.tasks.isNotEmpty() }
                controller.open("t1")
                until { !controller.busy && controller.task != null }
                controller.changeDraft(draft)
                drop.countDown()
                until { controller.reconnecting }
                assertNull(controller.task)
                assertEquals("", controller.draft)
                retry.complete(Unit)
                until { !controller.busy && controller.info != null }
                if (sameTask) {
                    assertEquals(8L, controller.task?.seq)
                    assertEquals(draft, controller.draft)
                } else {
                    assertNull(controller.task)
                    controller.open("t2")
                    until { !controller.busy && controller.task?.summary?.id == "t2" }
                    assertEquals("", controller.draft)
                }
                controller.disconnect()
                assertEquals("", controller.draft)
                host.await()
            }
        }
    }

    @Test fun reconnectDoesNotRestoreAFollowUpThatMayHaveBeenSent() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val retry = CompletableDeferred<Unit>()
                val controller = DeskController(this, TestStorage()) { retry.await() }
                val draft = "Review the updated viewing guide."
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("tasks.list")
                        reply("[{$TEST_SUMMARY}]")
                        read("task.get")
                        reply(TEST_TASK)
                        assertEquals(draft, read("task.send").string("text"))
                        // Close without acknowledging; the user must check whether it reached the PC.
                    }
                    peer.accept(pairing = false) {
                        read("tasks.list")
                        reply("[{$TEST_SUMMARY}]")
                        read("task.get")
                        reply(TEST_TASK)
                        expectClose()
                    }
                }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                until { !controller.busy && controller.tasks.isNotEmpty() }
                controller.open("t1")
                until { !controller.busy && controller.task != null }
                controller.changeDraft(draft)
                controller.followUp()
                until { controller.reconnecting }
                retry.complete(Unit)
                until { !controller.busy && controller.task != null }
                assertEquals("", controller.draft)
                assertTrue(controller.problem!!.contains("before sending again"))
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun aFollowUpThePcHasNoTimeForKeepsItsTextAndTask() = runBlocking {
        withTimeout(60_000) {
            for (code in listOf("busy", "rate-limited")) DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage())
                val draft = "Check the opening hours too. 也检查开放时间。"
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("tasks.list")
                        reply("[{$TEST_SUMMARY}]")
                        read("task.get")
                        reply(TEST_TASK)
                        assertEquals(draft, read("task.send").string("text"))
                        deny(code)
                        // Sent once more only after another tap.
                        assertEquals(draft, read("task.send").string("text"))
                        reply()
                        read("task.get")
                        reply(TEST_TASK)
                        expectClose()
                    }
                }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                until { !controller.busy && controller.tasks.isNotEmpty() }
                controller.open("t1")
                until { !controller.busy && controller.task != null }
                controller.changeDraft(draft)
                controller.followUp()
                until { !controller.busy && controller.problem != null }
                assertEquals("t1", controller.task?.summary?.id)
                assertEquals(draft, controller.draft)
                controller.followUp()
                until { !controller.busy && controller.draft.isEmpty() }
                assertNull(controller.problem)
                controller.disconnect()
                host.await()
            }
        }
    }

    // orbit-desktop docs/PROTOCOL.md v1: step.decide is not replayable. Only task.get
    // can restore a trusted, subscribed preview after a dropped connection.
    @Test fun reconnectsWithAFreshSnapshotAndNeverReplaysAnUnacknowledgedDecision() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val vault = TestStorage()
                val retry = CompletableDeferred<Unit>()
                val controller = DeskController(this, vault) { retry.await() }
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("tasks.list")
                        reply("[{$TEST_SUMMARY}]")
                        repeat(2) {
                            assertEquals("t1", read("task.get").string("task"))
                            reply(TEST_TASK.replace("[]", "[$TEST_STEP]"))
                        }
                        val decision = read("step.decide")
                        assertEquals(setOf("type", "id", "task", "step", "approve"), decision.keys)
                        assertEquals("s1", decision.string("step"))
                        assertEquals("t1", decision.string("task"))
                        assertTrue(decision.flag("approve"))
                        // Drop the connection before acknowledging. The phone cannot infer the result.
                    }
                    peer.accept(pairing = false) {
                        read("tasks.list")
                        reply("[{$TEST_SUMMARY}]")
                        assertEquals("t1", read("task.get").string("task"))
                        reply(TEST_TASK)
                        send("""{"type":"event","task":"t1","seq":6,"event":{"event":"text","message":"m2","delta":"Resumed"}}""")
                        expectClose()
                    }
                }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                until { !controller.busy && controller.tasks.isNotEmpty() }
                controller.open("t1")
                until { !controller.busy && controller.task != null }
                val review = DeskReview("t1", controller.task!!.steps.single())
                val originalSession = controller.draftSession
                controller.decide(review, approve = true, confirmedRisk = false, note = "")
                until { controller.reconnecting }
                assertNull(controller.task)
                assertNull(controller.info)
                assertTrue(controller.busy)
                assertTrue(controller.problem!!.contains("before sending again"))
                retry.complete(Unit)
                until { !controller.busy && controller.task?.seq == 6L }
                assertEquals("Resumed", controller.task!!.messages.last().text)
                assertTrue(originalSession !== controller.draftSession)
                assertTrue(controller.task!!.steps.isEmpty())
                assertTrue(controller.problem!!.contains("before sending again"))
                assertEquals(1, vault.saves.get())
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun aMissingPreviousTaskLeavesTheFreshListWithANotice() = expectMissingPreviousTask(false)

    @Test fun aMissingPreviousTaskKeepsTheUncertainFollowUpWarning() = expectMissingPreviousTask(true)

    private fun expectMissingPreviousTask(actionInFlight: Boolean) = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val vault = TestStorage()
                val drop = CountDownLatch(1)
                val retry = CompletableDeferred<Unit>()
                val controller = DeskController(this, vault) { retry.await() }
                val replacement = TEST_SUMMARY.replace("t1", "t2")
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("tasks.list")
                        reply("[]")
                        expectClose()
                    }
                    peer.accept(pairing = false) {
                        read("tasks.list")
                        reply("[{$TEST_SUMMARY}]")
                        assertEquals("t1", read("task.get").string("task"))
                        reply(TEST_TASK)
                        if (actionInFlight) {
                            assertEquals("Add the date", read("task.send").string("text"))
                        } else {
                            check(drop.await(60, TimeUnit.SECONDS))
                        }
                    }
                    peer.accept(pairing = false) {
                        read("tasks.list")
                        reply("[{$replacement}]")
                        // The missing ID is not fetched, and the explicit follow-up is not resent.
                        expectClose()
                    }
                }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                until { !controller.busy && controller.info != null }
                assertTrue(controller.tasks.isEmpty())
                assertNull(controller.problem)
                assertFalse(controller.previousTaskNotListed)
                controller.disconnect()
                controller.connect()
                until { !controller.busy && controller.tasks.singleOrNull()?.id == "t1" }
                controller.open("t1")
                until { !controller.busy && controller.task != null }
                if (actionInFlight) {
                    controller.changeDraft("Add the date")
                    controller.followUp()
                } else {
                    drop.countDown()
                }
                until { controller.reconnecting }
                retry.complete(Unit)
                until { !controller.busy && controller.tasks.singleOrNull()?.id == "t2" }
                val missing = controller.previousTaskNotListed
                val warning = controller.problem
                val selected = controller.task
                val connectedHost = controller.connectedHost(checkNotNull(controller.info))
                controller.disconnect()
                host.await()

                assertNull(selected)
                assertTrue(missing)
                if (actionInFlight) {
                    assertEquals("Your last action may have reached the PC. Check the task before sending again.", warning)
                } else {
                    assertNull(warning)
                    assertEquals(peer.target.address.host, connectedHost)
                }
            }
        }
    }

    @Test fun aRevokedPhoneIsNotRetriedAndRepeatedDropsHaveABudget() = runBlocking {
        withTimeout(60_000) {
            for (revoked in listOf(true, false)) DeskTestPeer().use { peer ->
                val waits = mutableListOf<Long>()
                val controller = DeskController(this, TestStorage()) { waits.add(it) }
                val host = async(Dispatchers.IO) {
                    peer.accept { read("tasks.list") }
                    if (revoked) peer.accept(pairing = false, refusal = "not-paired")
                    else repeat(3) { peer.accept(pairing = false) { read("tasks.list") } }
                }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                host.await()
                until { !controller.busy }
                assertEquals(if (revoked) listOf(2_000L) else listOf(2_000L, 6_000L, 18_000L), waits)
                assertTrue(controller.problem!!.contains(if (revoked) "pair again" else "Wake it"))
                assertFalse(controller.reconnecting)
                assertNull(controller.info)
                controller.disconnect()
            }
        }
    }

    /** #172: a saved pairing whose handshake reply is cut off retries; a PC that hangs up first still asks to pair again. */
    @Test fun aCutOffHandshakeReplyRetriesButAPcThatHangsUpTurnsThePhoneAway() = runBlocking {
        withTimeout(60_000) {
            for (reset in listOf(false, true)) DeskTestPeer().use { peer ->
                val waits = mutableListOf<Long>()
                val controller = DeskController(this, TestStorage()) { waits.add(it) }
                val host = async(Dispatchers.IO) {
                    peer.accept { read("tasks.list") }
                    if (reset) peer.accept(pairing = false, hangUp = true)
                    else {
                        peer.accept(pairing = false, cutReply = true)
                        repeat(2) { peer.accept(pairing = false) { read("tasks.list") } }
                    }
                }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                host.await()
                until { !controller.busy }
                // Every drop uses one of the limited reconnect waits. The cut-off reply must use one too, not end in a re-pair.
                if (reset) {
                    assertEquals(listOf(2_000L), waits)
                    assertEquals(DESK_TURNED_AWAY, controller.problem)
                } else {
                    assertEquals(listOf(2_000L, 6_000L, 18_000L), waits)
                    assertTrue(controller.problem!!.contains("Wake it"))
                    assertFalse(controller.problem!!.contains("pair again"))
                }
                assertFalse(controller.reconnecting)
                controller.disconnect()
            }
        }
    }

    @Test fun leavingThePanelOrForgettingAPairingStopsPendingReconnects() = runBlocking {
        withTimeout(60_000) {
            for (forget in listOf(false, true)) DeskTestPeer().use { peer ->
                val vault = TestStorage()
                val retry = CompletableDeferred<Unit>()
                val controller = DeskController(this, vault) { retry.await() }
                val host = async(Dispatchers.IO) { peer.accept { read("tasks.list") } }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                until { controller.reconnecting }
                if (forget) vault.forget() else controller.disconnect()
                retry.complete(Unit)
                until { !controller.busy }
                assertNull(controller.info)
                assertFalse(controller.connecting)
                if (forget) assertTrue(controller.problem!!.contains("pairing changed"))
                assertEquals(1, vault.saves.get())
                host.await()
            }
        }
    }

    @Test fun followReadsOnlyTheSelectedRosterAndEndsAsSoonAsTheTaskStops() = runBlocking {
        withTimeout(60_000) {
            for (fleet in listOf(true, false)) DeskTestPeer().use { peer ->
                val vault = TestStorage()
                val key = if (fleet) DesktopTaskKey(AlertArea.FLEET, "run-1") else DesktopTaskKey(AlertArea.PROJECT, "links")
                val fields = """"id":"links","title":"cat private.txt","folder":"docs","mode":"act","state":"working","pending":0"""
                val project = "{$fields}"
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("tasks.list")
                        reply("[$project]")
                        if (fleet) {
                            read("fleet.list")
                            reply("[$running]")
                        } else {
                            read("task.get")
                            reply("""{"seq":1,"task":{$fields,"messages":[],"steps":[],"planReady":false}}""")
                        }
                        expectClose()
                    }
                    peer.accept(pairing = false) {
                        val request = if (fleet) "fleet.list" else "tasks.list"
                        val first = if (fleet) running else project
                        val other = first.replace(key.id, "other")
                        val last = if (fleet) first.replace("running", "done") else first.replace("working", "finished")
                        read(request)
                        reply("[$other,$first]")
                        read(request)
                        reply("[$other,$last]")
                        expectClose()
                    }
                }
                val controller = DeskController(this, vault)
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                until { !controller.busy && controller.info != null }
                assertNull(controller.followGeneration(key))
                if (fleet) controller.showFleet(true) else controller.open(key.id)
                until { !controller.busy }
                assertEquals(vault.generation, controller.followGeneration(key))
                assertNull(controller.followGeneration(key.copy(id = "other")))
                controller.disconnect()
                assertNull(controller.followGeneration(key))
                val rows = mutableListOf<DesktopAlertRow>()
                val result = watchDesktopSnapshots(
                    read = { emit -> readDesktopAlertSnapshots(vault, {}, emit, pollMs = 50, follow = key) },
                    status = {}
                ) { _, snapshot, _ -> rows += snapshot.single() }
                assertEquals(DesktopAlertStatus.ENDED, result)
                assertEquals(key, rows.single().key)
                assertEquals("", rows.single().title)
                assertEquals(if (fleet) 1L else null, rows.single().turns)
                host.await()
                vault.forget()
            }
        }
    }

    @Test fun desktopWatchReadsOnlyPairedRostersAndStopClosesTheSocket() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val vault = TestStorage()
                val answers = AtomicInteger()
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("tasks.list")
                        reply("[]")
                        expectClose()
                    }
                    peer.accept(pairing = false) {
                        read("fleet.list")
                        reply("[$running]")
                        read("tasks.list")
                        reply("[{$TEST_SUMMARY}]")
                        read("ping")
                        reply()
                        // The question waits for as long as the PC says it is in use.
                        for (inUse in listOf("{\"inUse\":true}", "{}")) {
                            read("fleet.list")
                            reply("[$question]")
                            read("tasks.list")
                            reply("[{$TEST_SUMMARY}]")
                            read("ping")
                            answers.incrementAndGet()
                            reply(inUse)
                        }
                        expectClose()
                    }
                }
                val paired = DeskController(this, vault)
                paired.load()
                until { !paired.busy }
                paired.connect(peer.offer, peer.target.address)
                until { !paired.busy && paired.info != null }
                paired.disconnect()

                // There is no activity or panel during this watch.
                val alert = CompletableDeferred<DesktopAlert>()
                val watch = async {
                    watchDesktopAlerts(
                        read = { emit -> readDesktopAlertSnapshots(vault, {}, emit, pollMs = 100) },
                        status = {},
                        changes = { _, update -> update.alerts.forEach { alert.complete(it) } }
                    )
                }
                val posted = alert.await()
                assertEquals(AlertKind.QUESTION, posted.kind)
                assertEquals("Posted only after the PC was left", 2, answers.get())
                assertEquals(DesktopTaskKey(AlertArea.FLEET, "run-1"), posted.key)
                watch.cancelAndJoin()
                host.await()
            }
        }
    }

    @Test fun notificationNavigationOpensOnlyExistingTasksAndDoesNotSendAnyAction() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val vault = TestStorage()
                val fleetId = "run-1"
                val currentQuestion = """{"id":"run-1","title":"Review field notes","status":"needs-attention","turns":1,"maxTurns":4,"healthNote":"","question":"Which folder?"}"""
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("tasks.list")
                        reply("[]")
                        expectClose()
                    }
                    peer.accept(pairing = false) {
                        read("tasks.list")
                        reply("[]")
                        read("fleet.list")
                        reply("[$currentQuestion]")
                        expectClose()
                    }
                    peer.accept(pairing = false) {
                        read("tasks.list")
                        reply("[{$TEST_SUMMARY}]")
                        // An absent task ID must not even reach task.get.
                        expectClose()
                    }
                    peer.accept(pairing = false) {
                        read("tasks.list")
                        reply("[{$TEST_SUMMARY}]")
                        assertEquals("t1", read("task.get").string("task"))
                        reply(TEST_TASK)
                        expectClose()
                    }
                }
                val first = DeskController(this, vault)
                first.load()
                until { !first.busy }
                first.connect(peer.offer, peer.target.address)
                until { !first.busy && first.info != null }
                first.disconnect()
                val pairing = requireNotNull(vault.load()).use { it.alertPairingId() }

                val fleet = DeskController(this, vault, initialAlert = DesktopAlertTarget(AlertArea.FLEET, fleetId, pairing))
                fleet.load()
                until { !fleet.busy }
                fleet.connect()
                until { !fleet.busy && fleet.alertFocus != null }
                assertTrue(fleet.showingFleet)
                assertTrue(fleet.fleetItems.single().answerable)
                assertEquals(fleetId, fleet.alertFocus)
                fleet.disconnect()

                val removed = DeskController(this, vault,
                    initialAlert = DesktopAlertTarget(AlertArea.PROJECT, "removed", pairing))
                removed.load()
                until { !removed.busy }
                removed.connect()
                until { !removed.busy && removed.problem != null }
                assertNull(removed.task)
                assertTrue(removed.problem!!.contains("no longer shared"))
                removed.disconnect()

                val project = DeskController(this, vault, initialAlert = DesktopAlertTarget(AlertArea.PROJECT, "t1", pairing))
                project.load()
                until { !project.busy }
                project.connect()
                until { project.task != null && !project.busy }
                assertEquals("t1", project.task!!.summary.id)
                assertTrue(project.draft.isEmpty())
                project.disconnect()

                val obsolete = DeskController(this, vault,
                    initialAlert = DesktopAlertTarget(AlertArea.PROJECT, "t1", alertDigest("different pairing")))
                obsolete.load()
                until { !obsolete.busy }
                obsolete.connect()
                until { !obsolete.busy && obsolete.problem != null }
                assertNull(obsolete.info)
                assertTrue(obsolete.problem!!.contains("different pairing"))
                obsolete.disconnect()
                host.await()
            }
        }
    }

    private val running = """{"id":"run-1","title":"Review notes","status":"running","turns":1,"maxTurns":12,"healthNote":"On track","updated":1}"""
    private val revision = "e912d538-af81-44a0-8bb5-5d29df810c47"
    private val question = """{"id":"run-1","title":"Review notes","status":"needs-attention","turns":2,"maxTurns":12,"healthNote":"","question":"Which week?","updated":2,"questionRevision":"$revision"}"""

    @Test fun startsWatchesAnswersAndStopsFleetThenResumesTheListWithoutReplaying() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 50L) { }
                val restored = CompletableDeferred<Unit>()
                val stopped = running.replace("running", "stopped")
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("tasks.list")
                        reply("[]")
                        read("fleet.list")
                        reply("[]")
                        idleFleet = "[]"
                        val start = read("fleet.start")
                        assertEquals(setOf("type", "id", "goal", "provider", "model"), start.keys)
                        assertEquals("Review notes", start.string("goal"))
                        assertEquals("ollama", start.string("provider"))
                        reply(running)
                        read("fleet.list")
                        reply("[$running]")
                        // Only the idle snapshot read can discover the pending question.
                        read("fleet.list")
                        reply("[$question]")
                        idleFleet = "[$question]"
                        val answer = read("fleet.answer")
                        assertEquals(setOf("type", "id", "task", "text", "questionRevision"), answer.keys)
                        assertEquals(revision, answer.string("questionRevision"))
                        assertEquals("run-1", answer.string("task"))
                        assertEquals("Next week", answer.string("text"))
                        reply()
                        read("fleet.list")
                        reply("[$running]")
                        idleFleet = "[$running]"
                        val stop = read("fleet.control")
                        assertEquals("run-1", stop.string("task"))
                        assertEquals("stop", stop.string("action"))
                        reply()
                        read("fleet.list")
                        // Lose only the post-stop snapshot. The acknowledged stop is not repeated.
                    }
                    peer.accept(pairing = false) {
                        read("tasks.list")
                        reply("[]")
                        read("fleet.list")
                        reply("[$stopped]")
                        idleFleet = "[$stopped]"
                        restored.complete(Unit)
                        read("tasks.list")
                        reply("[]")
                        expectClose()
                    }
                }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                until { !controller.busy && controller.info != null }
                controller.showFleet(true)
                until { !controller.busy && controller.showingFleet }
                var started = false
                controller.startFleet("Review notes", "sample", "ollama") { started = true }
                until { started && !controller.busy && controller.fleetItems.singleOrNull()?.answerable == true }
                val item = controller.fleetItems.single()
                assertEquals("Which week?", item.question)
                // No Fleet approval action exists in the phone protocol.
                controller.changeFleet(item, "approve")
                var sent = false
                controller.answerFleet(item, "Next week") { sent = true }
                until { sent && !controller.busy && controller.fleetItems.singleOrNull()?.status == "running" }
                controller.changeFleet(controller.fleetItems.single(), "stop")
                restored.await()
                until { !controller.busy && controller.fleetItems.singleOrNull()?.status == "stopped" }
                assertTrue(controller.showingFleet)
                assertNull(controller.problem)
                controller.showFleet(false)
                until { !controller.busy && !controller.showingFleet }
                controller.disconnect()
                host.await()
            }
        }
    }

    private val page = "https://example.com/news"
    private val waiting = """{"id":"request","title":"Bulletin","status":"needs-attention","turns":0,"maxTurns":12,"healthNote":"Waiting for page review on the PC."}"""

    private fun DeskEndpoint.openPageList() {
        read("tasks.list")
        reply("[]")
        read("fleet.list")
        reply("[]")
    }

    @Test fun pageProposalIsSeparateFromTextAndFoldersAndOnlyWaitsForLocalReview() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                val host = async(Dispatchers.IO) {
                    peer.accept(fleetReadPage = true) {
                        openPageList()
                        val start = read("fleet.start")
                        assertEquals(setOf("id", "type", "goal", "model", "provider", "readPage"), start.keys)
                        assertEquals(page, start.string("readPage"))
                        assertEquals("Bulletin", start.string("goal"))
                        assertEquals("local", start.string("model"))
                        assertEquals("ollama", start.string("provider"))
                        reply(waiting)
                        read("fleet.list")
                        reply("[$waiting]")
                        val stop = read("fleet.control")
                        assertEquals("stop", stop.string("action"))
                        reply()
                        read("fleet.list")
                        reply("[]")
                        expectClose()
                    }
                }
                controller.openFleet(peer)
                controller.reviewFleetPage()
                val old = requireNotNull(controller.fleetPageReview)
                old.edit(page)
                controller.useTextFleet()
                controller.reviewFleetPage()
                val review = requireNotNull(controller.fleetPageReview)
                review.edit(page)
                controller.startPageFleet(old, page, "Goal", "local", "ollama") { error("Old page") }
                controller.startPageFleet(review, page + "2", "Goal", "local", "ollama") { error("Unseen page") }
                controller.startPageFleet(review, page, "Goal", "local", "any") { error("Wrong provider") }
                controller.startFleet("Goal", "local", "ollama") { error("Text fallback") }
                controller.reviewFleetFolders()
                assertNull(controller.fleetFolderReview)
                assertFalse(controller.busy)
                val ids = mutableListOf<String>()
                repeat(2) { controller.startPageFleet(review, page, " Bulletin ", " local ", "ollama") { ids.add(it) } }
                until { !controller.busy }
                assertEquals(listOf("request"), ids)
                assertNull(controller.fleetPageReview)
                val item = controller.fleetItems.single()
                assertEquals("Review on PC", item.statusLabel)
                assertEquals(listOf("stop"), item.actions)
                controller.answerFleet(item, "Continue") { error("No phone decision") }
                controller.changeFleet(item, "resume")
                assertFalse(controller.busy)
                controller.changeFleet(item, "stop")
                until { !controller.busy }
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun pageRefusalOrUncertainReceiptNeverStartsAgainEvenAcrossAnOlderReconnect() = runBlocking {
        withTimeout(60_000) {
            for (outcome in listOf("denied", "unsupported", "malformed", "unexpected", "lost")) {
                DeskTestPeer().use { peer ->
                    val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L) { }
                    val host = async(Dispatchers.IO) {
                        peer.accept(fleetReadPage = true) {
                            openPageList()
                            assertEquals(page, read("fleet.start").string("readPage"))
                            when (outcome) {
                                "lost" -> return@accept
                                "malformed" -> reply("null")
                                "unexpected" -> reply(running)
                                else -> deny(outcome)
                            }
                            read("fleet.list")
                            reply("[]")
                            expectClose()
                        }
                        if (outcome == "lost") peer.accept(pairing = false) {
                            openPageList()
                            expectClose()
                        }
                    }
                    controller.openFleet(peer)
                    controller.reviewFleetPage()
                    val review = requireNotNull(controller.fleetPageReview)
                    review.edit(page)
                    controller.startPageFleet(review, page, "Bulletin", "local", "ollama") { error("Unconfirmed") }
                    until { !controller.busy && controller.showingFleet }
                    val reason = requireNotNull(controller.problem)
                    assertFalse(reason.contains("Synthetic"))
                    when (outcome) {
                        "lost" -> {
                            assertTrue(reason.contains("Check"))
                            controller.reviewFleetPage()
                            assertNull(controller.fleetPageReview)
                        }
                        "unsupported" -> assertTrue(reason.contains("Update"))
                        "denied" -> assertTrue(reason.contains("Settings"))
                        else -> assertTrue(reason.contains("Check Fleet"))
                    }
                    assertTrue(controller.fleetPageReview?.address.isNullOrEmpty())
                    controller.startPageFleet(review, page, "Bulletin", "local", "ollama") { error("Stale") }
                    assertFalse(controller.busy)
                    controller.disconnect()
                    host.await()
                }
            }
        }
    }

    private val shared = """[{"id":"f1","name":"Observatory","fleet":true}]"""

    private suspend fun DeskController.openFleet(peer: DeskTestPeer) {
        load()
        until { !busy }
        connect(peer.offer, peer.target.address)
        until { !busy && info != null }
        showFleet(true)
        until { !busy && showingFleet }
    }

    private fun DeskEndpoint.openFleet() {
        read("tasks.list")
        reply("[]")
        read("fleet.list")
        reply("[]")
        read("folders.list")
        reply(shared)
    }

    private suspend fun DeskController.reviewFolder(): DeskFolder {
        reviewFleetFolders()
        until { !busy }
        val review = requireNotNull(fleetFolderReview)
        assertNull(review.selected)
        return review.choices.single().also(review::choose)
    }

    @Test fun sharedStartRequiresAnExplicitCurrentChoiceAndNeverAddsPermissions() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        openFleet()
                        read("folders.list")
                        reply(shared)
                        read("folders.list")
                        reply(shared)
                        val request = read("fleet.startShared")
                        assertEquals(setOf("id", "type", "goal", "model", "provider", "folder", "folderName"), request.keys)
                        assertEquals("f1", request.string("folder"))
                        assertEquals("Observatory", request.string("folderName"))
                        assertEquals("Review notes", request.string("goal"))
                        assertEquals("sample", request.string("model"))
                        assertEquals("ollama", request.string("provider"))
                        reply(running)
                        read("fleet.list")
                        reply("[$running]")
                        expectClose()
                    }
                }
                controller.openFleet(peer)
                assertNull(controller.fleetFolderReview)
                val obsolete = controller.reviewFolder()
                controller.reviewFleetFolders()
                until { !controller.busy }
                val latest = requireNotNull(controller.fleetFolderReview)
                val current = latest.choices.single()
                latest.choose(obsolete)
                assertNull(latest.selected)
                controller.startSharedFleet(current, "Review", "sample", "ollama") { error("No explicit choice") }
                assertFalse(controller.busy)
                latest.choose(current)
                var starts = 0
                controller.startFleet("Review", "sample", "ollama") { error("Silent fallback") }
                controller.startSharedFleet(obsolete, "Review", "sample", "ollama") { error("Older review") }
                controller.startSharedFleet(current.copy(), "Review", "sample", "ollama") { error("Unseen choice") }
                assertFalse(controller.busy)
                repeat(2) {
                    controller.startSharedFleet(current, " Review notes ", "sample", "ollama") { starts++ }
                }
                until { !controller.busy }
                assertEquals(1, starts)
                assertNull(controller.fleetFolderReview)
                assertEquals("run-1", controller.fleetItems.single().id)
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun cappedTextStartUsesASeparateVerbAndDoesNotRetryOnAnOlderPc() = runBlocking {
        withTimeout(60_000) {
            for (supported in listOf(true, false)) {
                DeskTestPeer().use { peer ->
                    val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                    val host = async(Dispatchers.IO) {
                        peer.accept {
                            openPageList()
                            val request = read("fleet.startCappedText")
                            assertEquals(setOf("type", "id", "goal", "model", "provider", "spendCapUsd"), request.keys)
                            assertEquals("Review notes", request.string("goal"))
                            assertEquals("fixture", request.string("model"))
                            assertEquals("openrouter", request.string("provider"))
                            assertEquals("2.5", request["spendCapUsd"].toString())
                            if (supported) {
                                reply(running)
                                read("fleet.list")
                                reply("[$running]")
                            } else deny("unsupported")
                            expectClose() // No retry as fleet.start on either path.
                        }
                    }
                    controller.openFleet(peer)
                    for (bad in listOf(0.0, -2.0, 0.001, 1000.01, Double.NaN, Double.POSITIVE_INFINITY)) {
                        controller.startFleet("Review notes", "fixture", "openrouter", bad) { error("Invalid cap") }
                        assertFalse(controller.busy)
                    }
                    var receipts = 0
                    controller.startFleet(" Review notes ", "fixture", "openrouter", 2.5) { receipts++ }
                    until { !controller.busy }
                    assertEquals(if (supported) 1 else 0, receipts)
                    if (supported) assertEquals("run-1", controller.fleetItems.single().id)
                    else {
                        assertEquals(UPDATE_FLEET_SPEND, controller.problem)
                        assertTrue(controller.fleetItems.isEmpty())
                    }
                    controller.disconnect()
                    host.await()
                }
            }
        }
    }

    @Test fun sharedStartSendsTheSpendingCapOnlyWhenSet() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        openFleet()
                        read("folders.list")
                        reply(shared)
                        val request = read("fleet.startShared")
                        assertEquals(setOf("id", "type", "goal", "model", "provider", "folder", "folderName", "spendCapUsd"), request.keys)
                        assertEquals("2.5", request["spendCapUsd"].toString())
                        reply(running)
                        read("fleet.list")
                        reply("[$running]")
                        expectClose()
                    }
                }
                controller.openFleet(peer)
                val folder = controller.reviewFolder()
                controller.startSharedFleet(folder, "Review", "sample", "openai", spendCapUsd = 5_000.0) { error("Out of range") }
                assertFalse(controller.busy)
                var starts = 0
                controller.startSharedFleet(folder, "Review", "sample", "openai", spendCapUsd = 2.5) { starts++ }
                until { !controller.busy }
                assertEquals(1, starts)
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun changedRevokedOrLegacyFolderNeverSendsAStart() = runBlocking {
        withTimeout(60_000) {
            for (changed in listOf("[]", TEST_FOLDERS, shared.replace("Observatory", "Archive"), shared.replace("f1", "f2"))) {
                DeskTestPeer().use { peer ->
                    val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                    val host = async(Dispatchers.IO) {
                        peer.accept {
                            openFleet()
                            read("folders.list")
                            reply(changed)
                            expectClose()
                        }
                    }
                    controller.openFleet(peer)
                    val folder = controller.reviewFolder()
                    controller.startSharedFleet(folder, "Review", "sample", "any") { error("Changed choice") }
                    until { !controller.busy }
                    assertTrue(controller.problem.orEmpty().contains("folder changed"))
                    assertFalse(folder in requireNotNull(controller.fleetFolderReview).choices)
                    controller.disconnect()
                    host.await()
                }
            }
        }
    }

    @Test fun forgettingThePairDuringTheFinalFolderCheckStopsTheStart() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val vault = TestStorage()
                val controller = DeskController(this, vault, fleetRefreshMs = 60_000L)
                val checking = CompletableDeferred<Unit>()
                val respond = CountDownLatch(1)
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        openFleet()
                        read("folders.list")
                        checking.complete(Unit)
                        check(respond.await(60, TimeUnit.SECONDS))
                        reply(shared)
                        expectClose()
                    }
                }
                controller.openFleet(peer)
                val folder = controller.reviewFolder()
                controller.startSharedFleet(folder, "Review", "sample", "ollama") { error("Stale pairing") }
                checking.await()
                vault.forget()
                respond.countDown()
                until { !controller.busy && controller.info == null }
                assertTrue(controller.problem.orEmpty().contains("pairing changed"))
                assertNull(controller.fleetFolderReview)
                host.await()
            }
        }
    }

    @Test fun aRefusalOrLostReceiptRetiresTheReviewWithoutAnAutomaticTextTask() = runBlocking {
        withTimeout(60_000) {
            for (code in listOf("unsupported", "denied", "failed", "missing", "disconnect")) {
                DeskTestPeer().use { peer ->
                    val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L) { }
                    val host = async(Dispatchers.IO) {
                        peer.accept {
                            openFleet()
                            read("folders.list")
                            reply(shared)
                            read("fleet.startShared")
                            when (code) {
                                "disconnect" -> return@accept
                                "failed", "missing" -> {
                                    if (code == "failed") deny(code) else reply("null")
                                    read("fleet.list")
                                    reply("[$running]")
                                }
                                else -> {
                                    deny(code)
                                    read("fleet.list")
                                    reply("[]")
                                }
                            }
                            expectClose()
                        }
                        if (code == "disconnect") peer.accept(pairing = false) {
                            read("tasks.list")
                            reply("[]")
                            read("fleet.list")
                            reply("[$running]")
                            expectClose()
                        }
                    }
                    controller.openFleet(peer)
                    val folder = controller.reviewFolder()
                    controller.startSharedFleet(folder, "Review", "sample", "any") { error("Unconfirmed") }
                    until { !controller.busy && controller.showingFleet }
                    val message = requireNotNull(controller.problem)
                    when (code) {
                        "unsupported" -> assertTrue(message.contains("update Orbit Desktop"))
                        "denied" -> assertTrue(message.contains("share it again"))
                        else -> {
                            assertTrue(message.contains("Check"))
                            assertEquals("run-1", controller.fleetItems.single().id)
                        }
                    }
                    assertTrue(controller.fleetFolderReview?.choices.isNullOrEmpty())
                    controller.startSharedFleet(folder, "Review", "sample", "any") { error("Retried") }
                    assertFalse(controller.busy)
                    controller.disconnect()
                    host.await()
                }
            }
        }
    }

    @Test fun aDifferentQuestionOrRevisionNeedsAFreshAnswer() = runBlocking {
        withTimeout(60_000) {
            for (changed in listOf(
                question.replace("week?", "month?"),
                question.replace(revision, "e912d538-af81-44a0-8bb5-5d29df810c48"),
                question.replace(",\"questionRevision\":\"$revision\"", "")
            )) {
                DeskTestPeer().use { peer ->
                    val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                    val host = async(Dispatchers.IO) {
                        peer.accept {
                            read("tasks.list")
                            reply("[]")
                            read("fleet.list")
                            reply("[$question]")
                            read("fleet.list")
                            reply("[$changed]")
                            expectClose()
                        }
                    }
                    controller.load()
                    until { !controller.busy }
                    controller.connect(peer.offer, peer.target.address)
                    until { !controller.busy && controller.info != null }
                    controller.showFleet(true)
                    until { !controller.busy && controller.fleetItems.isNotEmpty() }
                    val previous = controller.fleetItems.single()
                    controller.answerFleet(previous, "Next week") { error("Old answer sent") }
                    until { !controller.busy && controller.problem != null }
                    assertTrue(controller.problem!!.contains("question changed"))
                    assertTrue(previous.prompt != controller.fleetItems.single().prompt)
                    controller.disconnect()
                    host.await()
                }
            }
        }
    }

    @Test fun aRefusedRevisionCannotBeRetriedOrReportedAsSentAndStopStillWorks() = runBlocking {
        withTimeout(60_000) {
            for (code in listOf("denied", "unsupported", "missing-receipt")) {
                DeskTestPeer().use { peer ->
                    val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                    val host = async(Dispatchers.IO) {
                        peer.accept {
                            read("tasks.list")
                            reply("[]")
                            read("fleet.list")
                            reply("[$question]")
                            read("fleet.list")
                            // A timestamp is not the identity of the question.
                            reply("[" + question.replace("updated\":2", "updated\":3") + "]")
                            val answer = read("fleet.answer")
                            assertEquals(revision, answer.string("questionRevision"))
                            if (code == "missing-receipt") reply("null") else deny(code)
                            assertEquals("stop", read("fleet.control").string("action"))
                            reply()
                            read("fleet.list")
                            reply("[]")
                            expectClose()
                        }
                    }
                    controller.load()
                    until { !controller.busy }
                    controller.connect(peer.offer, peer.target.address)
                    until { !controller.busy && controller.info != null }
                    controller.showFleet(true)
                    until { !controller.busy && controller.fleetItems.isNotEmpty() }
                    val shown = controller.fleetItems.single()
                    controller.answerFleet(shown, "Next week") { error("Unacknowledged answer") }
                    until { !controller.busy && controller.problem != null }
                    assertTrue(controller.problem!!.contains("PC"))
                    assertFalse(controller.problem!!.contains("Synthetic"))
                    val preview = controller.fleetItems.single()
                    assertEquals(shown.question, preview.question)
                    assertNull(preview.prompt)
                    controller.answerFleet(shown, "Again") { error("Refused answer replayed") }
                    controller.answerFleet(preview, "Again") { error("Preview submitted") }
                    assertFalse(controller.busy)
                    controller.changeFleet(preview, "stop")
                    until { !controller.busy && controller.fleetItems.isEmpty() }
                    controller.disconnect()
                    host.await()
                }
            }
        }
    }

    private val askId = "0b9f1f52-6d1b-4b6e-9a51-3d6a0f6f2c11"
    private val asking = """{"id":"run-1","title":"Tidy","status":"needs-attention","maxTurns":10,"turns":1,"healthNote":"","approval":{"id":"$askId",""" +
        """"step":{"id":"$askId","kind":"run_command","status":"pending","title":"npm test","command":"npm test","risks":["The agent runs this itself"]}}}"""

    private fun DeskEndpoint.openAsking() {
        read("tasks.list")
        reply("[]")
        read("fleet.list")
        reply("[$asking]")
    }

    private suspend fun DeskController.openAsking(peer: DeskTestPeer): FleetAsk {
        openFleet(peer)
        until { !busy && fleetItems.isNotEmpty() }
        return requireNotNull(fleetItems.single().ask)
    }

    @Test fun anAgentRequestIsApprovedOnceAfterASecondYes() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                val host = async(Dispatchers.IO) {
                    peer.accept(fleetDecide = true) {
                        openAsking()
                        read("fleet.list")
                        reply("[$asking]")
                        assertEquals("""{"task":"run-1","approval":"$askId","approve":true,"confirmRisk":true}""",
                            JsonObject(read("fleet.decide") - "id" - "type").toString())
                        reply()
                        read("fleet.list")
                        reply("[$running]")
                        expectClose()
                    }
                }
                val ask = controller.openAsking(peer)
                controller.decideFleet(ask, approve = true, confirmedRisk = false)
                assertFalse(controller.busy)
                repeat(2) { controller.decideFleet(ask, approve = true, confirmedRisk = true) }
                until { !controller.busy && controller.fleetItems.singleOrNull()?.status == "running" }
                assertNull(controller.problem)
                controller.decideFleet(ask, approve = true, confirmedRisk = true)
                assertFalse(controller.busy)
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun aRequestThatWasReplacedIsNeverAnswered() = runBlocking {
        withTimeout(60_000) {
            for (next in listOf(asking.replace(askId, askId.replace("0b9f", "1c2d")), asking.replace("npm test", "npm publish"), running)) {
                DeskTestPeer().use { peer ->
                    val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                    val host = async(Dispatchers.IO) {
                        peer.accept(fleetDecide = true) {
                            openAsking()
                            read("fleet.list")
                            reply("[$next]")
                            expectClose()
                        }
                    }
                    val ask = controller.openAsking(peer)
                    controller.decideFleet(ask, approve = true, confirmedRisk = true)
                    until { !controller.busy && controller.problem != null }
                    assertEquals(FLEET_ASK_CHANGED, controller.problem)
                    controller.disconnect()
                    host.await()
                }
            }
        }
    }

    @Test fun aRefusedAgentAnswerIsNotSentAgain() = runBlocking {
        withTimeout(60_000) {
            for ((code, problem) in listOf("denied" to FLEET_ASK_CHANGED, "unsupported" to FLEET_ASK_OLD, "missing-receipt" to FLEET_ASK_UNCONFIRMED)) {
                DeskTestPeer().use { peer ->
                    val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                    val host = async(Dispatchers.IO) {
                        peer.accept(fleetDecide = true) {
                            openAsking()
                            read("fleet.list")
                            reply("[$asking]")
                            assertEquals("""{"task":"run-1","approval":"$askId","approve":false}""",
                                JsonObject(read("fleet.decide") - "id" - "type").toString())
                            if (code == "missing-receipt") reply("null") else deny(code)
                            expectClose()
                        }
                    }
                    val ask = controller.openAsking(peer)
                    controller.decideFleet(ask, approve = false, confirmedRisk = false)
                    until { !controller.busy && controller.problem != null }
                    assertTrue(controller.problem!!.startsWith(problem))
                    assertNull(controller.fleetItems.single().ask)
                    controller.decideFleet(ask, approve = false, confirmedRisk = false)
                    assertFalse(controller.busy)
                    controller.disconnect()
                    host.await()
                }
            }
        }
    }

    @Test fun losingAnAgentReceiptNeverSendsTheAnswerTwice() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L) { }
                val restored = CompletableDeferred<Unit>()
                val host = async(Dispatchers.IO) {
                    peer.accept(fleetDecide = true) {
                        openAsking()
                        read("fleet.list")
                        reply("[$asking]")
                        read("fleet.decide")
                        // The phone cannot know whether the PC received this answer.
                    }
                    peer.accept(pairing = false, fleetDecide = true) {
                        openAsking()
                        restored.complete(Unit)
                        expectClose()
                    }
                }
                val ask = controller.openAsking(peer)
                controller.decideFleet(ask, approve = true, confirmedRisk = true)
                restored.await()
                until { !controller.busy && controller.fleetItems.isNotEmpty() }
                assertTrue(controller.problem!!.contains("before sending again"))
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun anOlderPcIsNeverSentAnAgentAnswer() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                val host = async(Dispatchers.IO) { peer.accept { openAsking(); expectClose() } }
                val ask = controller.openAsking(peer)
                controller.decideFleet(ask, approve = true, confirmedRisk = true)
                assertFalse(controller.busy)
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun stopQueuedWhileRefreshingIsCheckedAgainstTheNewSnapshot() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 50L)
                val reading = CompletableDeferred<Unit>()
                val release = CountDownLatch(1)
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("tasks.list")
                        reply("[]")
                        read("fleet.list")
                        reply("[$running]")
                        read("fleet.list")
                        reading.complete(Unit)
                        check(release.await(60, TimeUnit.SECONDS))
                        reply("[" + running.replace("running", "done") + "]")
                        expectClose()
                    }
                }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                until { !controller.busy && controller.info != null }
                controller.showFleet(true)
                reading.await()
                assertFalse(controller.busy)
                controller.changeFleet(controller.fleetItems.single(), "stop")
                assertTrue(controller.busy)
                release.countDown()
                until { !controller.busy }
                assertEquals("done", controller.fleetItems.single().status)
                assertTrue(controller.problem!!.contains("task changed"))
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun anIdleRefreshLosesAccessWithoutLeavingStaleControls() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 50L)
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("tasks.list")
                        reply("[]")
                        read("fleet.list")
                        reply("[$running]")
                        read("fleet.list")
                        deny("fleet-disabled")
                        expectClose()
                    }
                }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                until { !controller.busy && controller.info != null }
                controller.showFleet(true)
                until { !controller.busy && controller.problem != null }
                assertTrue(controller.problem!!.contains("turn on fleet access"))
                assertTrue(controller.fleetItems.isEmpty())
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun losingAnAnswerReceiptNeverSendsTheDraftTwice() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L) { }
                val restored = CompletableDeferred<Unit>()
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("tasks.list")
                        reply("[]")
                        repeat(2) {
                            read("fleet.list")
                            reply("[$question]")
                        }
                        val response = read("fleet.answer")
                        assertEquals("Next week", response.string("text"))
                        assertEquals(revision, response.string("questionRevision"))
                        // The phone cannot know whether the PC received this answer.
                    }
                    peer.accept(pairing = false) {
                        read("tasks.list")
                        reply("[]")
                        read("fleet.list")
                        reply("[$question]")
                        restored.complete(Unit)
                        expectClose()
                    }
                }
                controller.load()
                until { !controller.busy }
                controller.connect(peer.offer, peer.target.address)
                until { !controller.busy && controller.info != null }
                controller.showFleet(true)
                until { !controller.busy && controller.fleetItems.isNotEmpty() }
                val originalSession = controller.draftSession
                val item = controller.fleetItems.single()
                var acknowledged = false
                controller.answerFleet(item, "Next week") { acknowledged = true }
                restored.await()
                until { !controller.busy && controller.fleetItems.isNotEmpty() }
                assertFalse(acknowledged)
                assertTrue(originalSession !== controller.draftSession)
                assertEquals(item.prompt, controller.fleetItems.single().prompt)
                assertTrue(controller.problem!!.contains("before sending again"))
                controller.disconnect()
                host.await()
            }
        }
    }

    private suspend fun DeskController.openLead(peer: DeskTestPeer) {
        load()
        until { !busy }
        connect(peer.offer, peer.target.address)
        until { !busy && info != null }
        showFleet(true)
        until { !busy && showingFleet }
    }

    private fun DeskEndpoint.openLeadList(run: String = LEAD_REPLY) {
        read("tasks.list")
        reply("[]")
        leadList(run)
    }

    private fun DeskEndpoint.leadList(run: String) {
        read("fleet.list")
        reply("[]")
        val picks = if ("\"models\"" in run) setOf("picks") else emptySet()
        assertEquals(setOf("type", "id") + picks, read("fleet.lead.get").keys)
        reply(run)
    }

    @Test fun aPlanAlertOpensTheSameRunAndSendsNoDecision() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val vault = TestStorage()
                val host = async(Dispatchers.IO) {
                    peer.accept(fleetLead = true) { read("tasks.list"); reply("[]"); expectClose() }
                    // The watch reads the run with the other lists.
                    peer.accept(pairing = false, fleetLead = true) {
                        for (phase in listOf("planning", "plan-review")) {
                            leadList(LEAD_REPLY.replace("plan-review", phase))
                            read("tasks.list")
                            reply("[]")
                            read("ping")
                            reply()
                        }
                        expectClose()
                    }
                    peer.accept(pairing = false, fleetLead = true) { openLeadList(); expectClose() }
                    peer.accept(pairing = false, fleetLead = true) { openLeadList("""{}"""); expectClose() }
                }
                val first = DeskController(this, vault)
                first.load()
                until { !first.busy }
                first.connect(peer.offer, peer.target.address)
                until { !first.busy && first.info != null }
                first.disconnect()
                val pairing = requireNotNull(vault.load()).use { it.alertPairingId() }

                val alert = CompletableDeferred<DesktopAlert>()
                val watch = async {
                    watchDesktopAlerts(
                        read = { emit -> readDesktopAlertSnapshots(vault, {}, emit, pollMs = 100) },
                        status = {},
                        changes = { _, update -> update.alerts.forEach { alert.complete(it) } }
                    )
                }
                assertEquals(DesktopAlert(DesktopTaskKey(AlertArea.LEAD, "run-1"), AlertKind.PLAN, "Add a receipt column"), alert.await())
                watch.cancelAndJoin()

                val target = DesktopAlertTarget(AlertArea.LEAD, "run-1", pairing)
                val opened = DeskController(this, vault, fleetRefreshMs = 60_000L, initialAlert = target)
                opened.load()
                until { !opened.busy }
                opened.connect()
                until { !opened.busy && opened.alertFocus != null }
                assertTrue(opened.showingFleet)
                assertEquals("plan-1", opened.lead?.revision)
                opened.disconnect()

                val gone = DeskController(this, vault, fleetRefreshMs = 60_000L, initialAlert = target)
                gone.load()
                until { !gone.busy }
                gone.connect()
                until { !gone.busy && gone.problem != null }
                assertEquals(LEAD_GONE, gone.problem)
                gone.disconnect()
                host.await()
            }
        }
    }

    @Test fun approvesExactlyTheLeadPlanOnScreenAndOnlyOnce() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                val host = async(Dispatchers.IO) {
                    peer.accept(fleetLead = true) {
                        openLeadList()
                        val approve = read("fleet.lead.act")
                        assertEquals(setOf("type", "id", "run", "action", "revision"), approve.keys)
                        assertEquals(listOf("run-1", "approve", "plan-1"), listOf("run", "action", "revision").map(approve::string))
                        reply()
                        leadList(LEAD_REPLY.replace("plan-review", "running"))
                        val stop = read("fleet.lead.act")
                        assertEquals(setOf("type", "id", "run", "action"), stop.keys)
                        assertEquals("stop", stop.string("action"))
                        reply()
                        leadList(LEAD_REPLY.replace("plan-review", "stopped"))
                        expectClose()
                    }
                }
                controller.openLead(peer)
                val plan = checkNotNull(controller.lead)
                // A note belongs to a request for a new plan and never rides along with an approval.
                controller.actOnLead(plan, DeskLeadAction.Approve, "Smaller")
                controller.actOnLead(plan, DeskLeadAction.Stop)
                assertFalse(controller.busy)
                repeat(2) { controller.actOnLead(plan, DeskLeadAction.Approve) }
                until { !controller.busy && controller.lead?.phase == "running" }
                controller.actOnLead(plan, DeskLeadAction.Approve)
                until { !controller.busy }
                assertEquals(LEAD_CHANGED, controller.problem)
                controller.actOnLead(checkNotNull(controller.lead), DeskLeadAction.Stop)
                until { !controller.busy && controller.lead?.phase == "stopped" }
                assertNull(controller.problem)
                controller.disconnect()
                assertNull(controller.lead)
                host.await()
            }
        }
    }

    @Test fun changesATasksModelOnTheShownPlanThenApprovesWithTheChoicesOnScreen() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                val changed = LEAD_PICKS_REPLY.replace("plan-1", "plan-2").replace("\"model\":1", "\"model\":0")
                val asking = changed.replace("plan-review", "running").replaceFirst("\"state\":\"waiting\"", "\"state\":\"asking\",\"raise\":1")
                val host = async(Dispatchers.IO) {
                    peer.accept(fleetLead = true, leadPicks = true) {
                        openLeadList(LEAD_PICKS_REPLY)
                        val assign = read("fleet.lead.act")
                        assertEquals("""{"run":"run-1","action":"assign","revision":"plan-1","task":1,"model":0}""",
                            JsonObject(assign - "id" - "type").toString())
                        reply()
                        leadList(changed)
                        val approve = read("fleet.lead.act")
                        assertEquals("""{"run":"run-1","action":"approve","revision":"plan-2","picks":true}""", JsonObject(approve - "id" - "type").toString())
                        reply()
                        leadList(asking)
                        val leave = read("fleet.lead.act")
                        assertEquals("""{"run":"run-1","action":"assign","task":1,"model":null}""", JsonObject(leave - "id" - "type").toString())
                        reply()
                        leadList(asking.replace("asking", "failed"))
                        expectClose()
                    }
                }
                controller.openLead(peer)
                val first = checkNotNull(controller.lead)
                controller.assignLeadModel(first, first.tasks[0], 2)
                controller.assignLeadModel(first, first.tasks[0], null)
                assertFalse(controller.busy)
                controller.assignLeadModel(first, first.tasks[0], 0)
                until { !controller.busy && controller.lead?.revision == "plan-2" }
                controller.actOnLead(checkNotNull(controller.lead), DeskLeadAction.Approve)
                until { !controller.busy && controller.lead?.phase == "running" }
                val run = checkNotNull(controller.lead)
                controller.assignLeadModel(run, run.tasks[0], null)
                until { !controller.busy && controller.lead?.tasks?.first()?.state == "failed" }
                assertNull(controller.problem)
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun aCappedTaskContinuesWithTheAmountsOnScreenOrTakesAnotherChoice() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                val running = LEAD_PICKS_REPLY.replace("plan-review", "running")
                fun capped(raise: String) = running.replaceFirst("\"state\":\"waiting\"",
                    "\"state\":\"capped\",\"capped\":{\"spentMicros\":90000,\"capMicros\":100000$raise}")
                val replies = listOf(capped(""","raise":{"addMicros":100000,"runCapMicros":2500000}"""), capped(""","raise":{"addMicros":200000}"""),
                    capped(""), capped(""), running)
                val sent = listOf("""{"run":"run-1","action":"raise","task":1,"addMicros":100000,"runCapMicros":2500000}""",
                    """{"run":"run-1","action":"raise","task":1,"addMicros":200000}""",
                    """{"run":"run-1","action":"assign","task":1,"model":0}""", """{"run":"run-1","action":"assign","task":1,"model":null}""")
                val host = async(Dispatchers.IO) {
                    peer.accept(fleetLead = true, leadPicks = true) {
                        openLeadList(replies[0])
                        sent.forEachIndexed { index, expected ->
                            assertEquals(expected, JsonObject(read("fleet.lead.act") - "id" - "type").toString())
                            reply()
                            leadList(replies[index + 1])
                        }
                        expectClose()
                    }
                }
                controller.openLead(peer)
                val first = checkNotNull(controller.lead)
                // Only the amounts that were shown can be sent.
                controller.raiseLeadCap(first, first.tasks[0], DeskLeadRaise(100_000))
                assertFalse(controller.busy)
                controller.raiseLeadCap(first, first.tasks[0], DeskLeadRaise(100_000, 2_500_000))
                until { !controller.busy && controller.lead?.tasks?.first()?.capped?.raise == DeskLeadRaise(200_000) }
                val second = checkNotNull(controller.lead)
                controller.raiseLeadCap(second, second.tasks[0], DeskLeadRaise(200_000))
                until { !controller.busy && controller.lead?.tasks?.first()?.capped?.raise == null }
                val third = checkNotNull(controller.lead)
                controller.raiseLeadCap(third, third.tasks[0], DeskLeadRaise(200_000))
                assertFalse(controller.busy)
                controller.assignLeadModel(third, third.tasks[0], 0)
                until { !controller.busy }
                controller.assignLeadModel(third, third.tasks[0], null)
                until { !controller.busy && controller.lead?.tasks?.first()?.state == "waiting" }
                assertNull(controller.problem)
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun finishedWorkIsReviewedCommentedOnAndAppliedOnce() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                val done = LEAD_PICKS_REPLY.replace("plan-review", "ready").replace("\"full\":", "\"canReview\":true,\"full\":").replaceFirst("\"state\":\"waiting\"", "\"state\":\"done\"")
                fun changes(id: String) = """{"run":"run-1","review":"$id","expires":5,"branch":"main","from":"aaaaaaaaaaaa","to":"bbbbbbbbbbbb","moved":false,"tested":"passed",""" +
                    """"files":[{"path":"src/a.md","patch":"--- a/src/a.md\n+++ b/src/a.md\n@@ -1 +1 @@\n-one\n+two\n"}]}"""
                val host = async(Dispatchers.IO) {
                    peer.accept(fleetLead = true, leadPicks = true) {
                        fun act(expected: String) = assertEquals(expected, JsonObject(read("fleet.lead.act") - "id" - "type").toString())
                        fun open(id: String) {
                            assertEquals(setOf("type", "id", "run"), read("fleet.lead.review").keys)
                            reply(changes(id))
                        }
                        openLeadList(done)
                        open("review-1")
                        act("""{"run":"run-1","action":"send-back","file":"src/a.md","line":1,"note":"Say three"}""")
                        reply()
                        leadList(done.replace("\"canReview\":true,", "").replace("\"ready\"", "\"running\""))
                        leadList(done)
                        open("review-2")
                        act("""{"run":"run-1","action":"send-back","task":1,"note":"Again","output":true}""")
                        deny()
                        leadList(done)
                        act("""{"run":"run-1","action":"apply","review":"review-2"}""")
                        deny()
                        leadList(done)
                        open("review-3")
                        act("""{"run":"run-1","action":"apply","review":"review-3"}""")
                        reply()
                        leadList(done.replace("\"canReview\":true,", "").replace("\"ready\"", "\"applied\""))
                        expectClose()
                    }
                }
                controller.openLead(peer)
                suspend fun open(id: String): DeskLeadReview {
                    controller.openLeadReview(checkNotNull(controller.lead))
                    until { !controller.busy }
                    return checkNotNull(controller.leadReview).also { assertEquals(id, it.review) }
                }
                val first = open("review-1")
                controller.commentLead(first, "src/other.md", 1, "Say three")
                controller.commentLead(first, "src/a.md", 1, " ")
                assertFalse(controller.busy)
                controller.commentLead(first, "src/a.md", 1, " Say three ")
                until { !controller.busy }
                // The work changes now, so the old review is gone and can't be approved.
                assertNull(controller.leadReview)
                assertEquals("running", controller.lead?.phase)
                controller.applyLead(first)
                assertFalse(controller.busy)
                controller.refresh()
                until { !controller.busy }

                val second = open("review-2")
                controller.sendBackLead(second, checkNotNull(controller.lead).tasks[0], "Again", true)
                until { !controller.busy }
                // A refused request keeps the review open with the reason.
                assertEquals(LEAD_DENIED, controller.problem)
                assertTrue(controller.leadReview === second)
                repeat(2) { controller.applyLead(second) }
                until { !controller.busy }
                assertEquals(LEAD_REVIEW_OLD, controller.problem)
                assertNull(controller.leadReview)

                val third = open("review-3")
                controller.applyLead(third)
                until { !controller.busy }
                assertNull(controller.problem)
                assertNull(controller.leadReview)
                assertEquals("applied", controller.lead?.phase)
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun guidesOpenWorkTriesAgainAndHasFilesRedone() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                val running = LEAD_PICKS_REPLY.replace("plan-review", "running")
                val firstDone = running.replaceFirst("\"state\":\"waiting\"", "\"state\":\"done\"")
                val failed = firstDone.replace("\"running\"", "\"failed\"").replace("\"state\":\"waiting\"", "\"state\":\"failed\"").replace("\"full\":", "\"canRetry\":true,\"full\":")
                val ready = running.replace("\"running\"", "\"ready\"").replace("\"state\":\"waiting\"", "\"state\":\"done\"").replace("\"full\":", "\"canReview\":true,\"full\":")
                val clash = ready.replace("\"full\":", "\"clash\":[\"src/a.md\"],\"full\":")
                val host = async(Dispatchers.IO) {
                    peer.accept(fleetLead = true, leadPicks = true, leadSteer = true) {
                        fun act(expected: String) = assertEquals(expected, JsonObject(read("fleet.lead.act") - "id" - "type").toString())
                        openLeadList(running)
                        act("""{"run":"run-1","action":"steer","note":"Keep it short"}""")
                        reply()
                        leadList(running)
                        act("""{"run":"run-1","action":"steer","task":2,"note":"Use CSV"}""")
                        reply()
                        leadList(firstDone)
                        leadList(failed)
                        act("""{"run":"run-1","action":"retry"}""")
                        deny()
                        leadList(failed)
                        act("""{"run":"run-1","action":"retry","note":"Smaller steps"}""")
                        reply()
                        leadList(ready)
                        read("fleet.lead.review")
                        deny()
                        leadList(clash)
                        act("""{"run":"run-1","action":"update"}""")
                        reply()
                        leadList(running)
                        expectClose()
                    }
                }
                controller.openLead(peer)
                var sent = 0
                fun run() = checkNotNull(controller.lead)
                controller.guideLead(run(), null, " ") { sent++ }
                controller.retryLead(run(), "") { sent++ }
                controller.updateLead(run())
                assertFalse(controller.busy)
                controller.guideLead(run(), null, " Keep it short ") { sent++ }
                until { !controller.busy }
                assertEquals(1, sent)
                val open = run()
                controller.guideLead(open, open.tasks[1], "Use CSV") { sent++ }
                until { !controller.busy && controller.lead?.tasks?.first()?.state == "done" }
                assertEquals(2, sent)
                // The first task finished meanwhile. Its note must not reach the other one.
                controller.guideLead(open, open.tasks[0], "Only the first") { sent++ }
                until { !controller.busy }
                assertEquals(LEAD_CHANGED, controller.problem)
                assertEquals(2, sent)
                controller.refresh()
                until { !controller.busy && controller.lead?.phase == "failed" }
                controller.retryLead(run(), "") { sent++ }
                until { !controller.busy }
                assertEquals(LEAD_RETRY_DENIED, controller.problem)
                controller.retryLead(run(), "Smaller steps") { sent++ }
                until { !controller.busy && controller.lead?.phase == "ready" }
                assertEquals(3, sent)
                controller.openLeadReview(run())
                until { !controller.busy && controller.lead?.clash?.isNotEmpty() == true }
                // The run names the files, so the refusal adds nothing.
                assertNull(controller.problem)
                assertNull(controller.leadReview)
                controller.updateLead(run())
                until { !controller.busy && controller.lead?.phase == "running" }
                assertNull(controller.problem)
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun aReplacedLeadPlanNeedsAFreshLookAndANewPlanCarriesTheNote() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                val second = LEAD_REPLY.replace("plan-1", "plan-2").replace("Write the column", "Write two columns")
                val host = async(Dispatchers.IO) {
                    peer.accept(fleetLead = true) {
                        openLeadList()
                        leadList(second)
                        val decline = read("fleet.lead.act")
                        assertEquals(setOf("type", "id", "run", "action", "revision", "note"), decline.keys)
                        assertEquals(listOf("decline", "plan-2", "One task only"), listOf("action", "revision", "note").map(decline::string))
                        deny()
                        leadList(second.replace("plan-review", "stopped"))
                        expectClose()
                    }
                }
                controller.openLead(peer)
                val first = checkNotNull(controller.lead)
                controller.refresh()
                until { !controller.busy && controller.lead?.revision == "plan-2" }
                controller.actOnLead(first, DeskLeadAction.Approve)
                until { !controller.busy }
                assertEquals(LEAD_CHANGED, controller.problem)
                var sent = false
                controller.actOnLead(checkNotNull(controller.lead), DeskLeadAction.Decline, " One task only ") { sent = true }
                until { !controller.busy && controller.problem == LEAD_DENIED }
                assertFalse(sent)
                assertEquals("stopped", controller.lead?.phase)
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun losingALeadReceiptNeverSendsTheApprovalAgain() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L) { }
                val host = async(Dispatchers.IO) {
                    peer.accept(fleetLead = true) {
                        openLeadList()
                        read("fleet.lead.act")
                        // Lose the receipt. The PC may have started the plan.
                    }
                    peer.accept(pairing = false, fleetLead = true) {
                        openLeadList()
                        expectClose()
                    }
                }
                controller.openLead(peer)
                controller.actOnLead(checkNotNull(controller.lead), DeskLeadAction.Approve)
                until { !controller.busy && controller.info != null && controller.showingFleet && controller.lead != null && controller.problem != null }
                assertTrue(controller.problem!!.contains("may have reached the PC"))
                assertEquals("plan-review", controller.lead?.phase)
                controller.disconnect()
                host.await()
            }
        }
    }

    @Test fun anOlderPcIsNeverAskedAboutTheLeadAndLosingFleetAccessHidesIt() = runBlocking {
        for (supported in listOf(false, true)) withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val controller = DeskController(this, TestStorage(), fleetRefreshMs = 60_000L)
                val host = async(Dispatchers.IO) {
                    peer.accept(fleetLead = supported) {
                        if (supported) openLeadList() else openPageList()
                        read("fleet.list")
                        deny("fleet-disabled")
                        expectClose()
                    }
                }
                controller.openLead(peer)
                assertEquals(supported, controller.lead != null)
                controller.refresh()
                until { !controller.busy && controller.problem != null }
                assertNull(controller.lead)
                controller.disconnect()
                host.await()
            }
        }
    }
}
