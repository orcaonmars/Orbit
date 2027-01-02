package com.hydrogen.ai.network

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.PhotoReadingPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** More photos than one request can carry readably: reading them in parts, retries, stops, and reuse on retry. */
class PhotoBatchReaderTest {

    private fun image(i: Int) = AttachmentManifestItem("p$i", "p$i.jpg", "image/jpeg", 100L, "file:/tmp/p$i.jpg")

    private fun user(id: String, text: String, photos: List<AttachmentManifestItem>) =
        ChatMessage(id = id, correlationId = "c", role = MessageRole.USER, content = text, createdAtEpochMs = 1L,
            attachments = photos)

    private fun request(messages: List<ChatMessage>, omitted: Set<String> = emptySet()) = ChatDispatchRequest(
        correlationId = "c", messages = messages,
        attachments = messages.flatMap { it.attachments }.filter { it.id !in omitted },
        omittedAttachmentIds = omitted, stream = true
    )

    private class FakeComposer(var unreadable: Set<String> = emptySet()) : ImageSheetComposer {
        var made = 0
        val firstNumbers = mutableListOf<Int>()
        val discarded = mutableListOf<String>()
        override suspend fun compose(
            items: List<AttachmentManifestItem>, firstNumber: Int, onUnreadable: (String) -> Unit
        ): AttachmentManifestItem {
            made++
            firstNumbers += firstNumber
            items.filter { it.id in unreadable }.forEach { onUnreadable(it.id) }
            return AttachmentManifestItem("sheet$made", "grid", "image/jpeg", 1L, "file:/cache/sheet$made.jpg")
        }
        override fun discard(item: AttachmentManifestItem) { discarded += item.id }
    }

    private fun ok(text: String) = ChatDispatchResult.Success(assistantText = text, modelId = "m", usedVision = true)

    private fun failure(category: ProviderErrorCategory, retryAfter: Int? = null, status: Int? = null) =
        ChatDispatchResult.Failure(ProviderError(category = category, userMessage = "Problem.",
            retryAfterSeconds = retryAfter, httpStatus = status))

    /** The service turned the request away before doing any work. */
    private val busy = failure(ProviderErrorCategory.OVERLOADED, status = 503)

    /** Records every request it is given and answers with the next scripted result, or notes for the part. */
    private class FakeService(private val script: MutableList<ChatDispatchResult> = mutableListOf()) {
        val sent = mutableListOf<ChatDispatchRequest>()
        suspend fun send(request: ChatDispatchRequest): ChatDispatchResult {
            sent += request
            return if (script.isNotEmpty()) script.removeAt(0)
            else ChatDispatchResult.Success(assistantText = "notes ${sent.size}", modelId = "m", usedVision = true)
        }
    }

    @Test fun photosThatFitReadablyAreLeftAlone() = runTest {
        val service = FakeService()
        val reader = PhotoBatchReader(DispatchImagePacker(FakeComposer()))
        val outcome = reader.prepare(request(listOf(user("u", "Hi", (1..32).map(::image)))), 8, "s", service::send)
        assertSame(PhotoBatchReader.Outcome.NotNeeded, outcome)
        assertTrue(service.sent.isEmpty())
    }

