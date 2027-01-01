package com.hydrogen.ai.network

import kotlinx.coroutines.delay

/**
 * Sends once and, if the provider was busy or rate-limited before anything reached the screen, waits and sends once
 * more ([RetryAfterPolicy] decides). [send] is given the stream callback to use, so this sees whether output started.
 * The wait is an ordinary suspending [pause]: pressing Stop cancels it and no second request is made.
 *
 * A busy error inside a reply that had already begun is not sent again, because the service may charge for both. Only
 * the user's own server ([ownServer]) is, since that costs nothing. With [resend] off, nothing is sent again here.
 */
internal suspend fun sendWithOverloadRetry(
    onStreamDelta: suspend (StreamDelta) -> Unit,
    pause: suspend (millis: Long) -> Unit = { delay(it) },
    ownServer: Boolean = false,
    resend: Boolean = true,
    send: suspend (onStreamDelta: suspend (StreamDelta) -> Unit) -> ChatDispatchResult
): ChatDispatchResult {
    var outputStarted = false
    val tracked: suspend (StreamDelta) -> Unit = { delta ->
        if (delta.carriesOutput()) outputStarted = true
        onStreamDelta(delta)
    }
    val first = send(tracked)
    val failure = first as? ChatDispatchResult.Failure ?: return first
    if (failure.unsafeToRepeat) return first
    return when (val decision = RetryAfterPolicy.decide(failure.error, outputStarted)) {
        RetryAfterPolicy.Decision.NoRetry -> first
        is RetryAfterPolicy.Decision.WaitTooLong ->
            failure.copy(error = RetryAfterPolicy.withWaitExplained(failure.error, decision.waitSeconds))
        is RetryAfterPolicy.Decision.Retry -> {
            if (!resend || (failure.started && !ownServer)) return first
            // Say why the reply is quiet, so a long wait doesn't read as a hang.
            onStreamDelta(StreamDelta(notice = RetryAfterPolicy.waitNotice(decision.waitSeconds)))
            pause(decision.waitSeconds * 1_000L)
            when (val second = send(onStreamDelta)) {
                is ChatDispatchResult.Failure ->
                    second.copy(error = RetryAfterPolicy.afterRetry(second.error, decision.waitSeconds))
                else -> second
            }
        }
    }
}

/** Anything the person could see or that later turns depend on: text, thinking, tool calls or a thought signature. */
internal fun StreamDelta.carriesOutput(): Boolean =
    textDelta.isNotEmpty() || thinkingDelta.isNotEmpty() || toolCalls.isNotEmpty() || thoughtSignature != null || finishReason != null
