package com.hydrogen.ai.ui

/** Keeps explicit reading position separate from changes in the streamed message's height. */
internal object ChatScrollPolicy {
    fun remaining(replyBottom: Int, endSpacing: Int, viewportEnd: Int): Int =
        (replyBottom + endSpacing - viewportEnd).coerceAtLeast(0)

    /** This close to the end, scrolling towards it follows the reply again. */
    const val NEAR_END_DP = 60

    fun afterUserScroll(following: Boolean, towardHistory: Boolean, atEnd: Boolean): Boolean = when {
        towardHistory -> false
        atEnd -> true
        else -> following
    }

    fun shouldFollow(following: Boolean, sentNewMessage: Boolean, flippedVersion: Boolean): Boolean =
        !flippedVersion && (following || sentNewMessage)
}
