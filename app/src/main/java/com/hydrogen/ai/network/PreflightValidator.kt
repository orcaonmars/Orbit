package com.hydrogen.ai.network

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.CompareModelsPolicy
import com.hydrogen.ai.model.ContextMeter
import com.hydrogen.ai.model.ContextWindowTrimmer
import com.hydrogen.ai.model.ImageLimits
import com.hydrogen.ai.model.ImageSheetPlanner
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.PhotoReadingPlan
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RelayConfig
import kotlin.math.ceil

data class PreflightAssessment(
    val estimatedInputTokens: Int,
    val totalImageCount: Int,
    val includedImages: List<AttachmentManifestItem>,
    val omittedImages: List<AttachmentManifestItem>,
    val omittedAttachmentIds: Set<String>,
    val warnings: List<String>,
    val blockingError: ProviderError?,
    /** The line in [warnings] about the current message's own photos going into grids, if any. */
    val currentPhotosNote: String? = null,
    /** Exact history selected for dispatch, including system instructions already supplied by the caller. */
    val dispatchMessages: List<ChatMessage> = emptyList(),
    /**
     * The current message's photos beyond the service's limit. They are still sent, inside numbered grids or as notes
     * read in parts first, so they don't each cost a full image in the request.
     */
    val groupedAttachmentIds: Set<String> = emptySet(),
    /**
     * True when the current message's photos are read in parts first, every part fits the budget, and the send is not
     * blocked. Then the "too large" warning would describe a request that Orbit never makes as one piece.
     */
    val photoReadingCoversSend: Boolean = false
) {
    /** [warnings] without [currentPhotosNote], for while photos are staged: the tray already explains them. */
    val warningsWhileStaging: List<String> get() = warnings.filter { it != currentPhotosNote }
}

object PreflightValidator {

    /**
     * A photo's cost when the service isn't known. Each sent photo is at most 1568 pixels on its longest side, which
     * most vision models read as about 2,400 tokens; [ImageLimits.tokensPerPhoto] gives the figure per service.
     */
    const val DEFAULT_TOKENS_PER_PHOTO = 2_400

    /**
     * Whether the red "too large" context warning shows. [meterOverLimit] is the context meter's own verdict. The
     * warning stays on unless the photo reading plan covers the send (see [PreflightAssessment.photoReadingCoversSend]).
     */
    fun overLimitShown(assessment: PreflightAssessment, meterOverLimit: Boolean, budgetTokens: Int): Boolean =
        !assessment.photoReadingCoversSend &&
            (meterOverLimit || assessment.estimatedInputTokens > budgetTokens)

    fun estimateMessageTokens(
        messages: List<ChatMessage>,
        tokensPerPhoto: Int = DEFAULT_TOKENS_PER_PHOTO
    ): Int {
        var total = 0
        for (message in messages) {
            val textTokens = ceil(message.content.length / 3.5).toInt().coerceAtLeast(1)
            val toolArgChars = message.turnMetadata?.toolCalls?.sumOf { it.name.length + it.argumentsJson.length } ?: 0
            val toolTokens = if (toolArgChars > 0) ceil(toolArgChars / 3.5).toInt() else 0
            val imageTokens = message.attachments.size * tokensPerPhoto
            total += textTokens + toolTokens + imageTokens + 8
        }
        return total
    }