    @Test fun manyPhotosAreReadInEvenPartsThenEveryNoteGoesWithTheMessage() = runTest {
        val composer = FakeComposer()
        val service = FakeService(mutableListOf(ok("Photo 1: receipt, \$12."), ok("Photo 21: receipt, \$40.")))
        val progress = mutableListOf<PhotoBatchReader.Progress>()
        val original = request(listOf(user("u", "Which receipt is biggest?", (1..40).map(::image))))
        val outcome = PhotoBatchReader(DispatchImagePacker(composer))
            .prepare(original, 8, "s", service::send) { progress += it }

        assertTrue(outcome is PhotoBatchReader.Outcome.Ready)
        val ready = outcome as PhotoBatchReader.Outcome.Ready
        assertEquals(2, ready.roundsRead)
        assertEquals(0, ready.roundsMissed)

        assertEquals(2, service.sent.size)
        service.sent.forEachIndexed { i, part ->
            val message = part.messages.single()
            assertEquals(MessageRole.USER, message.role)
            assertFalse(part.stream)
            // 20 photos on a limit of 8: 4 as they are, the rest in 2 by 2 grids, so none goes past 8.
            assertEquals(8, message.attachments.size)
            assertEquals(message.attachments.map { it.id }, part.attachments.map { it.id })
            val range = if (i == 0) "photos 1 to 20" else "photos 21 to 40"
            assertTrue(message.content, message.content.contains(range))
            assertTrue(message.content.contains("Which receipt is biggest?"))
        }
        // Each part is its own request with its own id, and its grids are numbered within the whole set.
        assertEquals(2, service.sent.map { it.correlationId }.toSet().size)
        assertFalse(service.sent.any { it.correlationId == "c" })
        assertEquals(listOf(5, 9, 13, 17, 25, 29, 33, 37), composer.firstNumbers)
        assertTrue(service.sent[1].messages.single().content.contains("Photos 21 to 24 are attached as they are."))
        assertEquals(composer.made, composer.discarded.size)

        assertEquals(listOf("Reading photos 1 to 20 of 40", "Reading photos 21 to 40 of 40"), progress.map { it.label })
        assertEquals(listOf(0f, 0.5f), progress.map { it.fraction })

        val sent = ready.request.messages.single()
        assertTrue(sent.content.startsWith("Which receipt is biggest?\n\n[Pagoda note: this message has 40 photos"))
        assertTrue(sent.content.contains("Photos 1 to 20:\nPhoto 1: receipt, \$12."))
        assertTrue(sent.content.contains("Photos 21 to 40:\nPhoto 21: receipt, \$40."))
        // The answer request still carries every original photo; the packer makes its overview from them.
        assertEquals((1..40).map { "p$it" }, sent.attachments.map { it.id })
        assertTrue(ready.request.stream)
        assertEquals(original.correlationId, ready.request.correlationId)
        // The chat's own copy is untouched.
        assertEquals("Which receipt is biggest?", original.messages.single().content)
    }

    @Test fun theAnswerRequestPacksToTheLimitAndSaysTheNotesCoverTheRest() = runTest {
        val composer = FakeComposer()
        val packer = DispatchImagePacker(composer)
        val service = FakeService()
        val ready = PhotoBatchReader(packer)
            .prepare(request(listOf(user("u", "Sort these", (1..100).map(::image)))), 8, "s", service::send)
            as PhotoBatchReader.Outcome.Ready
        assertEquals(4, service.sent.size)
        val packed = packer.pack(ready.request, 8, notesCoverAll = true)
        val final = packed.request.messages.single()
        assertEquals(8, final.attachments.size)
        assertTrue(final.content.contains("[End of Pagoda's photo notes]"))
        assertTrue(final.content, final.content.contains("aren't attached again; the notes above cover them."))
        assertFalse(final.content.contains("could not be included"))
    }

    @Test fun aClearRefusalIsTriedOnceMoreAfterTheServicesWait() = runTest {
        val waits = mutableListOf<Long>()
        val service = FakeService(mutableListOf(
            failure(ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429, retryAfter = 12, status = 429), ok("a"),
            busy, ok("b")
        ))
        val outcome = PhotoBatchReader(DispatchImagePacker(FakeComposer())) { waits += it }
            .prepare(request(listOf(user("u", "", (1..40).map(::image)))), 8, "s", service::send)
        assertTrue(outcome is PhotoBatchReader.Outcome.Ready)
        assertEquals(0, (outcome as PhotoBatchReader.Outcome.Ready).roundsMissed)
        assertEquals(listOf(12_000L, 2_000L), waits)
        assertEquals(4, service.sent.size)
        // A second try is a new request, not a repeat of the first one's id.
        assertEquals(4, service.sent.map { it.correlationId }.toSet().size)
    }

