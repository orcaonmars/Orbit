package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderErrorCategory
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The real connection against a local server. */
class LiveLineTest {
    private val server = MockWebServer()
    private val events = LinkedBlockingQueue<LiveLine.Event>()
    private val heard = LinkedBlockingQueue<String>()
    @Volatile private var service: WebSocket? = null

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private fun next() = events.poll(60, TimeUnit.SECONDS) ?: error("Nothing arrived")
    private fun dial() = OpenAiLiveDial(server.url("/v1/realtime").toString()).open("some-model", "the-key") { events += it }
    private fun answer() = server.enqueue(MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) { service = webSocket }
        override fun onMessage(webSocket: WebSocket, text: String) { heard += text; webSocket.send("re: $text") }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { heard += "closed $code"; webSocket.close(code, null) }
    }).build())

    @Test fun sendsTheKeyInTheHeaderAndTalksBothWays() {
        answer()
        val line = dial()
        assertEquals(LiveLine.Event.Open, next())
        assertTrue(line.send("hello"))
        assertEquals(LiveLine.Event.Message("re: hello"), next())
        val request = server.takeRequest()
        assertEquals("Bearer the-key", request.headers["Authorization"])
        assertEquals("/v1/realtime?model=some-model", request.target)
        assertEquals("hello", heard.poll(60, TimeUnit.SECONDS))
        line.close()
        assertEquals("closed 1000", heard.poll(60, TimeUnit.SECONDS))
        // Closing it here says nothing: the caller already knows.
        assertNull(events.poll(300, TimeUnit.MILLISECONDS))
    }

    @Test fun aRefusedKeyIsExplained() {
        server.enqueue(MockResponse.Builder().code(401).body("""{"error":{"code":"invalid_api_key","message":"Incorrect API key"}}""").build())
        dial()
        val error = (next() as LiveLine.Event.Closed).error!!
        assertEquals(401, error.httpStatus)
        assertTrue(error.userMessage, "OpenAI" in error.userMessage && "the-key" !in error.userMessage + error.technicalDetail)
    }

    @Test fun theKeyNeverFollowsARedirect() {
        val other = MockWebServer().apply { start() }
        server.enqueue(MockResponse.Builder().code(307).addHeader("Location", other.url("/").toString()).build())
        dial()
        assertTrue((next() as LiveLine.Event.Closed).error != null)
        assertEquals(0, other.requestCount)
        other.close()
    }

    @Test fun tellsANormalEndFromABrokenOne() {
        answer(); answer()
        dial(); next()
        until { service != null }
        service!!.close(1000, null)
        assertEquals(LiveLine.Event.Closed(null), next())
        service = null
        dial(); next()
        until { service != null }
        service!!.close(1011, "trouble")
        assertEquals(ProviderErrorCategory.UNKNOWN_PROTOCOL, (next() as LiveLine.Event.Closed).error?.category)
    }

    private fun until(ready: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
        while (!ready()) { check(System.nanoTime() < end); Thread.sleep(5) }
    }
}
