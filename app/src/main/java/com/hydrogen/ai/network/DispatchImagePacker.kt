package com.hydrogen.ai.network

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ImageSheetPlanner
import com.hydrogen.ai.model.PhotoCoverage
import com.hydrogen.ai.model.PhotoReadingPlan
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Draws several photos into one numbered grid image. */
interface ImageSheetComposer {
    /**
     * Draws [items] as tiles numbered from [firstNumber], and returns the grid as a temporary image attachment, or
     * null when it couldn't be made. Report the IDs of tiles replaced by placeholders via [onUnreadable].
     */
    suspend fun compose(
        items: List<AttachmentManifestItem>,
        firstNumber: Int,
        onUnreadable: (String) -> Unit = {}
    ): AttachmentManifestItem?

    /** False when [item] can't be prepared for sending as it is, which would fail the whole request. */
    suspend fun canRead(item: AttachmentManifestItem): Boolean = true

    /** Deletes a grid made by [compose] once its request is done. */
    fun discard(item: AttachmentManifestItem)
}

/**
 * Makes a request fit the service's image limit without losing the photos of the message being sent: any beyond the
 * limit go into numbered grid images, and the sent copy of the message says which grid holds which photo. The chat
 * itself keeps every original.
 */
class DispatchImagePacker(private val composer: ImageSheetComposer?) {

    class Packed(
        val request: ChatDispatchRequest,
        val temporary: List<AttachmentManifestItem>,
        private val originals: List<AttachmentManifestItem> = emptyList()
    ) {
        /** False when every photo of the message was left out, so sending would only cost a request. */
        internal val carriesPhotos: Boolean get() = originals.any { it.id !in request.omittedAttachmentIds }

        // Backends fail the request if a current attachment can't be encoded. A prepared grid
        // alone is never evidence, nor is a successful text-only response.
        internal fun confirmedPhotoIds(result: ChatDispatchResult?): Set<String> =
            if (result is ChatDispatchResult.Success && result.usedVision)
                originals.map { it.id }.toSet() - request.omittedAttachmentIds
            else emptySet()

        /** A partial stream has no confirmed final request yet. Keep any successful reads. */
        internal fun coverage(
            result: ChatDispatchResult.Success?,
            rounds: List<PhotoReadingPlan.RoundNotes>?
        ): PhotoCoverage? {
            val sent = confirmedPhotoIds(result)
            if (rounds == null) {
                // Even a single grid can have a missing tile, or fail to render altogether.
                val missing = originals.mapIndexedNotNull { i, photo -> (i + 1).takeIf { photo.id !in sent } }
                return if (missing.isEmpty()) null else PhotoCoverage(missing, emptyList())
            }
            val gaps = rounds.flatMap { it.missing }
            if (gaps.isEmpty()) return null
            val (preview, missing) = gaps.partition { originals[it - 1].id in sent }
            return PhotoCoverage(missing, preview, maybeCounted = rounds.any { it.maybeCounted })
        }
    }

    /** True when extra photos can be combined into grids; without that, only [cap] photos fit in a request. */
    val canCombine: Boolean get() = composer != null