    @Test fun aLongRequestedWaitStopsAllPartsRatherThanRetryingTooEarly() = runTest {
        val waits = mutableListOf<Long>()
        val service = FakeService(mutableListOf(failure(ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429, retryAfter = 600)))
        val stopped = PhotoBatchReader(DispatchImagePacker(FakeComposer())) { waits += it }
            .prepare(request(listOf(user("u", "", (1..80).map(::image)))), 8, "s", service::send)
        assertTrue(waits.isEmpty())
        assertEquals(1, service.sent.size)
        assertEquals(600, (stopped as PhotoBatchReader.Outcome.Failed).failure.error.retryAfterSeconds)
    }

    @Test fun aPartThatStillFailsIsLeftOutAndTheRestGoAhead() = runTest {
        val service = FakeService(mutableListOf(
            ok("first"),
            busy, busy,
            ok("third")
        ))
        val packer = DispatchImagePacker(FakeComposer())
        val ready = PhotoBatchReader(packer) {}
            .prepare(request(listOf(user("u", "Go", (1..60).map(::image)))), 5, "s", service::send)
            as PhotoBatchReader.Outcome.Ready
        assertEquals(2, ready.roundsRead)
        assertEquals(1, ready.roundsMissed)
        val content = ready.request.messages.single().content
        assertTrue(content.contains("Photos 21 to 40:\nThese couldn't be read this time."))
        assertTrue(content.contains("Photos 41 to 60:\nthird"))
    }

    @Test fun failedFirstMiddleAndLastRoundsAreMatchedAgainstTheSuccessfulOverview() = runTest {
        for (failed in 1..3) {
            val packer = DispatchImagePacker(FakeComposer())
            val source = request(listOf(user("u", "Highest total?", (1..60).map(::image))))
            val reader = PhotoBatchReader(packer) {}
            val service = FakeService(buildList {
                for (round in 1..3) {
                    if (round == failed) repeat(2) { add(busy) }
                    else add(ok("notes for part $round"))
                }
            }.toMutableList())
            val ready = reader.prepare(source, 5, "demo", service::send) as PhotoBatchReader.Outcome.Ready
            val overview = packer.pack(ready.request, 5)
            val missed = (failed * 20 - 19..failed * 20).toList()
            val coverage = overview.coverage(ok("Receipt 7 is highest."), ready.notes)!!
            assertEquals(missed.filter { it > 45 }, coverage.missing)
            assertEquals(missed.filter { it <= 45 }, coverage.overviewOnly)
            // Preparing the same five grids isn't evidence for a text-only reply.
            val textOnly = overview.coverage(ok("Answer").copy(usedVision = false), ready.notes)!!
            assertEquals(missed, textOnly.missing)
            assertTrue(textOnly.overviewOnly.isEmpty())
            packer.discard(overview)
        }
    }

    @Test fun retryReusesOnlyCompleteRoundsAndUpdatesCoverageAfterPartialRecovery() = runTest {
        val packer = DispatchImagePacker(FakeComposer())
        val reader = PhotoBatchReader(packer) {}
        val source = request(listOf(user("u", "Read", (1..60).map(::image))))
        val service = FakeService(mutableListOf(busy, busy, ok("second"), busy, busy,
            ok("first"), busy, busy, ok("third")))
        suspend fun read() = (reader.prepare(source, 5, "demo", service::send) as PhotoBatchReader.Outcome.Ready)
            .let { ready ->
                val overview = packer.pack(ready.request, 5)
                overview.coverage(ok("Answer"), ready.notes).also { packer.discard(overview) }
            }
        assertEquals((1..20).toList() + (41..45), read()!!.overviewOnly)
        val partial = read()!!
        assertEquals((41..45).toList(), partial.overviewOnly)
        assertEquals((46..60).toList(), partial.missing)
        assertNull(read())
        assertEquals(listOf(1, 1, 2, 3, 3, 1, 3, 3, 3), service.sent.map {
            it.correlationId.substringAfter("-photos-").substringBefore("-try").toInt()
        })
    }

