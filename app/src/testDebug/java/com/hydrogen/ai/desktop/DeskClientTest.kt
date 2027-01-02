package com.hydrogen.ai.desktop

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

private fun String.obj() = Json.parseToJsonElement(this).jsonObject

class DeskClientTest {
    private class Done : Exception()

    private val fleetRow = """{"id":"run-1","status":"running","title":"Review notes","turns":1,"maxTurns":12,"healthNote":"On track"}"""

    @Test fun rejectsAmbiguousOrOversizedFleetSnapshots() {
        val invalid = listOf("[$fleetRow,$fleetRow]", "[${fleetRow.replace("running", "unknown")}]",
            "[${fleetRow.replace("run-1", "../folder")}]", "[${fleetRow.replace("12", "201")}]")
        for (body in invalid) assertThrows(IllegalArgumentException::class.java) {
            Json.parseToJsonElement(body).fleetItems()
        }
    }

    @Test fun verifiesFingerprintAndRunsFleetInOneAuthenticatedSession() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val revision = "e912d538-af81-44a0-8bb5-5d29df810c47"
                val check = peer.target.fingerprint.takeLast(4)
                assertTrue(peer.offer.matchesFingerprint(check.lowercase()))
                assertFalse(peer.offer.matchesFingerprint(check.drop(1)))
                assertFalse(peer.offer.matchesFingerprint(if (check == "0000") "0001" else "0000"))
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        val create = read("fleet.start")
                        assertEquals(setOf("type", "id", "provider", "goal", "model"), create.keys)
                        assertEquals("Review notes", create.string("goal"))
                        reply(fleetRow)
                        read("fleet.list")
                        reply("[$fleetRow]")
                        for (action in listOf("pause", "resume", "stop")) {
                            val request = read("fleet.control")
                            assertEquals(action, request.string("action"))
                            assertEquals("run-1", request.string("task"))
                            reply()
                        }
                        val steer = read("fleet.steer")
                        assertEquals(setOf("type", "id", "task", "text"), steer.keys)
                        assertEquals("run-1", steer.string("task"))
                        assertEquals("Keep the public API as it is.", steer.string("text"))
                        reply()
                        read("fleet.steer")
                        deny()
                        read("fleet.steer")
                        deny("unsupported")
                        val answer = read("fleet.answer")
                        assertEquals(setOf("type", "id", "task", "text", "questionRevision"), answer.keys)
                        assertEquals(revision, answer.string("questionRevision"))
                        assertEquals("Use staging.", answer.string("text"))
                        reply()
                        read("fleet.answer")
                        deny()
                        expectClose()
                    }
                }
                DeskIdentity.create().use { identity ->
                    val client = DeskClient()
                    try {
                        client.run(peer.target, identity, peer.offer, {}) {
                            assertEquals("run-1", client.newFleetTask(" Review notes ", "local", "custom"))
                            val item = client.fleet().single()
                            client.controlFleet(item, "pause")
                            client.controlFleet(item.copy(status = "paused"), "resume")
                            client.controlFleet(item, "stop")
                            assertTrue(item.copy(status = "done").actions.isEmpty())
                            client.steerFleet(item, "  Keep the public API as it is.  ")
                            val denied = runCatching { client.steerFleet(item, "Go on") }.exceptionOrNull() as DeskRefusal
                            assertTrue(denied.reason.startsWith("Your PC can't take guidance"))
                            assertFalse(denied.reason.contains("Synthetic untrusted error"))
                            val older = runCatching { client.steerFleet(item, "Go on") }.exceptionOrNull() as DeskRefusal
                            assertEquals("Update Pagoda Desktop on your PC to send guidance from your phone.", older.reason)
                            for (ended in listOf("done", "stopped", "needs-attention")) {
                                assertFalse(item.copy(status = ended).steerable)
                                assertThrows(IllegalArgumentException::class.java) {
                                    runBlocking { client.steerFleet(item.copy(status = ended), "Go on") }
                                }
                            }
                            assertThrows(IllegalArgumentException::class.java) {
                                runBlocking { client.steerFleet(item, "x".repeat(FLEET_GUIDANCE_LIMIT + 1)) }
                            }
                            val preview = item.copy(status = "needs-attention", question = "Which database?")
                            val asking = preview.copy(questionRevision = revision)
                            assertThrows(IllegalArgumentException::class.java) { runBlocking { client.answerFleet(preview, "No") } }
                            assertThrows(IllegalArgumentException::class.java) { runBlocking { client.answerFleet(item, "Use staging.") } }
                            client.answerFleet(asking, " Use staging. ")
                            val late = runCatching { client.answerFleet(asking, "Prod") }.exceptionOrNull() as DeskRefusal
                            assertEquals("The PC didn’t accept this answer. Refresh the task or answer on your PC.", late.reason)
                            throw Done()
                        }
                    } catch (_: Done) { }
                }
                host.await()
            }
        }
    }

    @Test fun pairsStreamsSplitRepliesSendsTypedRequestsAndReconnectsWithoutProof() = runBlocking {
        withTimeout(60_000) {
            val text = "Moon 🌒".repeat(8000)
            val events = mutableListOf<JsonObject>()
            DeskTestPeer().use { peer ->
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("tasks.list")
                        reply("[{$TEST_SUMMARY}]")
                        val start = read("task.start")
                        check(start.string("folder") == "f1" && start.string("prompt") == text)
                        send("""{"type":"event","task":"t1","seq":1,"event":"text","message":"m1","delta":"$text"}""")
                        reply("""{"task":{$TEST_SUMMARY},"seq":0}""")
                        check(read("task.get").string("task") == "t1")
                        reply(TEST_TASK)
                        check(read("task.act").string("task") == "t1")
                        reply()
                        check(read("task.send").string("text") == "Continue")
                        deny()
                        check(read("task.stop").string("task") == "t1")
                        reply()
                        read("task.unsubscribe")
                        reply()
                        expectClose()
                    }
                    peer.accept(pairing = false) {
                        read("folders.list")
                        reply(TEST_FOLDERS)
                        expectClose()
                    }
                }
                DeskIdentity.create().use { identity ->
                    for (attempt in 0..1) {
                        val client = DeskClient()
                        try {
                            client.run(peer.target, identity, if (attempt == 0) peer.offer else null, events::add) { info ->
                                assertEquals("Studio PC", info.name)
                                assertEquals("f1", info.folders.single().id)
                                if (attempt == 0) {
                                    assertEquals("t1", client.tasks().single().id)
                                    val task = client.start("f1", text)
                                    assertEquals(text, events.single().string("delta"))
                                    val snapshot = client.get(task)
                                    assertTrue(snapshot.canAct)
                                    client.act(snapshot)
                                    try {
                                        client.send(task, "Continue")
                                        error("Expected refusal")
                                    } catch (e: DeskRefusal) {
                                        assertFalse(e.reason.contains("Synthetic untrusted error"))
                                    }
                                    client.stop(task)
                                    client.unsubscribe(task)
                                } else {
                                    assertEquals(info.folders, client.folders())
                                }
                                throw Done()
                            }
                        } catch (_: Done) { }
                    }
                }
                host.await()
            }
        }
    }

    @Test fun unknownPhoneRefusalAndMismatchedIdentitiesNeverReachReady() = runBlocking {
        withTimeout(60_000) {
            for (case in 0..2) {
                DeskTestPeer().use { peer ->
                    val host = async(Dispatchers.IO) {
                        peer.accept(
                            pairing = case != 0, refusal = if (case == 0) "not-paired" else null,
                            wrongId = case == 1, wrongHelloId = case == 2
                        )
                    }
                    DeskIdentity.create().use { identity ->
                        val failure = runCatching {
                            DeskClient().run(peer.target, identity, if (case == 0) null else peer.offer, {}) {
                                throw AssertionError("Unverified session")
                            }
                        }.exceptionOrNull()
                        assertTrue(if (case == 0) failure is DeskFailure else failure is IllegalArgumentException)
                    }
                    host.await()
                }
            }
        }
    }

    @Test fun aClosedSessionRejectsQueuedRequestsImmediately() = runBlocking {
        val client = DeskClient()
        client.close()
        client.close()
        val failure = runCatching { client.stop("t1") }.exceptionOrNull()
        assertTrue(failure is DeskFailure)
    }

    @Test fun aGoalWithAPictureGetsMoreTimeThanOneWithout() = runBlocking {
        withTimeout(60_000) {
            val offer = Json.parseToJsonElement(GOAL_OFFER_LOOK).goalOffer()
            for (picture in listOf(DeskGoalPicture(ByteArray(600_000) { it.toByte() }), null)) DeskTestPeer().use { peer ->
                val host = async(Dispatchers.IO) {
                    peer.accept(fleetLead = true, leadStart = true, leadPicture = true) {
                        val start = read("fleet.lead.start")
                        assertEquals(if (picture == null) null else 800_000, start["picture"]?.let { start.string("picture").length })
                        // Longer than an ordinary request may take.
                        Thread.sleep(2_500)
                        if (picture != null) reply("""{"run":"run-2"}""")
                        expectClose()
                    }
                }
                DeskIdentity.create().use { identity ->
                    val client = DeskClient(timeoutMs = 1_500, pictureMs = 15_000)
                    var result: Result<String>? = null
                    runCatching {
                        client.run(peer.target, identity, peer.offer, {}) {
                            result = runCatching { client.newGoal(DeskGoalStart(offer.projects.first(), "Fix it", 2.0, null, picture)) }
                            throw Done()
                        }
                    }
                    if (picture != null) assertEquals("run-2", result!!.getOrThrow())
                    else assertTrue(result!!.exceptionOrNull() is DeskFailure)
                }
                host.await()
            }
        }
    }

    @Test fun closingAPairedSessionReleasesAnOutstandingRequest() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val requested = kotlinx.coroutines.CompletableDeferred<Unit>()
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("task.start")
                        requested.complete(Unit)
                        expectClose()
                    }
                }
                DeskIdentity.create().use { identity ->
                    val client = DeskClient(timeoutMs = 30_000)
                    val ready = kotlinx.coroutines.CompletableDeferred<Unit>()
                    val session = launch {
                        runCatching { client.run(peer.target, identity, peer.offer, {}) { ready.complete(Unit) } }
                    }
                    ready.await()
                    val request = async { runCatching { client.start("f1", "Review this folder") } }
                    requested.await()
                    client.close()
                    val error = withTimeout(20_000) { request.await().exceptionOrNull() }
                    assertTrue(error is DeskFailure)
                    session.join()
                }
                host.await()
            }
        }
    }

    @Test fun cancelledWhileReadingClosesSocketAndNeverResends() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val requested = kotlinx.coroutines.CompletableDeferred<Unit>()
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("task.start")
                        requested.complete(Unit)
                        expectClose()
                    }
                }
                DeskIdentity.create().use { identity ->
                    val client = DeskClient()
                    val job = launch {
                        client.run(peer.target, identity, peer.offer, {}) { client.start("f1", "One request") }
                    }
                    requested.await()
                    withTimeout(10_000) { job.cancelAndJoin() }
                }
                host.await()
            }
        }
    }

    @Test fun missingOrMisdirectedRepliesCloseWithoutRetry() = runBlocking {
        withTimeout(60_000) {
            for (missing in listOf(true, false)) {
                DeskTestPeer().use { peer ->
                    val host = async(Dispatchers.IO) {
                        peer.accept {
                            read("task.stop")
                            if (!missing) reply("{}", 100)
                            expectClose()
                        }
                    }
                    DeskIdentity.create().use { identity ->
                        val client = DeskClient(timeoutMs = 1000)
                        val failure = runCatching {
                            client.run(peer.target, identity, peer.offer, {}) { client.stop("t1") }
                        }.exceptionOrNull()
                        assertTrue(failure is IOException || failure is IllegalArgumentException)
                    }
                    host.await()
                }
            }
        }
    }

    @Test fun pingsQuietDesktopUntilDisconnect() = runBlocking {
        withTimeout(60_000) {
            DeskTestPeer().use { peer ->
                val host = async(Dispatchers.IO) {
                    peer.accept {
                        read("ping")
                        reply()
                        read("ping")
                    }
                }
                DeskIdentity.create().use {
                    try {
                        DeskClient(pingMs = 35).run(peer.target, it, peer.offer, {}) {}
                    } catch (_: IOException) { }
                }
                host.await()
            }
        }
    }

    @Test fun eventsSupportBothServerLayoutsIgnoreReplaysAndFlagGaps() {
        val task = TEST_TASK.obj().snapshot("t1")
        val first = task.applyEvent("""{"type":"event","seq":6,"task":"t1","event":"text","message":"m2","delta":"The "}""".obj())!!
        val nested = """{"type":"event","seq":7,"task":"t1","event":{"event":"text","message":"m2","delta":"guide"}}""".obj()
        val second = first.applyEvent(nested)!!
        assertEquals("The guide", second.messages.last().text)
        assertEquals(second, second.applyEvent(nested))
        assertNull(task.applyEvent(nested))
        val third = second.applyEvent("""{"type":"event","seq":8,"event":"task","task":{$TEST_SUMMARY},"planReady":false}""".obj())!!
        assertFalse(third.canAct)
        val fourth = third.applyEvent("""{"type":"event","seq":9,"task":"t1","event":"step","step":$TEST_STEP}""".obj())!!
        assertTrue(fourth.steps.single().reviewable)
        val output = "p".repeat(12_000)
        val fifth = fourth.applyEvent("""{"type":"event","seq":10,"task":"t1","event":"output","delta":"$output"}""".obj())!!
        assertEquals(8000, fifth.output.length)
        assertThrows(IllegalArgumentException::class.java) { TEST_TASK.obj().snapshot("other") }
    }

    @Test fun previewsMustBeCompleteUnchangedAndExplicitlyConfirmed() {
        val task = TEST_TASK.obj().snapshot("t1")
        val pending = task.applyEvent("""{"type":"event","seq":6,"task":"t1","event":"step","step":$TEST_STEP}""".obj())!!
        assertFalse(pending.canAct)
        val file = pending.steps.single()
        val review = DeskReview("t1", file)
        assertThrows(IllegalArgumentException::class.java) {
            review.decision(pending.copy(steps = listOf(file, file)), true, false, "")
        }
        assertThrows(IllegalArgumentException::class.java) { review.decision(task, true, false, "") }
        for (changed in listOf(
            file.copy(diff = "different"), file.copy(title = "[hidden]"), file.copy(diff = file.diff + "\n+[pairing code]"),
            file.copy(diffTruncated = true), file.copy(status = "done"),
            file.copy(kind = "other"), file.copy(command = "hidden"), file.copy(diff = null),
            file.copy(diff = file.diff + "\u202e")
        )) {
            val current = pending.copy(steps = listOf(changed))
            assertFalse(changed.reviewable)
            assertThrows(IllegalArgumentException::class.java) { review.decision(current, true, false, "") }
            assertThrows(IllegalArgumentException::class.java) { DeskReview("t1", changed).decision(current, true, true, "") }
        }
        val changed = file.copy(diff = file.diff + "+Another edit\n")
        assertThrows(IllegalArgumentException::class.java) {
            review.decision(pending.copy(steps = listOf(changed)), true, false, "")
        }
        val command = file.copy(kind = "run_command", command = "demo", diff = null, risks = listOf("Review first"))
        val risk = DeskReview("t1", command)
        val current = pending.copy(steps = listOf(command))
        assertThrows(IllegalArgumentException::class.java) { risk.decision(current, true, false, "") }
        assertTrue(risk.decision(current, true, true, "").flag("confirmRisk"))
        val rejection = risk.decision(current, false, true, "Please explain")
        assertFalse(rejection.flag("approve"))
        assertFalse("confirmRisk" in rejection)
        assertEquals("Please explain", rejection.string("note"))
        assertFalse("confirmRisk" in review.decision(pending, true, true, ""))
    }
}
