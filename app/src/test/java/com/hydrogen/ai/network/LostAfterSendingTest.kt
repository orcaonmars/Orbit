package com.hydrogen.ai.network

import com.hydrogen.ai.model.ErrorExplainer
import com.hydrogen.ai.model.ErrorLog
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RequestStep
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The main line of a lost connection says what the recorded step proves, for a hosted service and an own server. */
class LostAfterSendingTest {
    private val hosted = "https://api.example.com"
    private val own = "http://127.0.0.1:1234"
    private val saved = " Your message is saved."

    /** Fails at [step]; nothing here opens a connection. */
    private class Fake(address: String, private val step: RequestStep, private val failure: IOException) : HttpURLConnection(URL(address)) {
        override fun connect() { if (step == RequestStep.CONNECTING) throw failure }
        override fun getOutputStream(): OutputStream = if (step == RequestStep.CONNECTED) object : OutputStream() {
            override fun write(b: Int) = throw failure
        } else ByteArrayOutputStream()
        override fun getResponseCode(): Int = if (step == RequestStep.SENT) throw failure else 200
        override fun disconnect() = Unit
        override fun usingProxy() = false
    }

    private fun lost(address: String, step: RequestStep, failure: IOException = SocketException("Unexpected end of file")): ProviderError {
        val steps = RequestSteps()
        try {
            Fake(address, step, failure).postOnce(ByteArray(8), steps)
            // The reply's body broke off instead.
            throw failure
        } catch (e: IOException) {
            val service = if (address == hosted) "Example" else null
            val result = ChatDispatchResult.Failure(NetworkErrorClassifier.classify(e, address, service, forChat = true)).at(steps)
            val reached = step == RequestStep.SENT || step == RequestStep.REPLY_STARTED
            assertEquals("$address $step", address == hosted && reached, (result as ChatDispatchResult.Failure).mayBeCharged)
            return result.error.also { assertEquals(step, it.lastStep) }
        }
    }

    private fun today(address: String) = NetworkErrorClassifier.classify(
        SocketException("Unexpected end of file"), address, if (address == hosted) "Example" else null, forChat = true).userMessage

    @Test fun beforeTheRequestIsKnownToBeSentTheTextStaysAsItWas() {
        for (address in listOf(hosted, own)) {
            for (step in listOf(RequestStep.CONNECTING, RequestStep.CONNECTED)) {
                assertEquals(today(address), lost(address, step).userMessage)
            }
            val unrecorded = NetworkErrorClassifier.classify(IOException("x"), address, null, forChat = true)
            assertEquals(unrecorded, NetworkErrorClassifier.afterSending(unrecorded, hosted = address == hosted))
        }
        assertTrue(today(own).startsWith("Nothing answered at 127.0.0.1."))
    }

    private val sent = "Your message was sent, but the connection ended before a reply arrived."
    private val begun = "The reply started, but the connection ended before it was complete."
    private val counts = " The service may still count it."

    @Test fun afterTheRequestWasSentItSaysHowFarItGot() {
        for ((step, text) in listOf(RequestStep.SENT to sent, RequestStep.REPLY_STARTED to begun)) {
            for (failure in listOf(SocketException("Connection reset"), javax.net.ssl.SSLException("Read error"))) {
                assertEquals(text + counts + saved, lost(hosted, step, failure).userMessage)
                assertEquals(text + saved, lost(own, step, failure).userMessage)
            }
        }
    }

    @Test fun theAdviceFitsTheStep() {
        fun advice(address: String, step: RequestStep) = lost(address, step).let { error ->
            val service = if (address == hosted) "Example" else null
            val card = ErrorExplainer.steps(error, service, ownServer = address == own)
            // The saved error log gives the same advice as the card.
            assertEquals(card, ErrorExplainer.steps(ErrorLog.entryFor("e", error, 1L, service, address, "m")))
            card
        }
        val wait = "Wait a moment, then tap Try again."
        assertEquals(listOf(wait, "If it keeps failing, check that the server is still running."), advice(own, RequestStep.SENT))
        assertEquals(listOf(wait, "Or pick a smaller model."), advice(own, RequestStep.REPLY_STARTED))
        for (step in listOf(RequestStep.SENT, RequestStep.REPLY_STARTED)) {
            assertEquals(listOf("Check your connection.", "Then tap Try again."), advice(hosted, step))
        }
        assertTrue(advice(own, RequestStep.CONNECTING).any { it.contains("server is running") })
    }

    @Test fun aFailedPhotoReadingSaysOnlyOnceThatItMayCount() {
        val error = lost(hosted, RequestStep.SENT)
        val where = " This happened while Orbit was reading photos 1 to 20 of 60."
        fun shown(tail: String) = NetworkErrorClassifier.countedOnce(
            ChatDispatchResult.Failure(error.copy(userMessage = error.userMessage + tail))).error.userMessage
        assertEquals(sent + saved + " " + PhotoBatchReader.MAY_STILL_COUNT + where, shown(" " + PhotoBatchReader.MAY_STILL_COUNT + where))
        assertEquals(error.userMessage + where, shown(where))
    }

    @Test fun aSlowReplyIsNotALostConnection() {
        val slow = lost(hosted, RequestStep.SENT, SocketTimeoutException("Read timed out"))
        assertTrue(slow.userMessage, slow.userMessage.startsWith("Example took too long to answer."))
        val status = ProviderError(ProviderErrorCategory.NETWORK_TIMEOUT, 504, "Gateway", sourceLayer = NetworkErrorClassifier.OTHER,
            lastStep = RequestStep.REPLY_STARTED)
        assertFalse(NetworkErrorClassifier.lostAfterSending(status))
    }
}
