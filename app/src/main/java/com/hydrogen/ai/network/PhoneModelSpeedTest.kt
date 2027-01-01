package com.hydrogen.ai.network

import android.content.Context
import com.hydrogen.ai.OrbitApp
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.offline.ModelStore
import java.io.IOException
import java.text.BreakIterator
import java.util.Locale
import kotlinx.coroutines.withTimeoutOrNull

/** A visible word is a Unicode word-boundary segment containing a letter or digit. Count the
 * assembled output, not callback chunks or tokens. GGUF timing is the native output generation
 * interval starting at the first nonempty piece, excluding prompt/first-piece latency and callback delays.
 * The system model supplies its own interval.
 * Nothing from the answer is stored. Tiny sub-millisecond intervals are too noisy to label. */
internal object PhoneWordSpeed {
    fun validReceipt(nanos: Long, wallNanos: Long): Long? = nanos.takeIf { it > 0 && it <= wallNanos }

    fun rate(text: String, elapsedNanos: Long): Double? {
        if (elapsedNanos < 1_000_000L || text.isEmpty()) return null
        val words = BreakIterator.getWordInstance(Locale.ROOT).also { it.setText(text) }
        var start = words.first()
        var end = words.next()
        var count = 0
        while (end != BreakIterator.DONE) {
            var i = start
            while (i < end) {
                val cp = text.codePointAt(i)
                if (Character.isLetterOrDigit(cp)) { count++; break }
                i += Character.charCount(cp)
            }
            start = end
            end = words.next()
        }
        return if (count == 0) null else count * 1_000_000_000.0 / elapsedNanos
    }
}

/** Runs only an explicitly selected, installed phone model. No chat, credentials, download, or network fallback. */
internal object PhoneModelSpeedTest {
    private const val PROMPT = "Use one short sentence to describe a garden after rain."
    private const val LEGACY_NANO_RATE = "nano_words_per_second_v1"
    private val ggufId = Regex("gguf:[0-9a-f]{64}")

    internal fun request(id: String): ChatDispatchRequest? {
        if (id != "nano" && !ggufId.matches(id)) return null
        val message = ChatMessage("speed-question", "speed-test", MessageRole.USER, PROMPT, 0L)
        return ChatDispatchRequest("speed-test", id, listOf(message), emptyList(), completionTokenBudget = 48)
    }

    suspend fun run(context: Context, modelId: String): Double? {
        if (request(modelId) == null) return null
        val app = context.applicationContext as OrbitApp
        val nano = if (modelId == "nano") NanoChatBackend.create(app, app.chatVisible) else null
        return withTimeoutOrNull(60_000) { OnDeviceBackend.create(app, nano).testSpeed(modelId) }
    }

    internal fun recordNano(context: Context, rate: Double): Boolean = try {
        if (!rate.isFinite() || rate <= 0) false else {
            ModelStore(context.filesDir).recordNanoWordsPerSecond(rate)
            // The preference was used by an earlier development build. Never restore its mixed-interval sample.
            runCatching { discardLegacyNanoRate(context) }
            true
        }
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false // Optional speed data must never discard a completed local answer.
    }

    internal fun discardLegacyNanoRate(context: Context) {
        val prefs = context.getSharedPreferences("orbit_phone_load", Context.MODE_PRIVATE)
        if (prefs.contains(LEGACY_NANO_RATE) && !prefs.edit().remove(LEGACY_NANO_RATE).commit())
            throw IOException("Could not remove the old speed measurement")
    }

    fun measuredNano(context: Context): Double? = try {
        runCatching { discardLegacyNanoRate(context) }
        ModelStore(context.filesDir).nanoWordsPerSecond()
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}