    @Test fun placeholdersAndTextOnlyRepliesNeverCountAsDetailedReadsOrCacheHits() = runTest {
        val grids = FakeComposer(setOf("p2", "p3", "p44"))
        val packer = DispatchImagePacker(grids)
        val reader = PhotoBatchReader(packer) {}
        val source = request(listOf(user("u", "Read", (1..60).map(::image))))
        val service = FakeService(mutableListOf(ok("some"), ok("text").copy(usedVision = false), ok("more")))
        val ready = reader.prepare(source, 5, "demo", service::send) as PhotoBatchReader.Outcome.Ready
        grids.unreadable = setOf("p2", "p24", "p44")
        val overview = packer.pack(ready.request, 5)
        val coverage = overview.coverage(ok("Answer"), ready.notes)!!
        assertEquals(listOf(2, 24, 44), coverage.missing)
        assertEquals(listOf(3) + (21..40).filter { it != 24 }, coverage.overviewOnly)
        packer.discard(overview)
        grids.unreadable = emptySet()
        val recovered = reader.prepare(source, 5, "demo", service::send) as PhotoBatchReader.Outcome.Ready
        assertEquals(6, service.sent.size)
        assertEquals(0, recovered.roundsMissed)
    }

    private fun dropped(exception: java.io.IOException, url: String = "https://api.example.com/v1") =
        ChatDispatchResult.Failure(NetworkErrorClassifier.classify(exception, url, "Example"))

    /** Everything that leaves open whether the service read, and charged for, the part. */
    private val unknownOutcomes = mapOf(
        "read timeout" to dropped(java.net.SocketTimeoutException("Read timed out")),
        "connection lost after sending" to dropped(java.net.SocketException("Connection reset")),
        "secure connection lost after sending" to dropped(javax.net.ssl.SSLException("Read error")),
        "empty reply" to ok("  "),
        "server error" to failure(ProviderErrorCategory.SERVER_5XX, status = 500),
        "gateway timeout" to failure(ProviderErrorCategory.SERVER_5XX, status = 504),
        "cut off" to failure(ProviderErrorCategory.INTERRUPTED),
        "unreadable reply" to failure(ProviderErrorCategory.UNKNOWN_PROTOCOL, status = 200),
        "busy without a status" to failure(ProviderErrorCategory.OVERLOADED)
    )

    private fun parts(service: FakeService) = service.sent.map {
        it.correlationId.substringAfter("-photos-").substringBefore("-try").toInt()
    }

    @Test fun aPartWithAnUnknownOutcomeIsSentOnceAndOnlyThePersonsRetryReadsItAgain() = runTest {
        for ((name, outcome) in unknownOutcomes) {
            // A broken secure connection stops the whole reading; the others go on with the next part.
            val stops = name.startsWith("secure")
            val waits = mutableListOf<Long>()
            val packer = DispatchImagePacker(FakeComposer())
            val reader = PhotoBatchReader(packer) { waits += it }
            val source = request(listOf(user("u", "Read", (1..60).map(::image))))
            val service = FakeService(mutableListOf(ok("one"), outcome))
            val first = reader.prepare(source, 5, "s", service::send)
            assertTrue(name, waits.isEmpty())
            if (stops) {
                assertEquals(name, listOf(1, 2), parts(service))
                val message = (first as PhotoBatchReader.Outcome.Failed).failure.error.userMessage
                assertTrue(message, message.endsWith("The provider may still count requests that didn't finish." +
                    " This happened while Pagoda was reading photos 21 to 40 of 60."))
            } else {
                assertEquals(name, listOf(1, 2, 3), parts(service))
                val ready = first as PhotoBatchReader.Outcome.Ready
                assertEquals(name, 1, ready.roundsMissed)
                val overview = packer.pack(ready.request, 5)
                val coverage = overview.coverage(ok("Answer"), ready.notes)!!
                assertEquals(name, (21..40).toList(), (coverage.missing + coverage.overviewOnly).sorted())
                assertTrue(name, coverage.maybeCounted)
            }

            val again = reader.prepare(source, 5, "s", service::send) as PhotoBatchReader.Outcome.Ready
            assertEquals(name, if (stops) listOf(1, 2, 2, 3) else listOf(1, 2, 3, 2), parts(service))
            assertEquals(name, 0, again.roundsMissed)
        }
    }

