package com.hydrogen.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatScrollPolicyTest {
    @Test fun followConsumesOnlyNewlyVisibleLinesAndNeverMovesBackwards() {
        assertEquals(0, ChatScrollPolicy.remaining(100, 32, 500))
        assertEquals(0, ChatScrollPolicy.remaining(468, 32, 500))
        assertEquals(27, ChatScrollPolicy.remaining(495, 32, 500))
        assertEquals(75, ChatScrollPolicy.remaining(543, 32, 500))
    }

    @Test fun readingHistoryPausesStreamingFollow() {
        val following = ChatScrollPolicy.afterUserScroll(true, towardHistory = true, atEnd = false)
        assertFalse(ChatScrollPolicy.shouldFollow(following, sentNewMessage = false, flippedVersion = false))
    }

    @Test fun returningToEndResumesFollow() {
        assertTrue(ChatScrollPolicy.afterUserScroll(false, towardHistory = false, atEnd = true))
        assertFalse(ChatScrollPolicy.afterUserScroll(false, towardHistory = false, atEnd = false))
    }

    @Test fun aNewUserMessageFollowsEvenWhenReadingHistory() {
        assertTrue(ChatScrollPolicy.shouldFollow(false, sentNewMessage = true, flippedVersion = false))
    }

    @Test fun versionNavigationNeverJumpsEvenWhenBranchChangesUserMessage() {
        assertFalse(ChatScrollPolicy.shouldFollow(true, sentNewMessage = true, flippedVersion = true))
    }

    @Test fun streamedUpdatesFollowOnlyWhenAttached() {
        assertTrue(ChatScrollPolicy.shouldFollow(true, sentNewMessage = false, flippedVersion = false))
        assertFalse(ChatScrollPolicy.shouldFollow(false, sentNewMessage = false, flippedVersion = false))
    }

    @Test fun scrollingTowardHistoryDetachesEvenWhileStillAtEnd() {
        assertFalse(ChatScrollPolicy.afterUserScroll(true, towardHistory = true, atEnd = true))
        assertFalse(ChatScrollPolicy.afterUserScroll(false, towardHistory = true, atEnd = true))
        assertTrue(ChatScrollPolicy.afterUserScroll(false, towardHistory = false, atEnd = true))
    }
}
