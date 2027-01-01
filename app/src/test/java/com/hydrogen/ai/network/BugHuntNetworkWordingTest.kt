package com.hydrogen.ai.network

import com.hydrogen.ai.model.EmulatorHostRule
import java.io.ByteArrayInputStream
import java.net.ConnectException
import java.net.UnknownHostException
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regressions from the December 18 bug hunt, found by running the app against a failing local server. */
class BugHuntNetworkWordingTest {
    @get:org.junit.Rule val emulatorHost = EmulatorHostRule()
    @After fun online() { NetworkErrorClassifier.deviceOffline = { false } }

    @Test fun anOfflinePhoneIsNamedInsteadOfBlamingTheServer() {
        NetworkErrorClassifier.deviceOffline = { true }
        for ((error, url, service) in listOf(
            Triple(ConnectException("refused"), "http://10.0.2.2:1234/v1", null),
            Triple(UnknownHostException("api.openai.com"), "https://api.openai.com/v1", "OpenAI")
        )) {
            val result = NetworkErrorClassifier.classify(error, url, service, forChat = true)
            assertEquals(NetworkErrorClassifier.OFFLINE, result.sourceLayer)
            assertEquals(NetworkErrorClassifier.OFFLINE_MESSAGE + " Your message is saved.", result.userMessage)
        }
    }

    @Test fun aUsbTunnelStillWorksOfflineSoItKeepsTheServerMessage() {
        NetworkErrorClassifier.deviceOffline = { true }
        val result = NetworkErrorClassifier.classify(ConnectException("refused"), "http://127.0.0.1:1234/v1", null)
        assertEquals(NetworkErrorClassifier.REFUSED, result.sourceLayer)
        assertTrue(result.userMessage, result.userMessage.startsWith("Nothing answered at 127.0.0.1."))
    }

    @Test fun aBrokenOfflineCheckFallsBackToTheUsualMessage() {
        NetworkErrorClassifier.deviceOffline = { error("no connectivity service") }
        val result = NetworkErrorClassifier.classify(ConnectException("refused"), "http://10.0.2.2:1234/v1", null)
        assertEquals(NetworkErrorClassifier.REFUSED, result.sourceLayer)
    }

    @Test fun aWebPageInsteadOfAReplyIsNotCalledEmpty() = runTest {
        val result = SseStreamReader.handleSuccessBody(
            200, "application/json", { ByteArrayInputStream("<html>proxy error</html>".toByteArray()) },
            false, "gemma-4", false, "test", {}
        ) as ChatDispatchResult.Failure
        assertEquals(SseStreamReader.unreadableReplyMessage(null), result.error.userMessage)
        assertTrue(result.error.userMessage.startsWith("The server sent back something that isn't a reply"))
    }

    @Test fun anEmptyJsonObjectIsStillAnEmptyReply() = runTest {
        val result = SseStreamReader.handleSuccessBody(
            200, "application/json", { ByteArrayInputStream("{}".toByteArray()) },
            false, "gemma-4", false, "test", {}, serviceName = "OpenAI"
        ) as ChatDispatchResult.Failure
        assertEquals(SseStreamReader.emptyReplyMessage("OpenAI"), result.error.userMessage)
    }
}
