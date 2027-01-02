package com.hydrogen.ai.network

import com.hydrogen.ai.model.PictureJob
import com.hydrogen.ai.model.PictureModel
import com.hydrogen.ai.model.PictureShape
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderPresets
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SpendReceipt
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

sealed interface PictureResult {
    /** Set whenever the service charged, or may charge. */
    val receipt: SpendReceipt?

    class Made(val bytes: ByteArray, val mimeType: String, override val receipt: SpendReceipt) : PictureResult
    data class Failure(val error: ProviderError, override val receipt: SpendReceipt? = null) : PictureResult
}

fun interface PictureMaker {
    /** Sends one request, once. */
    suspend fun make(prompt: String, job: PictureJob, config: RelayConfig, key: String): PictureResult
}

class HttpPictureMaker(
    private val connectTimeoutMs: Int = 8_000,
    /** Large pictures can take minutes, and nothing arrives before they are done. */
    private val readTimeoutMs: Int = 300_000,
    /** Just under what [com.hydrogen.ai.data.LocalAttachmentStorage] keeps, as the text form of a picture is a third longer. */
    private val maxReplyBytes: Int = 26 * 1024 * 1024,
    /** Tests take the official address and answer from a local server. */
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }
) : PictureMaker {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun make(prompt: String, job: PictureJob, config: RelayConfig, key: String): PictureResult =
        withContext(Dispatchers.IO) {
            val model = PictureModel.offered(config).firstOrNull { it.id == job.model && job.detail in it.details }
                ?: return@withContext failed(ProviderErrorCategory.UNSUPPORTED_CAPABILITY, NOT_OFFERED)
            val google = model.service == ProviderPreset.GOOGLE_GEMINI
            val service = if (google) "Google" else "OpenAI"
            val unfinished = SpendReceipt(model.service.title, unfinished = true)
            val steps = RequestSteps()
            var conn: HttpURLConnection? = null
            try {
                val address = if (google) "${config.effectiveBaseUrl}/models/${model.id}:generateContent"
                    else ProviderPresets.openAiEndpoint(config.effectiveBaseUrl, "images/generations")
                val body = (if (google) googleBody(prompt, job) else openAiBody(prompt, job)).toString().toByteArray()
                val live = open(URL(address)).apply {
                    instanceFollowRedirects = false
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                    if (google) setRequestProperty("x-goog-api-key", key) else setRequestProperty("Authorization", "Bearer $key")
                }
                conn = live
                withCancellableConnection(live) { answer(live, live.postOnce(body, steps), steps, model, config, service, unfinished) }
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (e: IOException) {
                val error = NetworkErrorClassifier.classify(e, config.effectiveBaseUrl, service, forChat = true).copy(lastStep = steps.last)
                PictureResult.Failure(NetworkErrorClassifier.afterSending(error, steps.hosted), unfinished.takeIf { steps.mayBeCharged() })
            } finally {
                conn?.disconnect()
            }
        }

    private fun answer(
        live: HttpURLConnection, code: Int, steps: RequestSteps, model: PictureModel, config: RelayConfig, service: String, unfinished: SpendReceipt
    ): PictureResult {
        if (code !in 200..299) {
            val body = HttpGoogleAiStudioBackend.readBoundedUtf8(live.errorStream, 64 * 1024)
            val error = if ("moderation_blocked" in body) ProviderError(ProviderErrorCategory.CONTENT_FILTERED, httpStatus = code,
                userMessage = REFUSED, sourceLayer = "upstream")
                else RelayErrorClassifier.classifyHttpError(code, body, live.getHeaderField("Retry-After"), config.route, service)
            return PictureResult.Failure(error, unfinished.takeIf { steps.mayBeCharged() })
        }
        val bytes = read(live.inputStream) ?: return failed(ProviderErrorCategory.UNKNOWN_PROTOCOL, TOO_LARGE, unfinished)
        val reply = runCatching { json.parseToJsonElement(String(bytes, Charsets.UTF_8)) as JsonObject }.getOrNull()
            ?: return failed(ProviderErrorCategory.UNKNOWN_PROTOCOL, NO_PICTURE, unfinished)
        return if (model.service == ProviderPreset.GOOGLE_GEMINI) googleReply(reply, model, unfinished) else openAiReply(reply, model, unfinished)
    }

    private fun failed(category: ProviderErrorCategory, message: String, receipt: SpendReceipt? = null) =
        PictureResult.Failure(ProviderError(category = category, userMessage = message, sourceLayer = "client"), receipt)

    private fun openAiBody(prompt: String, job: PictureJob) = buildJsonObject {
        put("model", job.model)
        put("prompt", prompt)
        put("n", 1)
        put("size", when (job.shape) {
            PictureShape.SQUARE -> "1024x1024"
            PictureShape.WIDE -> "1536x1024"
            PictureShape.TALL -> "1024x1536"
        })
        put("quality", job.detail)
        put("output_format", "png")
    }

    private fun googleBody(prompt: String, job: PictureJob) = buildJsonObject {
        putJsonArray("contents") {
            add(buildJsonObject {
                put("role", "user")
                putJsonArray("parts") { add(buildJsonObject { put("text", prompt) }) }
            })
        }
        putJsonObject("generationConfig") {
            putJsonArray("responseModalities") { add("IMAGE") }
            putJsonObject("imageConfig") {
                put("aspectRatio", when (job.shape) {
                    PictureShape.SQUARE -> "1:1"
                    PictureShape.WIDE -> "3:2"
                    PictureShape.TALL -> "2:3"
                })
                put("imageSize", job.detail)
            }
        }
    }

    private fun openAiReply(reply: JsonObject, model: PictureModel, unfinished: SpendReceipt): PictureResult {
        val usage = reply["usage"]
        val receipt = receipt(model, usage.number("input_tokens"), usage.number("output_tokens"), 0)
        val made = (reply["data"] as? JsonArray)?.firstOrNull().text("b64_json")
        return picture(made, receipt) ?: failed(ProviderErrorCategory.UNKNOWN_PROTOCOL, NO_PICTURE, receipt.orElse(unfinished))
    }

    private fun googleReply(reply: JsonObject, model: PictureModel, unfinished: SpendReceipt): PictureResult {
        val usage = reply["usageMetadata"] as? JsonObject
        val all = usage.number("candidatesTokenCount")
        // Without a breakdown every token counts at the picture rate, which is the higher one.
        val pictures = (usage?.get("candidatesTokensDetails") as? JsonArray)
            ?.filter { it.text("modality") == "IMAGE" }?.mapNotNull { it.number("tokenCount") }?.takeIf { it.isNotEmpty() }?.sum()
        val thought = usage.number("thoughtsTokenCount") ?: 0
        val beside = thought + if (all != null && pictures != null) (all - pictures).coerceAtLeast(0) else 0
        val receipt = receipt(model, usage.number("promptTokenCount"), all?.plus(thought), beside)
        val candidate = (reply["candidates"] as? JsonArray)?.firstOrNull() as? JsonObject
        val parts = ((candidate?.get("content") as? JsonObject)?.get("parts") as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
        // A thinking model may include drafts, marked as thoughts. The last other picture is the finished one.
        val made = parts.filter { it.text("thought") != "true" }.mapNotNull { it["inlineData"].text("data") }.lastOrNull()
        picture(made, receipt)?.let { return it }
        val blocked = reply["promptFeedback"].text("blockReason") != null ||
            candidate.text("finishReason").orEmpty().let { reason -> BLOCKED.any { it in reason } }
        return if (blocked) failed(ProviderErrorCategory.CONTENT_FILTERED, REFUSED, receipt.orElse(unfinished))
            else failed(ProviderErrorCategory.UNKNOWN_PROTOCOL, NO_PICTURE, receipt.orElse(unfinished))
    }

    private fun SpendReceipt.orElse(unfinished: SpendReceipt) = if (estimatedNanoUsd == null) unfinished else this

    private fun receipt(model: PictureModel, input: Int?, output: Int?, beside: Int) = SpendReceipt(
        model.service.title, input = input, output = output,
        estimatedNanoUsd = if (input == null || output == null || input < 0 || beside !in 0..output) null
            else input * model.inputRate + beside * model.textRate + (output - beside) * model.pictureRate
    )

    /** The type comes from the bytes, not from what the service says they are. */
    private fun picture(base64: String?, receipt: SpendReceipt): PictureResult.Made? {
        val bytes = base64?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() } ?: return null
        fun starts(vararg head: Int) = bytes.size > 12 && head.indices.all { bytes[it] == head[it].toByte() }
        val type = when {
            starts(0x89, 0x50, 0x4E, 0x47) -> "image/png"
            starts(0xFF, 0xD8, 0xFF) -> "image/jpeg"
            starts(0x52, 0x49, 0x46, 0x46) && String(bytes, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "image/webp"
            else -> return null
        }
        return PictureResult.Made(bytes, type, receipt)
    }

    private fun read(stream: InputStream): ByteArray? = stream.use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (out.size() + count > maxReplyBytes) return null
            out.write(buffer, 0, count)
        }
        out.toByteArray()
    }

    private fun JsonElement?.text(name: String): String? = ((this as? JsonObject)?.get(name) as? JsonPrimitive)?.contentOrNull
    private fun JsonElement?.number(name: String): Int? = ((this as? JsonObject)?.get(name) as? JsonPrimitive)?.intOrNull

    companion object {
        private val BLOCKED = listOf("SAFETY", "PROHIBITED", "BLOCKLIST", "RECITATION", "SPII")
        const val REFUSED = "The provider refused to make this picture. Describe it differently, then try again."
        const val NO_PICTURE = "The provider answered without a picture. It may still charge for the request."
        const val TOO_LARGE = "The picture was too large for Pagoda to receive. The provider may still charge for it."
        const val NOT_OFFERED = "This provider doesn’t offer that image model. Choose another one."
    }
}
