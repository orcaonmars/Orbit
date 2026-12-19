package com.hydrogen.ai.network

import java.io.ByteArrayInputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** #173: a short status page from a local server is not an empty reply. */
class ShortStatusPageTest {
    private suspend fun reply(body: String, type: String = "text/html", stream: Boolean = true) =
        (SseStreamReader.handleSuccessBody(
            200, type, { ByteArrayInputStream(body.toByteArray()) }, stream, "gemma-4", false, "test", {}
        ) as ChatDispatchResult.Failure).error.userMessage

    @Test fun aShortStatusPageGetsTheUnreadableReplyGuidance() = runTest {
        for (page in listOf("<html>Offline</html>", "<h1>Offline</h1>", "<html></html>", "Offline")) {
            for (type in listOf("text/html", "application/json", "text/plain")) {
                for (stream in listOf(true, false)) {
                    assertEquals("$page as $type", SseStreamReader.unreadableReplyMessage(null), reply(page, type, stream))
                }
            }
        }
    }

    @Test fun aValidResponseObjectWithNoAnswerIsStillAnEmptyReply() = runTest {
        for (body in listOf("{}", """{"choices":[]}""", """{"choices":[{"message":{"role":"assistant","content":""}}]}""", "[]")) {
            assertEquals(body, SseStreamReader.emptyReplyMessage(null), reply(body, "application/json", stream = false))
        }
    }
}
