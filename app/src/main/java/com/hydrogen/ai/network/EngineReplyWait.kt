package com.hydrogen.ai.network

import com.orbit.engine.EngineWire
import kotlinx.coroutines.withTimeoutOrNull

// CPU-only model load and prompt prefill can be silent on a slower phone. Once output starts,
// the ordinary inactivity deadline applies between chunks, not to the whole reply.
private const val STARTUP_MS = 10 * 60_000L
private const val IDLE_MS = 2 * 60_000L

internal suspend fun <T : Any> awaitEngineReply(
    operation: Int,
    hasOutput: Boolean,
    receiveMatching: suspend () -> T?
): T? {
    val starting = operation == EngineWire.LOAD || (operation == EngineWire.GENERATE && !hasOutput)
    return withTimeoutOrNull(if (starting) STARTUP_MS else IDLE_MS) {
        // Late replies for other request IDs are discarded without buying a fresh deadline.
        var reply = receiveMatching()
        while (reply == null) reply = receiveMatching()
        reply
    }
}