    @Test fun onlyAClearRefusalIsSentAgainAndIsNotReportedAsCounted() = runTest {
        for (status in listOf(429, 503, 529)) {
            val refused = failure(ProviderErrorCategory.OVERLOADED, status = status)
            val packer = DispatchImagePacker(FakeComposer())
            val service = FakeService(mutableListOf(refused, refused))
            val ready = PhotoBatchReader(packer) {}
                .prepare(request(listOf(user("u", "", (1..40).map(::image)))), 8, "s", service::send)
                as PhotoBatchReader.Outcome.Ready
            assertEquals("$status", listOf(1, 1, 2), parts(service))
            assertFalse(packer.pack(ready.request, 8).coverage(ok("Answer"), ready.notes)!!.maybeCounted)
        }
    }

    @Test fun aRefusalThenAnUnknownOutcomeIsNotSentAThirdTime() = runTest {
        val service = FakeService(mutableListOf(busy, unknownOutcomes.getValue("read timeout")))
        val ready = PhotoBatchReader(DispatchImagePacker(FakeComposer())) {}
            .prepare(request(listOf(user("u", "", (1..40).map(::image)))), 8, "s", service::send)
            as PhotoBatchReader.Outcome.Ready
        assertEquals(listOf(1, 1, 2), parts(service))
        assertTrue(ready.notes.first().maybeCounted)
    }

    @Test fun aConnectionThatWasNeverMadeIsNotReportedAsCounted() = runTest {
        for (exception in listOf(java.net.UnknownHostException("x"), java.net.ConnectException("x"),
            java.net.NoRouteToHostException("x"), javax.net.ssl.SSLHandshakeException("x"))) {
            val service = FakeService(mutableListOf(dropped(exception)))
            val stopped = PhotoBatchReader(DispatchImagePacker(FakeComposer())) {}
                .prepare(request(listOf(user("u", "", (1..40).map(::image)))), 8, "s", service::send)
                as PhotoBatchReader.Outcome.Failed
            assertEquals(1, service.sent.size)
            assertFalse(stopped.failure.error.userMessage.contains("may still count"))
        }
    }

    @Test fun aConnectTimeoutIsTriedOnceMoreAndNeverReportedAsCounted() = runTest {
        val timedOut = dropped(java.net.SocketTimeoutException("connect timed out")).let {
            it.copy(error = it.error.copy(lastStep = com.hydrogen.ai.model.RequestStep.CONNECTING))
        }
        val recovered = FakeService(mutableListOf(timedOut, ok("filled")))
        val whole = PhotoBatchReader(DispatchImagePacker(FakeComposer())) {}
            .prepare(request(listOf(user("u", "", (1..40).map(::image)))), 8, "s", recovered::send)
            as PhotoBatchReader.Outcome.Ready
        assertEquals(listOf(1, 1, 2), parts(recovered))
        assertEquals(0, whole.roundsMissed)

        val missed = FakeService(mutableListOf(timedOut, timedOut))
        val ready = PhotoBatchReader(DispatchImagePacker(FakeComposer())) {}
            .prepare(request(listOf(user("u", "", (1..40).map(::image)))), 8, "s", missed::send)
            as PhotoBatchReader.Outcome.Ready
        assertEquals(listOf(1, 1, 2), parts(missed))
        assertFalse(ready.notes.first().maybeCounted)
    }

    @Test fun aStopWhileConnectingDoesNotClaimAnEarlierCountedPartWasNotSent() = runTest {
        val connecting = com.hydrogen.ai.model.RequestStep.CONNECTING
        fun offline() = dropped(java.net.ConnectException("x")).let { it.copy(error = it.error.copy(lastStep = connecting)) }
        for ((earlier, step) in listOf(unknownOutcomes.getValue("server error") to null, ok("one") to connecting)) {
            val service = FakeService(mutableListOf(earlier, offline()))
            val stopped = PhotoBatchReader(DispatchImagePacker(FakeComposer())) {}
                .prepare(request(listOf(user("u", "", (1..40).map(::image)))), 8, "s", service::send)
                as PhotoBatchReader.Outcome.Failed
            assertEquals(step, stopped.failure.error.lastStep)
            assertEquals(step == null, stopped.failure.error.userMessage.contains(PhotoBatchReader.MAY_STILL_COUNT))
        }
    }

