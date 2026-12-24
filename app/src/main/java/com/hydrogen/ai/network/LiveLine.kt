package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** One open connection to a live speech model. */
interface LiveLine {
    /** False when the message can't go out, because the connection is closed or far behind. */
    fun send(text: String): Boolean
    fun close()

    sealed interface Event {
        data object Open : Event
        data class Message(val text: String) : Event
        /** Sent once, and last. [error] is null when the service ended the call normally. */
        data class Closed(val error: ProviderError?) : Event
    }
}

fun interface LiveDial {
    /** [onEvent] is called on the network's own thread. */
    fun open(model: String, key: String, onEvent: (LiveLine.Event) -> Unit): LiveLine
}

/** Connects to OpenAI's own address and nowhere else. The key goes in the request header, never in the address. */
class OpenAiLiveDial(private val address: String = "https://api.openai.com/v1/realtime") : LiveDial {
    override fun open(model: String, key: String, onEvent: (LiveLine.Event) -> Unit): LiveLine {
        // The key must not follow a redirect to another address.
        val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(10, TimeUnit.SECONDS).pingInterval(20, TimeUnit.SECONDS).build()
        val over = AtomicBoolean(false)
        fun closed(error: ProviderError?) {
            if (over.compareAndSet(false, true)) onEvent(LiveLine.Event.Closed(error))
            client.dispatcher.executorService.shutdown()
        }
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = onEvent(LiveLine.Event.Open)
            override fun onMessage(webSocket: WebSocket, text: String) = onEvent(LiveLine.Event.Message(text))
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                closed(if (code == 1000) null else dropped())
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = closed(when {
                response != null && response.code != 101 -> RelayErrorClassifier.classifyHttpError(response.code,
                    runCatching { response.peekBody(MAX_ERROR).string() }.getOrDefault(""), response.header("Retry-After"), serviceName = SERVICE)
                t is IOException -> NetworkErrorClassifier.classify(t, address, SERVICE, forChat = true)
                else -> dropped()
            })
        }
        val socket = client.newWebSocket(Request.Builder().url(address.replaceFirst("http", "ws") + "?model=" + model)
            .header("Authorization", "Bearer $key").build(), listener)
        return object : LiveLine {
            override fun send(text: String) = socket.queueSize() < MAX_WAITING && socket.send(text)
            override fun close() {
                over.set(true)
                // Close politely, then let go even if the service never answers.
                if (!socket.close(1000, null)) socket.cancel()
                client.dispatcher.executorService.shutdown()
            }
        }
    }

    private fun dropped() = ProviderError(ProviderErrorCategory.UNKNOWN_PROTOCOL, userMessage = DROPPED, sourceLayer = "upstream")

    companion object {
        const val DROPPED = "The live connection to OpenAI ended early. Try again."
        private const val SERVICE = "OpenAI"
        private const val MAX_ERROR = 64L * 1024
        /** About 15 seconds of speech that couldn't be sent. */
        private const val MAX_WAITING = 1024L * 1024
    }
}
