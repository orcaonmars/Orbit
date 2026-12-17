package com.hydrogen.ai.network

import com.hydrogen.ai.companion.AskPcProposals
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RelayConfig
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A fresh instance for every edit, including a change away and back during a review. */
internal class RelayPlan(targets: List<RelayTarget>, val carry: RelayCarry) {
    val order = targets.toList()
}

internal class RelayPreview(
    val offer: ProviderRelayTurn.Offer,
    val carry: RelayCarry,
    val payload: RelayPayload
)

internal class RelayOutcome(val config: RelayConfig, val result: ChatDispatchResult)

/**
 * One regular chat turn, never a retry, comparison or tool execution. The caller owns the primary
 * photo preparation. A destination is passed a new text request only after a one-use local review.
 * No saved key or original network request is available to the handoff builder.
 */
internal class ProviderRelayDispatch(private val cooldowns: RelayCooldowns) {
    suspend fun send(
        selected: RelayConfig,
        chat: Conversation,
        currentPlan: () -> RelayPlan?,
        primary: suspend ((PhotoBatchReader.Outcome.Ready) -> Unit, suspend (StreamDelta) -> Unit) -> ChatDispatchResult,
        review: suspend (RelayPreview) -> Boolean,
        alternate: suspend (RelayPreview, ChatDispatchRequest, RelayConfig, suspend (StreamDelta) -> Unit) -> ChatDispatchResult,
        onDelta: suspend (StreamDelta) -> Unit
    ): RelayOutcome? {
        currentCoroutineContext().ensureActive()
        // A null return means the ordinary, single-connection path should handle this turn.
        val plan = currentPlan() ?: return null
        val turn = ProviderRelayTurn.create(ChatConnectionPreference.capture(selected), plan.order, cooldowns,
            privateTurn = chat.temporary || chat.projectId != null || selected.webSearchEnabled) ?: return null
        var notes: PhotoBatchReader.Outcome.Ready? = null
        var config = selected
        var output = Attempt()
        var continuation = ""
        try {
            var result = if (turn.begin()) {
                output.capture(onDelta) { receive -> primary({ notes = it }, receive) }
            } else {
                blocked("This connection is still waiting. Try later or choose another connection.")
            }
            while (true) {
                currentCoroutineContext().ensureActive()
                if (continuation.isNotEmpty()) {
                    // A failed continuation never starts a second continuation or restarts the answer.
                    if (result is ChatDispatchResult.Failure) turn.rejected(result.error, result.unsafeToRepeat || output.unsafe)
                    if (output.unsafe && result is ChatDispatchResult.Success) return RelayOutcome(config, interrupted())
                    return RelayOutcome(config, complete(continuation, result))
                }
                val failure = result as? ChatDispatchResult.Failure ?: return RelayOutcome(config, result)
                val offer = turn.proposal() ?: turn.rejected(failure.error, failure.unsafeToRepeat || output.unsafe)
                    ?: return RelayOutcome(config, failure)
                if (currentPlan() !== plan) return RelayOutcome(config, failure)
                val prefix = output.text.toString()
                val payload = withContext(Dispatchers.Default) {
                    RelayPayload.prepare(chat, plan.carry, notes, prefix)
                } ?: return RelayOutcome(config, failure)
                val next = offer.to.config() ?: return RelayOutcome(config, failure)
                val request = withContext(Dispatchers.Default) {
                    if (!payload.fits(offer.to)) null
                    else payload.request(offer.to, UUID.randomUUID().toString(), selected.streamingEnabled)
                } ?: return RelayOutcome(config, blocked(
                    "The selected history won't fit the next model. Try a lighter handoff or choose a larger model."
                ))
                currentCoroutineContext().ensureActive()
                val preview = RelayPreview(offer, plan.carry, payload)
                if (currentPlan() !== plan || !review(preview)) return RelayOutcome(config, failure)
                currentCoroutineContext().ensureActive()
                if (currentPlan() !== plan || turn.accept(offer, plan.order) == null) return RelayOutcome(config, failure)

                config = next
                continuation = prefix
                output = Attempt()
                // Don't play or append a second copy of the partial answer while the continuation arrives.
                val forward: suspend (StreamDelta) -> Unit = if (prefix.isEmpty()) onDelta else { _ -> }
                result = output.capture(forward) { receive -> alternate(preview, request, next, receive) }
            }
        } finally {
            turn.stop()
        }
    }

    /** Only bounded visible text from a known rejection can become an interrupted reply. */
    private class Attempt {
        val text = StringBuilder()
        var unsafe = false
        @Volatile private var closed = false

        suspend fun capture(
            forward: suspend (StreamDelta) -> Unit,
            send: suspend (suspend (StreamDelta) -> Unit) -> ChatDispatchResult
        ): ChatDispatchResult = try {
            send { delta ->
                if (!closed) {
                    currentCoroutineContext().ensureActive()
                    if (delta.thinkingDelta.isNotEmpty() || delta.thoughtSignature != null ||
                        delta.toolCalls.isNotEmpty() || delta.finishReason != null ||
                        delta.textDelta.length > RelayPayload.MAX_PARTIAL_CHARS - text.length) unsafe = true
                    if (!unsafe) text.append(delta.textDelta)
                    forward(delta)
                }
            }
        } finally {
            closed = true
        }
    }

    private fun complete(prefix: String, result: ChatDispatchResult): ChatDispatchResult {
        if (result !is ChatDispatchResult.Success) return result
        val metadata = result.turnMetadata
        val answer = result.assistantText
        // Some adapters provide only a finish reason for a tool call, filter or truncation.
        if (metadata?.finishReason?.lowercase() !in setOf(null, "stop", "end_turn", "stop_sequence") ||
            metadata?.isTruncated == true || !metadata?.toolCalls.isNullOrEmpty() ||
            metadata?.webSearch != null || metadata?.thoughtSignature != null || metadata?.thinkingSummary != null ||
            AskPcProposals.displayText(answer) != answer) return interrupted()
        val suffix = when {
            answer.startsWith(prefix) -> answer.drop(prefix.length)
            prefix.endsWith(answer) -> ""
            else -> answer.drop(overlap(prefix, answer))
        }
        val joined = prefix + suffix
        if (suffix.isBlank() || AskPcProposals.displayText(joined) != joined) return interrupted()
        return result.copy(assistantText = joined)
    }

    // Linear suffix/prefix overlap. Never eat an incidental shared letter at a word boundary.
    private fun overlap(prefix: String, answer: String): Int {
        val size = minOf(prefix.length, answer.length)
        if (size < 8) return 0
        val matched = IntArray(size)
        var count = 0
        for (i in 1 until size) {
            while (count > 0 && answer[i] != answer[count]) count = matched[count - 1]
            if (answer[i] == answer[count]) count++
            matched[i] = count
        }
        count = 0
        for (i in prefix.length - size until prefix.length) {
            while (count > 0 && prefix[i] != answer[count]) count = matched[count - 1]
            if (prefix[i] == answer[count]) count++
        }
        return if (count >= 8) count else 0
    }

    private fun interrupted() = ChatDispatchResult.Failure(ProviderError(ProviderErrorCategory.INTERRUPTED,
        userMessage = "The second model didn't finish this reply. The original text is still here."))

    private fun blocked(message: String) = ChatDispatchResult.Failure(ProviderError(
        ProviderErrorCategory.PREFLIGHT_BLOCKED, userMessage = message
    ))
}