    @Test fun aRecordedStepAfterConnectingLeavesTheOutcomeUnknown() = runTest {
        for (step in com.hydrogen.ai.model.RequestStep.values().drop(1)) {
            // The exception alone would say "never connected"; what was recorded wins.
            val lost = dropped(java.net.ConnectException("x")).let {
                it.copy(error = it.error.copy(lastStep = step, sourceLayer = NetworkErrorClassifier.OTHER))
            }
            val service = FakeService(mutableListOf(lost))
            val ready = PhotoBatchReader(DispatchImagePacker(FakeComposer())) {}
                .prepare(request(listOf(user("u", "", (1..40).map(::image)))), 8, "s", service::send)
                as PhotoBatchReader.Outcome.Ready
            assertEquals(step.name, listOf(1, 2), parts(service))
            assertTrue(step.name, ready.notes.first().maybeCounted)
        }
    }

    @Test fun anOwnServerGetsASecondTryBecauseNothingIsCharged() = runTest {
        for ((name, outcome) in unknownOutcomes - "secure connection lost after sending") {
            val service = FakeService(mutableListOf(outcome, ok("filled")))
            val ready = PhotoBatchReader(DispatchImagePacker(FakeComposer())) {}
                .prepare(request(listOf(user("u", "", (1..40).map(::image)))), 8, "s", service::send, ownServer = true)
                as PhotoBatchReader.Outcome.Ready
            assertEquals(name, listOf(1, 1, 2), parts(service))
            assertEquals(name, 0, ready.roundsMissed)
            assertTrue(name, ready.request.messages.single().content.contains("filled"))
        }
    }

    @Test fun aProblemThatWontClearStopsReadingWithThatError() = runTest {
        val service = FakeService(mutableListOf(ok("first"), failure(ProviderErrorCategory.OUT_OF_CREDITS)))
        val outcome = PhotoBatchReader(DispatchImagePacker(FakeComposer())) {}
            .prepare(request(listOf(user("u", "", (1..60).map(::image)))), 5, "s", service::send)
        assertTrue(outcome is PhotoBatchReader.Outcome.Failed)
        val error = (outcome as PhotoBatchReader.Outcome.Failed).failure.error
        assertEquals(ProviderErrorCategory.OUT_OF_CREDITS, error.category)
        assertTrue(error.userMessage, error.userMessage.endsWith("while Pagoda was reading photos 21 to 40 of 60."))
        assertEquals(2, service.sent.size)
    }

    @Test fun whenNoPartCanBeReadTheSendFails() = runTest {
        val service = FakeService(MutableList(4) { failure(ProviderErrorCategory.NETWORK_TIMEOUT) })
        val outcome = PhotoBatchReader(DispatchImagePacker(FakeComposer())) {}
            .prepare(request(listOf(user("u", "", (1..40).map(::image)))), 8, "s", service::send)
        assertTrue(outcome is PhotoBatchReader.Outcome.Failed)
        val error = (outcome as PhotoBatchReader.Outcome.Failed).failure.error
        assertEquals(ProviderErrorCategory.NETWORK_TIMEOUT, error.category)
        assertTrue(error.userMessage.contains("all 40 photos"))
        assertEquals(2, service.sent.size)
    }

    @Test fun retryingTheSameMessageReusesPartsAlreadyRead() = runTest {
        val reader = PhotoBatchReader(DispatchImagePacker(FakeComposer())) {}
        val photos = (1..60).map(::image)
        // First try: part 2 fails with a stopping error, as if the key ran out mid-way.
        val first = FakeService(mutableListOf(ok("one"), failure(ProviderErrorCategory.QUOTA_DAILY_429)))
        assertTrue(reader.prepare(request(listOf(user("u", "Q", photos))), 5, "s", first::send)
            is PhotoBatchReader.Outcome.Failed)
        // Retry: part 1 comes from memory, so only parts 2 and 3 are sent.
        val second = FakeService()
        val ready = reader.prepare(request(listOf(user("u", "Q", photos))), 5, "s", second::send)
            as PhotoBatchReader.Outcome.Ready
        assertEquals(2, second.sent.size)
        assertTrue(second.sent[0].messages.single().content.contains("photos 21 to 40"))
        assertTrue(ready.request.messages.single().content.contains("Photos 1 to 20:\none"))
        // Another model, or other words, reads again.
        val other = FakeService()
        reader.prepare(request(listOf(user("u", "Q", photos))), 5, "other-model", other::send)
        assertEquals(3, other.sent.size)
        val reworded = FakeService()
        reader.prepare(request(listOf(user("u", "Q2", photos))), 5, "s", reworded::send)
        assertEquals(3, reworded.sent.size)
    }

