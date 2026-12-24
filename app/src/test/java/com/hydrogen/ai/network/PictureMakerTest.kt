package com.hydrogen.ai.network

import com.hydrogen.ai.model.PictureJob
import com.hydrogen.ai.model.PictureModel
import com.hydrogen.ai.model.PictureShape
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.sun.net.httpserver.HttpServer
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Replies in the shape both services document, answered by a local server. No real service is asked. */
class PictureMakerTest {
    private class Seen(val url: String, val headers: Map<String, String?>, val body: String)

    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(20) { it.toByte() }
    private val coded = Base64.getEncoder().encodeToString(png)
    private val seen = CopyOnWriteArrayList<Seen>()
    private var asked = ""
    @Volatile private var status = 200
    @Volatile private var reply = ""
    @Volatile private var hangUp = false
    private val threads = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = threads
        createContext("/") { exchange ->
            val headers = listOf("Authorization", "x-goog-api-key").associateWith { exchange.requestHeaders.getFirst(it) }
            seen += Seen(asked, headers, exchange.requestBody.readBytes().decodeToString())
            if (!hangUp) {
                val bytes = reply.toByteArray()
                exchange.sendResponseHeaders(status, bytes.size.toLong())
                exchange.responseBody.write(bytes)
            }
            exchange.close()
        }
        start()
    }
    private val maker = maker()
    private fun maker(limit: Int = 1_000_000) = HttpPictureMaker(readTimeoutMs = 10_000, maxReplyBytes = limit) { url ->
        asked = url.toString()
        URL("http://127.0.0.1:${server.address.port}/").openConnection() as HttpURLConnection
    }

    private val openAi = RelayConfig(baseUrl = "https://api.openai.com/v1", modelId = "gpt-5-mini")
    private val google = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "gemini-4-hydrogen")

    @After fun stop() { server.stop(0); threads.shutdownNow() }

    private fun make(config: RelayConfig, job: PictureJob, by: HttpPictureMaker = maker) = runBlocking { by.make("A red kite", job, config, "secret-key") }

    @Test fun openAiGetsOneRequestAndTheReportedTokensArePriced() {
        reply = """{"created":1,"data":[{"b64_json":"$coded"}],"usage":{"input_tokens":10,"output_tokens":664,"total_tokens":674}}"""
        val made = make(openAi, PictureJob("gpt-image-2.6-flare", PictureShape.WIDE, "low")) as PictureResult.Made
        assertArrayEquals(png, made.bytes)
        assertEquals("image/png", made.mimeType)
        assertEquals(10 * 5_000L + 664 * 30_000L, made.receipt.estimatedNanoUsd)
        val sent = seen.single()
        assertEquals("https://api.openai.com/v1/images/generations", sent.url)
        assertEquals("Bearer secret-key", sent.headers["Authorization"])
        assertEquals("""{"model":"gpt-image-2.6-flare","prompt":"A red kite","n":1,"size":"1536x1024","quality":"low","output_format":"png"}""", sent.body)
    }

    @Test fun googleGetsItsOwnFormatAndThinkingIsPricedApart() {
        reply = """{"candidates":[{"content":{"parts":[{"text":"Here"},
            {"thought":true,"inlineData":{"mimeType":"image/png","data":"AAAA"}},
            {"inlineData":{"mimeType":"image/jpeg","data":"$coded"}}]},"finishReason":"STOP"}],
            "usageMetadata":{"promptTokenCount":8,"candidatesTokenCount":1125,"thoughtsTokenCount":100,
            "candidatesTokensDetails":[{"modality":"IMAGE","tokenCount":1120}]}}"""
        val made = make(google, PictureJob("gemini-nano-banana-3", PictureShape.TALL, "1K")) as PictureResult.Made
        // The bytes say PNG whatever the reply calls them.
        assertEquals("image/png", made.mimeType)
        assertArrayEquals(png, made.bytes)
        assertEquals(8 * 1_500L + 105 * 7_500L + 1120 * 30_000L, made.receipt.estimatedNanoUsd)
        val sent = seen.single()
        assertTrue(sent.url, sent.url.endsWith("/v1beta/models/gemini-nano-banana-3:generateContent"))
        assertEquals("secret-key", sent.headers["x-goog-api-key"])
        assertNull(sent.headers["Authorization"])
        assertEquals("""{"contents":[{"role":"user","parts":[{"text":"A red kite"}]}],"generationConfig":{"responseModalities":["IMAGE"],"imageConfig":{"aspectRatio":"2:3","imageSize":"1K"}}}""", sent.body)
    }

    @Test fun refusalsSayWhatToDo() {
        status = 400
        reply = """{"error":{"message":"Rejected","type":"image_generation_user_error","code":"moderation_blocked"}}"""
        val refused = make(openAi, PictureJob("gpt-image-2.5-flare", detail = "low")) as PictureResult.Failure
        assertEquals(ProviderErrorCategory.CONTENT_FILTERED, refused.error.category)
        assertNull(refused.receipt)

        status = 200
        reply = """{"candidates":[{"finishReason":"IMAGE_SAFETY"}],"usageMetadata":{"promptTokenCount":8}}"""
        val blocked = make(google, PictureJob("gemini-nano-banana-3", detail = "1K")) as PictureResult.Failure
        assertEquals(HttpPictureMaker.REFUSED, blocked.error.userMessage)
        // Google accepted the request before refusing, so its cost is unknown.
        assertTrue(blocked.receipt!!.unfinished)
    }

    @Test fun aBadKeyCostsNothingAndALostReplyMay() {
        status = 401
        reply = """{"error":{"message":"Incorrect API key provided"}}"""
        val job = PictureJob("gpt-image-2.5-flare", detail = "low")
        val refused = make(openAi, job) as PictureResult.Failure
        assertEquals(401, refused.error.httpStatus)
        assertNull(refused.receipt)

        seen.clear()
        hangUp = true
        // The local server stands in for a hosted one, which is what the receipt depends on.
        val lost = runBlocking {
            HttpPictureMaker { url ->
                object : HttpURLConnection(url) {
                    override fun connect() = Unit
                    override fun disconnect() = Unit
                    override fun usingProxy() = false
                    override fun getOutputStream() = java.io.ByteArrayOutputStream()
                    override fun getResponseCode(): Int = throw java.net.SocketException("Unexpected end of file")
                }
            }.make("A red kite", job, openAi, "k")
        } as PictureResult.Failure
        assertTrue(lost.receipt!!.unfinished)
        assertTrue(lost.error.userMessage, "may still count it" in lost.error.userMessage)
    }

    @Test fun repliesWithoutAUsablePictureFail() {
        val job = PictureJob("gpt-image-2.5-flare", detail = "low")
        for (body in listOf("not json", "[]", "{}", """{"data":[{"url":"https://example.com/a.png"}]}""",
            """{"data":[{"b64_json":"${Base64.getEncoder().encodeToString("<html>".repeat(9).toByteArray())}"}]}""")) {
            reply = body
            val failed = make(openAi, job) as PictureResult.Failure
            assertEquals(body, HttpPictureMaker.NO_PICTURE, failed.error.userMessage)
            assertTrue(body, failed.receipt!!.unfinished)
        }
        reply = """{"data":[{"b64_json":"$coded"}]}"""
        assertEquals(HttpPictureMaker.TOO_LARGE, (make(openAi, job, maker(20)) as PictureResult.Failure).error.userMessage)
        // No usage in the reply: the picture is kept and its price stays unknown.
        assertNull((make(openAi, job) as PictureResult.Made).receipt.estimatedNanoUsd)
    }

    @Test fun onlyTheMakersOwnAddressesAreAsked() {
        assertEquals(4, PictureModel.offered(openAi).size)
        assertEquals(3, PictureModel.offered(google).size)
        val other = RelayConfig(baseUrl = "https://relay.example.com/v1", modelId = "gpt-image-2.6-flare")
        assertTrue(PictureModel.offered(other).isEmpty())
        assertTrue(PictureModel.offered(RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES)).isEmpty())
        assertTrue(make(other, PictureJob("gpt-image-2.6-flare", detail = "low")) is PictureResult.Failure)
        assertTrue(make(google, PictureJob("gemini-3.1-flash-lite-image", detail = "2K")) is PictureResult.Failure)
        assertTrue(seen.isEmpty())
    }

    @Test fun theEstimateFollowsShapeDetailAndWords() {
        fun cost(model: PictureModel, detail: String, shape: PictureShape, prompt: String = "") = model.estimateNanoUsd(prompt, PictureJob(model.id, shape, detail))
        assertEquals(1 * 5_000L + 824 * 30_000L, cost(PictureModel.FLARE_2_6, "low", PictureShape.SQUARE))
        assertEquals(1 * 5_000L + 1372 * 30_000L, cost(PictureModel.FLARE_2_5, "high", PictureShape.TALL))
        assertEquals(1 * 1_500L + 1680 * 30_000L, cost(PictureModel.BANANA_3, "2K", PictureShape.WIDE))
        assertEquals(5 * 1_500L + 1120 * 30_000L, cost(PictureModel.BANANA_3, "1K", PictureShape.WIDE, "红色风筝"))
        assertNull(cost(PictureModel.FLASH_LITE, "2K", PictureShape.SQUARE))
        assertFalse(PictureModel.entries.any { it.details.isEmpty() })
    }
}
