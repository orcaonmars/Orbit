package com.hydrogen.ai.ui

/** Keeps explicit reading position separate from changes in the streamed message's height. */
internal object ChatScrollPolicy {
    fun remaining(replyBottom: Int, endSpacing: Int, viewportEnd: Int): Int =
        (replyBottom + endSpacing - viewportEnd).coerceAtLeast(0)

    fun afterUserScroll(following: Boolean, towardHistory: Boolean, atEnd: Boolean): Boolean = when {
        towardHistory -> false
        atEnd -> true
        else -> following
    }

    fun shouldFollow(following: Boolean, sentNewMessage: Boolean, flippedVersion: Boolean): Boolean =
        !flippedVersion && (following || sentNewMessage)
}