    @Test fun onlyTheMessageBeingSentIsRead() = runTest {
        val service = FakeService()
        val history = listOf(user("old", "Earlier", (1..50).map(::image)), user("u", "Now this", listOf(image(99))))
        val outcome = PhotoBatchReader(DispatchImagePacker(FakeComposer()))
            .prepare(request(history), 8, "s", service::send)
        assertSame(PhotoBatchReader.Outcome.NotNeeded, outcome)
        assertTrue(service.sent.isEmpty())
    }

    @Test fun photosAlreadyLeftOutAreNotCounted() = runTest {
        val photos = (1..40).map(::image)
        val omitted = (1..10).map { "p$it" }.toSet()
        val service = FakeService()
        val outcome = PhotoBatchReader(DispatchImagePacker(FakeComposer()))
            .prepare(request(listOf(user("u", "", photos)), omitted), 8, "s", service::send)
        assertSame(PhotoBatchReader.Outcome.NotNeeded, outcome)
    }

    @Test fun withoutGridsEachPartCarriesOnlyTheLimit() = runTest {
        val service = FakeService()
        val ready = PhotoBatchReader(DispatchImagePacker(null))
            .prepare(request(listOf(user("u", "", (1..20).map(::image)))), 8, "s", service::send)
            as PhotoBatchReader.Outcome.Ready
        assertEquals(3, service.sent.size)
        assertTrue(service.sent.all { it.messages.single().attachments.size <= 8 })
        assertEquals(3, ready.roundsRead)
    }

    @Test fun stoppingMidWayDiscardsThatPartsGridsAndStops() = runTest {
        val composer = FakeComposer()
        val cancellation = CancellationException("stopped")
        var calls = 0
        val reader = PhotoBatchReader(DispatchImagePacker(composer))
        try {
            reader.prepare(request(listOf(user("u", "", (1..40).map(::image)))), 8, "s", {
                calls++
                if (calls == 2) throw cancellation
                ok("first")
            })
            fail("expected the stop to propagate")
        } catch (e: CancellationException) {
            assertSame(cancellation, e)
        }
        assertEquals(2, calls)
        assertEquals(composer.made, composer.discarded.size)
    }

    @Test fun differentQuestionsAndFilesWithTheSameStringHashAreReadSeparately() = runTest {
        val reader = PhotoBatchReader(DispatchImagePacker(null))
        val service = FakeService()
        val batch = listOf(image(1), image(2)).map { it.copy(localUri = "file:/Aa.jpg") }
        val changed = batch.map { it.copy(localUri = "file:/BB.jpg") }
        assertEquals("Aa".hashCode(), "BB".hashCode())
        assertEquals(batch.first().localUri.hashCode(), changed.first().localUri.hashCode())
        suspend fun read(prompt: String, photos: List<AttachmentManifestItem>) {
            reader.prepare(request(listOf(user("u", prompt, photos))), 1, "same", service::send)
        }
        read("Aa", batch)
        read("BB", batch)
        read("BB", changed)
        read("BB", changed)
        assertEquals(6, service.sent.size)
    }

