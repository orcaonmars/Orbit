package com.hydrogen.ai.network

import com.hydrogen.ai.data.PhotoNotesStore
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.PhotoReadingPlan
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RequestStep
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Reads a message's photos in rounds when there are more than one request can carry readably (see
 * [PhotoReadingPlan]), and returns the request to send next, with every round's notes added to the message.
 *
 * Rounds go one after another, never side by side, so a service's per-minute limits are respected. A round that
 * the service turned away as busy (429, 503, 529) is tried once more after the wait it asked for, up to 30 seconds,
 * and so is one that never left the phone because connecting timed out. Nothing below this class sends a round again
 * for being busy, so that makes two sends at most.
 * A round whose outcome is unknown (a timeout, a dropped connection, a server error, an empty reply, a busy error
 * inside a reply that had begun) is never sent again without the person asking, because the service may already have
 * read and charged for it; only the user's own server gets a second try then. If a round still fails, the answer goes ahead without that round's notes and
 * the message says so. A problem that will not clear by itself (a key, credits, the model)
 * stops the send with that error. Notes are kept in memory, so retrying or regenerating the same message with the
 * same model doesn't pay for rounds that were already read. With [saved], notes for an unanswered question also
 * survive Pagoda being closed.
 */
class PhotoBatchReader(
    private val packer: DispatchImagePacker,
    private val saved: PhotoNotesStore? = null,
    private val pause: suspend (Long) -> Unit = { delay(it) }
) {

    /** Which round is being read, for the line under the reply. */
    data class Progress(val first: Int, val last: Int, val total: Int, val round: Int, val rounds: Int) {
        val label: String get() = PhotoReadingPlan.progressLabel(first, last, total)

        /** How far along the reading is, from 0 to 1, counting rounds already done. */
        val fraction: Float get() = if (rounds <= 0) 0f else (round - 1).toFloat() / rounds
    }

    sealed interface Outcome {
        /** The photos fit in one request; send it as it is. */
        data object NotNeeded : Outcome

        /** Send [request]; it carries the notes. [roundsMissed] rounds couldn't be read. */
        data class Ready(
            val request: ChatDispatchRequest,
            val roundsRead: Int,
            val roundsMissed: Int,
            internal val notes: List<PhotoReadingPlan.RoundNotes> = emptyList()
        ) : Outcome

        /** Reading stopped on a problem that sending again wouldn't fix. */
        data class Failed(val failure: ChatDispatchResult.Failure) : Outcome
    }

    private val cache = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > CACHED_ROUNDS
    }

    /**
     * [cap] is the service's per-request image limit. [cacheScope] names the service and model, so notes from one
     * model are never reused for another. [send] sends one request exactly as a normal message would be sent
     * (with the same keys), and [onProgress] hears as each round starts. [chatId] is the chat whose finished rounds
     * may be saved on the phone; null for a temporary chat, whose notes stay in memory only. [ownServer] says the
     * photos go to the user's own server, where reading a round twice costs nothing.
     */
    suspend fun prepare(
        request: ChatDispatchRequest,
        cap: Int,
        cacheScope: String,
        send: suspend (ChatDispatchRequest) -> ChatDispatchResult,
        chatId: String? = null,
        ownServer: Boolean = false,
        onProgress: (Progress) -> Unit = {}
    ): Outcome {
        val currentIndex = HistoryImages.newestUserIndex(request.messages)
        if (currentIndex < 0) return Outcome.NotNeeded
        val current = request.messages[currentIndex]
        val photos = current.attachments.filter { it.id !in request.omittedAttachmentIds }
        if (!PhotoReadingPlan.needsReading(photos.size, cap, packer.canCombine)) return Outcome.NotNeeded

        val ranges = PhotoReadingPlan.rounds(photos.size, cap, packer.canCombine)
        val results = ArrayList<PhotoReadingPlan.RoundNotes>(ranges.size)
        val prompt = digest(listOf(cacheScope, current.content))
        var lastFailure: ChatDispatchResult.Failure? = null
        var consecutiveNetworkFailures = 0
        // Any round in this run that the service may have read and charged for without Pagoda getting its notes.
        var maybeCounted = false
        for ((index, range) in ranges.withIndex()) {
            currentCoroutineContext().ensureActive()
            val first = range.first + 1
            val last = range.last + 1
            onProgress(Progress(first, last, photos.size, index + 1, ranges.size))
            val batch = photos.subList(range.first, range.last + 1)
            val key = cacheKey(prompt, first, photos.size, batch)
            val cached = synchronized(cache) { cache[key] } ?: chatId?.let { saved?.find(key) }
            if (cached != null) {
                consecutiveNetworkFailures = 0
                results += PhotoReadingPlan.RoundNotes(first, last, cached)
                continue
            }
            val (result, sent) = readRound(request, current, batch, first, last, photos.size, cap, index, ownServer, send)
            when (result) {
                is ChatDispatchResult.Success -> {
                    consecutiveNetworkFailures = 0
                    val missing = range.filter { photos[it].id !in sent }.map { it + 1 }
                    val notes = PhotoReadingPlan.boundedNotes(result.assistantText).takeIf { sent.isNotEmpty() }
                    // Incomplete rounds must be read again when the user retries.
                    if (notes != null && missing.isEmpty()) {
                        synchronized(cache) { cache[key] = notes }
                        // Already paid for: a Stop during this write must not lose it.
                        if (chatId != null) withContext(NonCancellable) { saved?.keep(chatId, current.id, key, notes) }
                    }
                    results += PhotoReadingPlan.RoundNotes(first, last, notes, missing)
                }
                is ChatDispatchResult.Failure -> {
                    val unknown = !ownServer && outcomeUnknown(result)
                    maybeCounted = maybeCounted || unknown
                    consecutiveNetworkFailures = if (result.error.category == ProviderErrorCategory.NETWORK_TIMEOUT)
                        consecutiveNetworkFailures + 1 else 0
                    // Don't spend the rest of a large batch retrying an offline service. Successful
                    // parts stay cached so a manual retry can resume after the network recovers.
                    if (result.unsafeToRepeat || (result.error.retryAfterSeconds ?: 0) > 0 ||
                        result.error.category in STOPPING || result.error.sourceLayer in OFFLINE ||
                        (consecutiveNetworkFailures >= 2 && index < ranges.lastIndex)) {
                        return Outcome.Failed(explain(result, first, last, photos.size, maybeCounted))
                    }
                    lastFailure = result
                    results += PhotoReadingPlan.RoundNotes(first, last, null, maybeCounted = unknown)
                }
            }
        }
        currentCoroutineContext().ensureActive()
        val missed = results.count { it.missing.isNotEmpty() }
        if (lastFailure != null && results.all { it.notes == null }) {
            return Outcome.Failed(explain(lastFailure, 1, photos.size, photos.size, maybeCounted))
        }
        val block = PhotoReadingPlan.notesBlock(photos.size, results)
        val content = if (current.content.isBlank()) block else current.content + "\n\n" + block
        val messages = request.messages.toMutableList().also { it[currentIndex] = current.copy(content = content) }
        return Outcome.Ready(request.copy(messages = messages), results.size - missed, missed, results.toList())
    }

    /** One round. It is sent a second time only when [mayRepeat] says that can't pay for the same photos twice. */
    private suspend fun readRound(
        original: ChatDispatchRequest,
        current: ChatMessage,
        batch: List<AttachmentManifestItem>,
        first: Int,
        last: Int,
        total: Int,
        cap: Int,
        roundIndex: Int,
        ownServer: Boolean,
        send: suspend (ChatDispatchRequest) -> ChatDispatchResult
    ): Pair<ChatDispatchResult, Set<String>> {
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            attempt++
            val message = ChatMessage(
                id = "${current.id}-photos-$first",
                correlationId = current.correlationId,
                role = MessageRole.USER,
                content = PhotoReadingPlan.readingPrompt(current.content, first, last, total),
                createdAtEpochMs = current.createdAtEpochMs,
                modelId = current.modelId,
                attachments = batch
            )
            val roundRequest = original.copy(
                // Each round is its own request, so it needs its own id: some servers treat a repeated id as a
                // repeat of the same request and return the earlier answer.
                correlationId = "${original.correlationId}-photos-${roundIndex + 1}-try-$attempt",
                messages = listOf(message),
                attachments = batch,
                omittedAttachmentIds = emptySet(),
                stream = false,
                resendWhenBusy = false
            )
            val packed = packer.pack(roundRequest, cap, firstPhotoNumber = first, skipUnreadable = true)
            // Nothing in this part can be opened. Don't pay for a request with no photos in it.
            if (!packed.carriesPhotos) {
                packer.discard(packed)
                return unopened(first, last) to emptySet()
            }
            val result = try {
                currentCoroutineContext().ensureActive()
                send(packed.request).also { currentCoroutineContext().ensureActive() }
            } finally {
                packer.discard(packed)
            }
            if (!mayRepeat(result, ownServer) || attempt >= ATTEMPTS) {
                val reply = if (result is ChatDispatchResult.Success && result.assistantText.isBlank()) {
                    ChatDispatchResult.Failure(
                        ProviderError(
                            category = ProviderErrorCategory.UNKNOWN_PROTOCOL,
                            userMessage = "The provider sent back no notes for photos $first to $last.",
                            sourceLayer = "client"
                        )
                    )
                } else {
                    result
                }
                return reply to packed.confirmedPhotoIds(reply)
            }
            val waitSeconds = (result as? ChatDispatchResult.Failure)?.error?.retryAfterSeconds
            pause((waitSeconds ?: DEFAULT_WAIT_SECONDS).coerceIn(DEFAULT_WAIT_SECONDS, MAX_WAIT_SECONDS) * 1_000L)
        }
    }

    private fun mayRepeat(result: ChatDispatchResult, ownServer: Boolean): Boolean = when (result) {
        is ChatDispatchResult.Success -> ownServer && result.assistantText.isBlank()
        is ChatDispatchResult.Failure -> !result.unsafeToRepeat &&
            (result.error.retryAfterSeconds ?: 0) <= MAX_WAIT_SECONDS &&
            result.error.category in PASSING && result.error.sourceLayer !in OFFLINE &&
            (ownServer || turnedAway(result) || result.error.lastStep == RequestStep.CONNECTING)
    }

    /** The service answered "busy" instead of a reply. The same error inside a reply that had begun is not that. */
    private fun turnedAway(failure: ChatDispatchResult.Failure): Boolean =
        !failure.started && failure.error.httpStatus in RetryAfterPolicy.RETRY_STATUSES

    /** True unless the service clearly refused the round or the connection to it was never made. */
    private fun outcomeUnknown(failure: ChatDispatchResult.Failure): Boolean {
        if (failure.unsafeToRepeat) return true
        val error = failure.error
        return error.category in PASSING && !turnedAway(failure) &&
            !NetworkErrorClassifier.neverConnected(error)
    }

    private fun unopened(first: Int, last: Int) = ChatDispatchResult.Failure(
        ProviderError(
            category = ProviderErrorCategory.BAD_REQUEST_400,
            userMessage = "None of photos $first to $last could be opened, so they weren't sent.",
            technicalDetail = "no readable photo",
            sourceLayer = "client"
        )
    )

    /**
     * The reason not to send the answer request, or null to send it: no part gave notes and [packed] has no photo
     * left, so the service would get only the question.
     */
    internal fun nothingToAnswerFrom(reading: Outcome, packed: DispatchImagePacker.Packed): ChatDispatchResult.Failure? {
        val notes = (reading as? Outcome.Ready)?.notes ?: return null
        return if (notes.any { it.notes != null } || packed.carriesPhotos) null else unopened(1, notes.last().last)
    }

    private fun explain(failure: ChatDispatchResult.Failure, first: Int, last: Int, total: Int, maybeCounted: Boolean): ChatDispatchResult.Failure {
        val where = if (first == 1 && last == total) "all $total photos" else "photos $first to $last of $total"
        val count = if (maybeCounted) " " + MAY_STILL_COUNT else ""
        return failure.copy(
            error = failure.error.copy(
                // This step would add "The request wasn't sent", but an earlier part was, and may have been counted.
                lastStep = failure.error.lastStep.takeUnless { maybeCounted && it == RequestStep.CONNECTING },
                userMessage = failure.error.userMessage.trimEnd() + count + " This happened while Pagoda was reading $where."
            )
        )
    }

    private fun cacheKey(
        prompt: String,
        first: Int,
        total: Int,
        batch: List<AttachmentManifestItem>
    ): String = digest(buildList {
        add(prompt)
        add("$first/$total")
        for (photo in batch) {
            add(photo.id)
            add(photo.localUri)
        }
    })

    // Neither the full question nor the file addresses belong in the cache keys. String.hashCode
    // can be identical for different questions of the same length, which would reuse unrelated notes.
    private fun digest(parts: List<String>): String {
        val hash = MessageDigest.getInstance("SHA-256")
        for (part in parts) {
            val bytes = part.toByteArray(Charsets.UTF_8)
            hash.update("${bytes.size}:".toByteArray(Charsets.US_ASCII))
            hash.update(bytes)
        }
        return Base64.getEncoder().encodeToString(hash.digest())
    }

    companion object {
        /** Same words as the string photo_may_still_count, so the chat can show them in the app's language. */
        internal const val MAY_STILL_COUNT = "The provider may still count requests that didn't finish."
        private const val ATTEMPTS = 2
        private const val DEFAULT_WAIT_SECONDS = 2
        private const val MAX_WAIT_SECONDS = 30
        // Up to 512 photos at one four-tile grid per part. Notes are clipped before caching.
        private const val CACHED_ROUNDS = 128
        private val OFFLINE = setOf(NetworkErrorClassifier.DNS, NetworkErrorClassifier.REFUSED,
            NetworkErrorClassifier.TLS, NetworkErrorClassifier.UNREACHABLE, NetworkErrorClassifier.OFFLINE)

        /** Problems that clear by themselves, so not a reason to give up on the other rounds. */
        private val PASSING = setOf(
            ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429,
            ProviderErrorCategory.SERVER_5XX,
            ProviderErrorCategory.OVERLOADED,
            ProviderErrorCategory.NETWORK_TIMEOUT,
            ProviderErrorCategory.INTERRUPTED,
            ProviderErrorCategory.UNKNOWN_PROTOCOL
        )

        /** Problems every later round would hit too, so reading stops and the person sees the error. */
        private val STOPPING = setOf(
            ProviderErrorCategory.UNCONFIGURED,
            ProviderErrorCategory.UNAUTHORIZED_RELAY_401,
            ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401,
            ProviderErrorCategory.FORBIDDEN_403,
            ProviderErrorCategory.QUOTA_DAILY_429,
            ProviderErrorCategory.OUT_OF_CREDITS,
            ProviderErrorCategory.PAYMENT_REQUIRED_402,
            ProviderErrorCategory.BILLING_NOT_VERIFIED,
            ProviderErrorCategory.MODEL_NOT_FOUND,
            ProviderErrorCategory.REGION_UNAVAILABLE,
            ProviderErrorCategory.UNSUPPORTED_CAPABILITY,
            ProviderErrorCategory.CANCELLED
        )
    }
}
