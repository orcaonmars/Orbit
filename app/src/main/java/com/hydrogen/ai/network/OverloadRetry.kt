package com.hydrogen.ai.network

import kotlinx.coroutines.delay

/**
 * Sends once and, if the provider was busy or rate-limited before anything reached the screen, waits and sends once
 * more ([RetryAfterPolicy] decides). [send] is given the stream callback to use, so this sees whether output started.
 * The wait is an ordinary suspending [pause]: pressing Stop cancels it and no second request is made.
 */
internal suspend fun sendWithOverloadRetry(
    onStreamDelta: suspend (StreamDelta) -> Unit,
    pause: suspend (millis: Long) -> Unit = { delay(it) },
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
            ChatDispatchResult.Failure(RetryAfterPolicy.withWaitExplained(failure.error, decision.waitSeconds))
        is RetryAfterPolicy.Decision.Retry -> {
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
private fun StreamDelta.carriesOutput(): Boolean =
    textDelta.isNotEmpty() || thinkingDelta.isNotEmpty() || toolCalls.isNotEmpty() || thoughtSignature != null || finishReason != null