    @Test fun fiveHundredPhotosKeepOnlyOneRoundOfGridsLiveAndClipNotesBeforeReuse() = runTest {
        val composer = FakeComposer()
        val reader = PhotoBatchReader(DispatchImagePacker(composer))
        val original = request(listOf(user("u", "Sort them", (1..500).map(::image))))
        val oversized = "word ".repeat(10_000)
        val limit = PhotoReadingPlan.MAX_ROUND_NOTES_CHARS
        var calls = 0
        val ready = reader.prepare(original, 4, "service", { part ->
            calls++
            assertTrue(part.attachments.size <= 4)
            assertTrue(composer.made - composer.discarded.size <= 4)
            ok(oversized)
        }) as PhotoBatchReader.Outcome.Ready
        assertEquals(32, calls)
        assertEquals(32, ready.roundsRead)
        assertEquals(0, ready.roundsMissed)
        assertEquals(composer.made, composer.discarded.size)
        val cached = reader.prepare(original, 4, "service", { error("Reread a cached part") })
        assertEquals(ready, cached)
        assertEquals(500, ready.request.attachments.size)
        assertTrue(ready.request.messages.single().content.length < 32 * (limit + 100))
        val clipped = PhotoReadingPlan.boundedNotes(oversized)
        assertTrue(clipped.length <= limit + " [cut for length]".length)
        assertTrue(clipped.endsWith("[cut for length]"))
        assertEquals(clipped, PhotoReadingPlan.boundedNotes(clipped))
    }

    @Test fun cancellingANonSuspendingSendStopsBeforeTheNextRoundAndDropsItsGrids() = runTest {
        val composer = FakeComposer()
        val reader = PhotoBatchReader(DispatchImagePacker(composer))
        val source = request(listOf(user("u", "Sort them", (1..500).map(::image))))
        var calls = 0
        val job = launch {
            reader.prepare(source, 4, "service", {
                calls++
                currentCoroutineContext().cancel()
                ok("late result")
            })
        }
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(1, calls)
        assertEquals(composer.made, composer.discarded.size)
    }

    @Test fun aOneImageServiceCanResumeTheWholeFiveHundredPhotoSelection() = runTest {
        val original = request(listOf(user("u", "Sort them", (1..500).map(::image))))
        val reader = PhotoBatchReader(DispatchImagePacker(FakeComposer()))
        val first = reader.prepare(original, 1, "service", { ok("Read") })
        val resumed = reader.prepare(original, 1, "service", { error("Reread a completed part") })
        assertEquals(first, resumed)
        assertEquals(125, (resumed as PhotoBatchReader.Outcome.Ready).roundsRead)
    }

    @Test fun cancellationDuringPackingDiscardsTheOneGridAlreadyMade() = runTest {
        val original = request(listOf(user("u", "Sort them", (1..500).map(::image))))
        val record = FakeComposer()
        val slow = object : ImageSheetComposer by record {
            override suspend fun compose(
                items: List<AttachmentManifestItem>, firstNumber: Int, onUnreadable: (String) -> Unit
            ): AttachmentManifestItem {
                currentCoroutineContext().cancel()
                return record.compose(items, firstNumber, onUnreadable)
            }
        }
        val reader = PhotoBatchReader(DispatchImagePacker(slow))
        val job = launch { reader.prepare(original, 4, "service", { error("Sent after Stop") }) }
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(1, record.made)
        assertEquals(listOf("sheet1"), record.discarded)
    }

    @Test fun offlineServiceDoesNotRunThroughHundredsOfPhotos() = runTest {
        val source = request(listOf(user("u", "Sort them", (1..500).map(::image))))
        for (layer in listOf(NetworkErrorClassifier.DNS, NetworkErrorClassifier.REFUSED,
            NetworkErrorClassifier.UNREACHABLE, NetworkErrorClassifier.TLS, NetworkErrorClassifier.OFFLINE,
            NetworkErrorClassifier.TIMEOUT)) {
            var calls = 0
            val reader = PhotoBatchReader(DispatchImagePacker(FakeComposer())) {}
            val stopped = reader.prepare(source, 4, "service", {
                calls++
                ChatDispatchResult.Failure(ProviderError(ProviderErrorCategory.NETWORK_TIMEOUT,
                    userMessage = "Check your network.", sourceLayer = layer))
            })
            assertTrue(stopped is PhotoBatchReader.Outcome.Failed)
            assertEquals(layer, if (layer == NetworkErrorClassifier.TIMEOUT) 2 else 1, calls)
        }
    }
}