    /**
     * [firstPhotoNumber] numbers this request's photos from where they sit in a larger set read in parts.
     * [notesCoverAll] says the message already carries notes on every photo, so the note about left-out photos says
     * they are covered rather than lost.
     * [skipUnreadable] leaves out a photo that can't be opened instead of letting it fail the request. Only for a
     * set read in parts, where the other photos are already paid for; a smaller message still stops before sending.
     */
    suspend fun pack(
        request: ChatDispatchRequest,
        cap: Int,
        firstPhotoNumber: Int = 1,
        notesCoverAll: Boolean = false,
        skipUnreadable: Boolean = false
    ): Packed {
        val omitted = request.omittedAttachmentIds
        val currentIndex = HistoryImages.newestUserIndex(request.messages)
        if (currentIndex < 0) return Packed(request, emptyList())
        val current = request.messages[currentIndex]
        val images = current.attachments.filter { it.id !in omitted }
        val earlier = request.messages.filterIndexed { i, _ -> i != currentIndex }
            .flatMap { msg -> msg.attachments.filter { it.id !in omitted } }
        val unreadable = if (skipUnreadable && composer != null) {
            // Grids report their own unreadable tiles, so only photos that go as they are need a look first.
            val alone = if (earlier.size + images.size <= cap) images else images.take(cap)
            alone.filterNot { composer.canRead(it) }.map { it.id }.toSet()
        } else emptySet()
        if (unreadable.isEmpty() && earlier.size + images.size <= cap) {
            // One part of a larger set: its first image is not photo 1.
            val numbered = if (firstPhotoNumber == 1) request else request.copy(
                photoLabels = images.withIndex().associate { (i, photo) -> photo.id to "Photo ${firstPhotoNumber + i}:" }
            )
            return Packed(numbered, emptyList(), images)
        }

        // The message being sent comes first: drop earlier photos, oldest first, before combining any of its own.
        val earlierRoom = (cap - images.size).coerceAtLeast(0)
        val earlierDropped = earlier.dropLast(earlierRoom).map { it.id }
        if (images.isEmpty()) {
            val excluded = omitted + earlierDropped
            return Packed(
                request.copy(
                    attachments = request.attachments.filterNot { it.id in excluded },
                    omittedAttachmentIds = excluded
                ),
                emptyList()
            )
        }
        val slots = (cap - (earlier.size - earlierDropped.size)).coerceAtLeast(0)
        // Without a way to draw grids, send the first photos that fit.
        val plan = if (composer != null) ImageSheetPlanner.plan(images, slots)
            else ImageSheetPlanner.Plan(images.take(slots), emptyList(), images.drop(slots))

        val sheets = mutableListOf<AttachmentManifestItem>()
        val notSent = plan.dropped.map { it.id }.toMutableSet()
        plan.singles.mapNotNullTo(notSent) { photo -> photo.id.takeIf { it in unreadable } }
        val sentSheetSizes = mutableListOf<Int>()
        val labels = plan.singles.withIndex().associateTo(mutableMapOf()) { (i, photo) ->
            photo.id to "Photo ${firstPhotoNumber + i}:"
        }
        var next = firstPhotoNumber + plan.singles.size
        try {
            for (group in plan.sheets) {
                currentCoroutineContext().ensureActive()
                val sheet = composer?.compose(group, next) { notSent += it }
                if (sheet != null) {
                    sheets += sheet
                    labels[sheet.id] = if (group.size == 1) "Photo $next:" else "Photos $next to ${next + group.size - 1}:"
                    sentSheetSizes += group.size
                } else {
                    notSent += group.map { it.id }
                }
                next += group.size
            }
            currentCoroutineContext().ensureActive()
        } catch (t: Throwable) {
            discardAll(sheets)
            throw t
        }
        val note = if (sentSheetSizes.size == plan.sheets.size && notSent.size == plan.dropped.size) {
            ImageSheetPlanner.note(images.size, plan.singles.size, sentSheetSizes, plan.dropped.size,
                firstNumber = firstPhotoNumber, notesCoverAll = notesCoverAll)
        } else {
            // A grid or tile failed. Don't describe the planned ranges as complete; name the gaps instead.
            val gaps = images.indices.filter { images[it].id in notSent }.map { firstPhotoNumber + it }
            "[Pagoda note: ${if (gaps.size == 1) "photo" else "photos"} ${ImageSheetPlanner.numberList(gaps)} could not be " +
                "attached" + (if (notesCoverAll) "; see the notes above.]" else ". Do not guess at missing photos.]")
        }
        val sentAttachments = plan.singles.filterNot { it.id in unreadable } + sheets
        val packedMessage = current.copy(
            attachments = sentAttachments,
            content = when {
                note.isEmpty() -> current.content
                current.content.isBlank() -> note
                else -> current.content + "\n\n" + note
            }
        )
        val messages = request.messages.toMutableList().also { it[currentIndex] = packedMessage }
        val removedIds = (earlierDropped + notSent + images.map { it.id }).toSet()
        return Packed(
            request = request.copy(
                messages = messages,
                attachments = request.attachments.filter { it.id !in removedIds } + sentAttachments,
                omittedAttachmentIds = omitted + earlierDropped + notSent,
                photoLabels = if (images.size + firstPhotoNumber > 2) labels else emptyMap()
            ),
            temporary = sheets,
            originals = images
        )
    }

    fun discard(packed: Packed) {
        discardAll(packed.temporary)
    }

    private fun discardAll(items: List<AttachmentManifestItem>) {
        val c = composer ?: return
        items.forEach { runCatching { c.discard(it) } }
    }
}
