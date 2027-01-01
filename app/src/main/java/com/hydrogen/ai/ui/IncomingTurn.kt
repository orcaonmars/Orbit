package com.hydrogen.ai.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.ui.theme.OrbitTheme

/** Bounded history marker, not a second copy of the transcript. */
private class Tail(var count: Int, var id: String?)

/** One transition per appended turn, owned by the chat, never by a recycled lazy row. */
internal class IncomingTurn(val first: Int, val layer: Modifier) {
    companion object {
        val None = IncomingTurn(Int.MAX_VALUE, Modifier)
    }
}

internal fun Modifier.turnArrival(turn: IncomingTurn, index: Int): Modifier =
    if (index >= turn.first) then(turn.layer) else this

@Composable
internal fun rememberIncomingTurn(chatId: String?, messages: List<ChatMessage>, sending: Boolean): IncomingTurn {
    val motion = OrbitTheme.motion
    val count = messages.size
    val id = messages.lastOrNull()?.id
    val tail = remember(chatId) { Tail(count, id) }
    // A stream keeps replacing the last message's text. Only changing its ID or count can
    // start a new arrival. Loading a chat, restoring a branch and reopening history stay still.
    val first = remember(chatId, count, id) {
        if (sending && !motion.reduced && count - tail.count in 1..2 &&
            (tail.count == 0 || messages[tail.count - 1].id == tail.id)
        ) tail.count else null
    }
    SideEffect {
        tail.count = count
        tail.id = id
    }
    if (first == null) return IncomingTurn.None
    val layer = key(chatId, count, id) { Modifier.orbitLift(spec = motion.arrival()) }
    return if (layer === Modifier) IncomingTurn.None else remember(first, layer) { IncomingTurn(first, layer) }
}
