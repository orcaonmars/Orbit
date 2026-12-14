package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A raw server body cut for the technical detail must not end on half of an emoji. */
class TechnicalDetailEmojiCutTest {

    /** 399 plain characters, then an emoji whose two halves sit at 399 and 400, across the 400-character cut. */
    private val prefix = "Not JSON. ".repeat(40).take(399)
    private val body = prefix + "😀" + " and more text after the cut."

    private fun assertWholeCut(detail: String?) {
        assertTrue("half an emoji was kept: $detail", detail.orEmpty().lastOrNull()?.isHighSurrogate() != true)
        assertEquals(prefix, detail)
    }

    @Test
    fun anthropicUnreadableReplyKeepsWholeCharacters() {
        val reply = HttpAnthropicMessagesBackend.parseCompleteReply(body, null)
        assertWholeCut(reply.unreadable)
    }

    @Test
    fun openAiResponsesUnreadableReplyKeepsWholeCharacters() {
        val result = OpenAiResponsesProtocol.finishJsonBody(body, "m", false, null)
        assertWholeCut((result as ChatDispatchResult.Failure).error.technicalDetail)
    }

    @Test
    fun chatCompletionsUnreadableReplyKeepsWholeCharacters() = runBlocking {
        val result = SseStreamReader.handleSuccessBody(
            code = 200,
            contentType = "application/json",
            openBody = { ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)) },
            useStream = false,
            model = "m",
            usedVision = false,
            sourceLayer = "relay",
            onStreamDelta = { }
        )
        assertWholeCut((result as ChatDispatchResult.Failure).error.technicalDetail)
    }

    @Test
    fun wifiServerWithoutAModelListKeepsWholeCharacters() = runBlocking {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        Thread {
            try {
                server.accept().use { socket ->
                    socket.soTimeout = 10_000
                    val input = BufferedInputStream(socket.getInputStream())
                    var tail = 0
                    while (tail != 0x0D0A0D0A) {
                        val b = input.read()
                        if (b == -1) break
                        tail = (tail shl 8) or b
                    }
                    val out = socket.getOutputStream()
                    out.write(
                        ("HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\n" +
                            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII)
                    )
                    out.write(bytes)
                    out.flush()
                }
            } catch (_: IOException) {
            }
        }.apply { isDaemon = true; start() }
        server.use {
            val backend = HttpGeminiHydrogenRelayBackend(
                connectTimeoutMs = 10_000,
                readTimeoutMs = 10_000,
                lanDialAddress = { byteArrayOf(127, 0, 0, 1) }
            )
            val config = RelayConfig(
                ProviderRoute.GEMINI_HYDROGEN_RELAY,
                "http://192.168.77.10:${server.localPort}",
                "qwen3-8b",
                streamingEnabled = false
            )
            val result = backend.checkHealth(config, null)
            assertWholeCut((result as RelayHealthResult.Failure).error.technicalDetail)
        }
    }
}