    fun assess(
        messages: List<ChatMessage>,
        config: RelayConfig,
        heapBytes: Long = Runtime.getRuntime().maxMemory()
    ): PreflightAssessment {
        // Before trimming and estimating, so both count the notes and a trimmed message takes its note with it.
        val sendable = HistoryImages.withMissingFilesNoted(
            CompareModelsPolicy.context(messages).filter(ContextMeter::isSent)
        )
        val allImages = sendable.flatMap { it.attachments }
        val maxImages = ImageLimits.batchCap(config, heapBytes).coerceAtLeast(1)
        val warnings = mutableListOf<String>()

        // The newest message from the person is the one being sent, as in DispatchImagePacker: all of its photos
        // always go, and any beyond the limit are combined into numbered grids at send time. Earlier photos fill what
        // is left, newest first; the rest are not sent again but stay saved on this phone. On a text-only follow-up
        // every photo is an earlier one, so the check warns about exactly the photos the request leaves out.
        val currentIndex = HistoryImages.newestUserIndex(sendable)
        val currentIds = if (currentIndex >= 0) sendable[currentIndex].attachments.map { it.id }.toSet() else emptySet()
        val current = allImages.filter { it.id in currentIds }
        val earlier = allImages.filter { it.id !in currentIds }
        val earlierRoom = (maxImages - current.size).coerceAtLeast(0)
        val omittedImages: List<AttachmentManifestItem> = earlier.dropLast(earlierRoom).map {
            it.copy(
                omittedFromRemote = true,
                omissionReason = "Exceeds the image cap ($maxImages). Original retained locally."
            )
        }
        val omittedIds = omittedImages.map { it.id }.toSet()

        if (omittedImages.isNotEmpty()) {
            val toolCount = omittedImages.count { it.isFromToolResult }
            val toolNote = if (toolCount > 0) " (including $toolCount from tool results)" else ""
            warnings += "${omittedImages.size} older photo(s)$toolNote are over this request's ${maxImages}-photo " +
                "limit, so they will not be sent remotely. The originals stay saved on this phone."
        }
        var currentPhotosNote: String? = null
        // Only about the message being sent: on a text-only follow-up those photos were explained when they went.
        val sendingThoseNow = current.isNotEmpty()
        if (sendingThoseNow && current.size > maxImages) {
            val plan = ImageSheetPlanner.plan(current, maxImages)
            currentPhotosNote = if (PhotoReadingPlan.needsReading(current.size, maxImages)) {
                // Too many for readable grids: Orbit reads them in parts first, so none are left out.
                PhotoReadingPlan.sendNote(current.size, PhotoReadingPlan.rounds(current.size, maxImages).size)
            } else if (plan.dropped.isEmpty()) {
                "This message has ${current.size} photos and each request fits up to $maxImages, so " +
                    "${current.size - plan.singles.size} of them will be combined into numbered grid images."
            } else {
                "This message has ${current.size} photos. ${plan.dropped.size} of them won't fit even in grids " +
                    "and will not be sent; they stay saved on this phone."
            }
            warnings += currentPhotosNote
        }

        // Use the same history for the token check and the actual network request. The route's
        // conservative character heuristic is a soft history limit, not a reason to reject the latest turn.
        // The current message's photos beyond the limit travel as grids or notes, not one image each, so the history
        // check counts only as many images as actually go.
        val groupedIds = current.drop(maxImages).map { it.id }.toSet()
        val routeTrimmed = ContextWindowTrimmer.trim(
            sendable, "", omittedIds + groupedIds, ContextWindowTrimmer.budgetFor(config)
        )
        val tokensPerPhoto = ImageLimits.tokensPerPhoto(config)
        fun estimate(message: ChatMessage): Int {
            val sent = message.attachments.filter { it.id !in omittedIds }
            val ownPhotos = sent.count { it.id in currentIds }
            if (ownPhotos <= maxImages) return estimateMessageTokens(listOf(message.copy(attachments = sent)), tokensPerPhoto)
            // The message being sent goes with at most the service's limit of images: extra photos go into grids,
            // or are read in parts first and arrive as notes.
            val withoutPhotos = estimateMessageTokens(listOf(message.copy(attachments = emptyList())), tokensPerPhoto)
            val notes = if (sendingThoseNow) PhotoReadingPlan.notesTokens(ownPhotos, maxImages) else 0
            return withoutPhotos + maxImages * tokensPerPhoto + notes
        }
        val (systems, turns) = routeTrimmed.partition { it.role == MessageRole.SYSTEM }
        val systemTokens = systems.sumOf { estimate(it).toLong() }
        var retainedTokens = systemTokens
        // Keep the newest question (and any following messages); drop oldest whole prefixes.
        val newestUser = turns.indexOfLast { it.role == MessageRole.USER }
        var keepFrom = if (newestUser >= 0) newestUser else turns.lastIndex.coerceAtLeast(0)
        for (index in keepFrom until turns.size) retainedTokens += estimate(turns[index]).toLong()
        while (keepFrom > 0) {
            val cost = estimate(turns[keepFrom - 1]).toLong()
            if (retainedTokens + cost > config.maxContextTokensBudget.toLong()) break
            keepFrom--
            retainedTokens += cost
        }
        while (keepFrom < newestUser && turns[keepFrom].role == MessageRole.ASSISTANT) {
            retainedTokens -= estimate(turns[keepFrom]).toLong()
            keepFrom++
        }
        var drop = keepFrom
        val dispatch = routeTrimmed.mapNotNull { message ->
            if (message.role != MessageRole.SYSTEM && drop > 0) {
                drop--
                return@mapNotNull null
            }
            // Earlier versions, billing records and coverage warnings belong only to the chat.
            if (message.spend.isEmpty() && message.otherVersions.isEmpty() && message.photoCoverage == null) message
            else message.copy(spend = emptyList(), otherVersions = emptyList(), versionIndex = 0, photoCoverage = null)
        }
        val droppedCount = sendable.size - dispatch.size
        if (droppedCount > 0) {
            // Same plain wording as the context meter label, so the banner and the footer never disagree in words.
            warnings += if (droppedCount == 1) {
                "Long chat: the oldest message isn't sent to this model. It stays in the chat."
            } else {
                "Long chat: the oldest $droppedCount messages aren't sent to this model. They stay in the chat."
            }
        }
        val retainedAttachments = dispatch.flatMap { it.attachments }.map { it.id }.toSet()
        val contextOmitted = allImages.filter { it.id !in retainedAttachments && it.id !in omittedIds }.map {
            it.copy(omittedFromRemote = true, omissionReason = "Older message trimmed to fit the model context. Original retained locally.")
        }
        val finalOmitted = omittedImages + contextOmitted
        val finalOmittedIds = finalOmitted.map { it.id }.toSet()
        val includedImages = allImages.filter { it.id !in finalOmittedIds }
        val includedTokensEstimate = retainedTokens.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

        val nonImageOrOversized = includedImages.filter {
            !it.mimeType.startsWith("image/") || it.sizeBytes > config.maxImageBytes
        }
        val unsupportedError = if (nonImageOrOversized.isNotEmpty()) {
            val first = nonImageOrOversized.first()
            ProviderError(
                category = ProviderErrorCategory.PREFLIGHT_BLOCKED,
                userMessage = "\"${first.displayName}\" can't be sent: it isn't a supported image, or it's bigger than " +
                    "${config.maxImageBytes / (1024 * 1024)} MB. The file is still saved on this phone.",
                technicalDetail = "mime=${first.mimeType}, sizeBytes=${first.sizeBytes}, max=${config.maxImageBytes}",
                sourceLayer = "preflight"
            )
        } else {
            null
        }

        val blockingError = unsupportedError ?: if (retainedTokens > config.maxContextTokensBudget.toLong()) {
            ProviderError(
                category = ProviderErrorCategory.PREFLIGHT_BLOCKED,
                userMessage = "This request is too large for the model to read at once (about $includedTokensEstimate " +
                    "tokens; the limit is ${config.maxContextTokensBudget}). Shorten the latest message or its instructions or remove attachments.",
                technicalDetail = "estimatedTokens=$includedTokensEstimate, budget=${config.maxContextTokensBudget}",
                sourceLayer = "preflight"
            )
        } else {
            null
        }

        val readingCoversSend = sendingThoseNow &&
            PhotoReadingPlan.needsReading(current.size, maxImages) &&
            PhotoReadingPlan.everyRoundFits(
                current.size, maxImages, tokensPerPhoto, config.maxContextTokensBudget
            ) && blockingError == null

        return PreflightAssessment(
            photoReadingCoversSend = readingCoversSend,
            estimatedInputTokens = includedTokensEstimate,
            totalImageCount = allImages.size,
            includedImages = includedImages,
            omittedImages = finalOmitted,
            omittedAttachmentIds = finalOmittedIds,
            warnings = warnings,
            blockingError = blockingError,
            currentPhotosNote = currentPhotosNote,
            dispatchMessages = dispatch,
            groupedAttachmentIds = groupedIds
        )
    }
}

