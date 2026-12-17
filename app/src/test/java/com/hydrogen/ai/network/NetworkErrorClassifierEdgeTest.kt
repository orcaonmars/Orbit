package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderErrorCategory
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkErrorClassifierEdgeTest {

    @Test
    fun hostedServiceIsNamedByServiceAndLookupFailureSaysLookUp() {
        val error = NetworkErrorClassifier.classify(
            UnknownHostException("api.example.com"), "https://api.example.com/v1", "OpenAI"
        )
        assertEquals(ProviderErrorCategory.NETWORK_TIMEOUT, error.category)
        assertEquals(NetworkErrorClassifier.DNS, error.sourceLayer)
        assertEquals(
            "Orbit couldn't look up OpenAI. Check that this phone is online, then try again.",
            error.userMessage
        )
        assertEquals("UnknownHostException: api.example.com", error.technicalDetail)
    }

    @Test
    fun ownServerIsNamedByHostAndLookupFailureMentionsSpelling() {
        val error = NetworkErrorClassifier.classify(
            UnknownHostException("my-box.example"), "https://my-box.example:8443/v1", null
        )
        assertEquals(
            "Orbit couldn't find my-box.example. Check that this phone is online and the address is spelled right.",
            error.userMessage
        )
    }

    @Test
    fun forChatAppendsSavedNote() {
        val error = NetworkErrorClassifier.classify(
            SocketTimeoutException("timeout"), "https://api.example.com", "Groq", forChat = true
        )
        assertEquals(NetworkErrorClassifier.TIMEOUT, error.sourceLayer)
        assertEquals(
            "Groq took too long to answer. Try again, or pick a smaller model. Your message is saved.",
            error.userMessage
        )
    }

    @Test
    fun unnamedServerWithoutHostStartsWithCapitalThe() {
        val timeout = NetworkErrorClassifier.classify(SocketTimeoutException(), "", null)
        assertEquals("The server took too long to answer. Try again, or pick a smaller model.", timeout.userMessage)
        // A null exception message leaves no dangling colon.
        assertEquals("SocketTimeoutException", timeout.technicalDetail)

        val refused = NetworkErrorClassifier.classify(ConnectException("refused"), "not a url at all", null)
        assertEquals(NetworkErrorClassifier.REFUSED, refused.sourceLayer)
        assertEquals("The server refused the connection. Check the address, or try again in a moment.", refused.userMessage)
    }

    @Test
    fun theServerStaysLowercaseInTheMiddleOfASentence() {
        val other = NetworkErrorClassifier.classify(IOException("reset"), "", null)
        assertEquals(NetworkErrorClassifier.OTHER, other.sourceLayer)
        assertEquals("Orbit couldn't reach the server. Check your connection, then try again.", other.userMessage)

        val tls = NetworkErrorClassifier.classify(SSLException("bad cert"), "", null)
        assertEquals("The secure connection to the server failed. Check the phone's date and time, and try another network.", tls.userMessage)
    }

    @Test
    fun droppedConnectionToOwnServerOverUsbSaysNothingAnswered() {
        // adb reverse accepts the socket, then drops it when the PC's server is stopped.
        val dropped = NetworkErrorClassifier.classify(IOException("unexpected end of stream"), "http://127.0.0.1:1234/v1", null)
        assertEquals(NetworkErrorClassifier.REFUSED, dropped.sourceLayer)
        assertEquals("Nothing answered at 127.0.0.1. Check that the server is running and that this phone can reach it.", dropped.userMessage)
    }

    @Test
    fun refusedOwnLocalServerSaysNothingAnswered() {
        val local = NetworkErrorClassifier.classify(ConnectException("Connection refused"), "http://127.0.0.1:1234/v1", null)
        assertEquals(
            "Nothing answered at 127.0.0.1. Check that the server is running and that this phone can reach it.",
            local.userMessage
        )
        // The same local address under a named service keeps the generic refused wording.
        val named = NetworkErrorClassifier.classify(ConnectException("Connection refused"), "http://127.0.0.1:1234/v1", "LM Studio")
        assertEquals("LM Studio refused the connection. Check the address, or try again in a moment.", named.userMessage)
        // A public https server is not the user's own private server.
        val remote = NetworkErrorClassifier.classify(ConnectException("Connection refused"), "https://models.example.org", null)
        assertEquals("models.example.org refused the connection. Check the address, or try again in a moment.", remote.userMessage)
    }

    @Test
    fun noRouteToHostIsUnreachable() {
        val error = NetworkErrorClassifier.classify(NoRouteToHostException("No route"), "http://192.168.1.20:1234", null)
        assertEquals(NetworkErrorClassifier.UNREACHABLE, error.sourceLayer)
        assertEquals(
            "This phone can't reach 192.168.1.20 from this network. Check the Wi-Fi or the address.",
            error.userMessage
        )
    }

    @Test
    fun subclassesFollowTheirParentType() {
        val handshake = SSLHandshakeException("handshake")
        assertEquals(NetworkErrorClassifier.TLS, NetworkErrorClassifier.classify(handshake, "", "X").sourceLayer)
        assertFalse(NetworkErrorClassifier.isRetryable(handshake))
        assertNull(NetworkErrorClassifier.retryCategory(handshake))

        // InterruptedIOException is SocketTimeoutException's parent, not a timeout itself.
        val interrupted = InterruptedIOException("interrupted")
        assertEquals(NetworkErrorClassifier.OTHER, NetworkErrorClassifier.classify(interrupted, "", "X").sourceLayer)
        assertTrue(NetworkErrorClassifier.isRetryable(interrupted))
        assertEquals(NetworkErrorClassifier.RetryCategory.OTHER, NetworkErrorClassifier.retryCategory(interrupted))
    }

    @Test
    fun technicalDetailIsRedacted() {
        val error = NetworkErrorClassifier.classify(
            IOException("rejected Bearer abcdefgh12345"), "https://api.example.com", "OpenAI"
        )
        assertFalse(error.technicalDetail.contains("abcdefgh12345"))
        assertTrue(error.technicalDetail.startsWith("IOException: rejected Bearer "))
        assertTrue(error.technicalDetail.contains(SecretRedactor.HIDDEN))
    }

    @Test
    fun hostOfTrimsAndFailsQuietly() {
        assertEquals("Example.com", NetworkErrorClassifier.hostOf("  https://Example.com/v1  "))
        assertEquals("host.example", NetworkErrorClassifier.hostOf("https://user@host.example:8080/x"))
        assertEquals("", NetworkErrorClassifier.hostOf(""))
        assertEquals("", NetworkErrorClassifier.hostOf("not a url at all"))
        assertEquals("", NetworkErrorClassifier.hostOf("relative/path"))
    }
}
