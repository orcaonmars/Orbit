package com.hydrogen.ai.network

import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * One short-lived, in-memory flow. The browser returns the one-time code to Pagoda, or the person pastes it back.
 * Never use SavedState or log the code, verifier or key.
 */
internal class OpenRouterSignIn(
    private val api: OpenRouterSignInApi = OpenRouterSignInHttp(),
    private val now: () -> Long = { TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) },
    private val newVerifier: () -> String = ::randomToken,
    private val newState: () -> String = ::randomToken
) {
    sealed interface Result {
        class Connected(val key: String) : Result
        class AdjustLimit(val settingsUrl: String) : Result
        object Restart : Result
        object Unavailable : Result
    }

    private class Attempt(val started: Long, var verifier: String?, val callback: String?, val state: String?) {
        var key: String? = null
        var checking = false
    }

    private var active: Attempt? = null

    /** With [callback], the browser opens that address with the code. Without it, OpenRouter shows a code to paste back. */
    @Synchronized fun begin(callback: String? = null): String {
        cancel()
        val verifier = newVerifier()
        val state = callback?.let { newState() }
        active = Attempt(now(), verifier, callback, state)
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(sha256(verifier))
        // This public browser URL supports a limit prefill, but not a documented reset-interval prefill.
        return "https://openrouter.ai/auth?code_challenge=$challenge&code_challenge_method=S256&key_label=Pagoda&limit=1" +
            if (callback == null) "" else "&callback_url=${URLEncoder.encode(callback, "UTF-8")}&state=$state"
    }

    /**
     * The code in an address the browser opened, or null when it doesn't answer this attempt. Any app or page can
     * open that address, so an answer without this attempt's state is ignored and leaves the attempt as it was.
     */
    @Synchronized fun codeFrom(address: String): String? {
        val attempt = current() ?: return null
        val state = attempt.state ?: return null
        if (address.length > MAX_ADDRESS || address.substringBefore('?') != attempt.callback) return null
        val query = address.substringAfter('?', "").substringBefore('#').split('&')
        fun value(name: String) = query.filter { it.startsWith("$name=") }.singleOrNull()?.substringAfter('=')
        val returned = value("state") ?: return null
        if (!MessageDigest.isEqual(returned.toByteArray(), state.toByteArray())) return null
        return value("code")?.takeIf(CODE::matches)
    }

    @Synchronized fun cancel() {
        active?.let { it.key = null; it.verifier = null }
        active = null
    }

    @Synchronized private fun current(): Attempt? {
        if (active?.let { now() - it.started >= TEN_MINUTES_MS } == true) cancel()
        return active
    }

    val canRecheck: Boolean
        @Synchronized get() = current()?.key != null

    suspend fun finish(code: String): Result {
        val pasted = code.trim()
        // The Gemini onboarding card is adjacent. Never offer a recognizable provider credential to
        // another provider as a one-time code; opaque codes with no known key shape still work.
        if (!CODE.matches(pasted) || pasted.startsWith("sk-") || SecretRedactor.isProviderKey(pasted)) {
            return Result.Restart
        }
        val (attempt, verifier) = synchronized(this) {
            val attempt = current() ?: return Result.Restart
            val verifier = attempt.verifier ?: return Result.Restart
            attempt.verifier = null // Neither two taps nor a network failure may replay an exchange.
            attempt to verifier
        }
        val key = try {
            api.exchange(pasted, verifier)
        } catch (e: IOException) {
            return Result.Unavailable
        }
        currentCoroutineContext().ensureActive()
        synchronized(this) {
            if (current() !== attempt || key == null || !KEY.matches(key)) return Result.Restart
            attempt.key = key
        }
        return check(attempt)
    }

    suspend fun recheck(): Result {
        val attempt = current() ?: return Result.Restart
        return check(attempt)
    }

    private suspend fun check(attempt: Attempt): Result {
        val key = synchronized(this) {
            if (current() !== attempt || attempt.checking) return Result.Restart
            val key = attempt.key ?: return Result.Restart
            attempt.checking = true
            key
        }
        try {
            val allowed = api.confirmLimit(key)
            currentCoroutineContext().ensureActive()
            return synchronized(this) {
                if (current() !== attempt) Result.Restart
                else if (allowed) {
                    cancel()
                    Result.Connected(key)
                } else {
                    // Official key settings deep link. The credential itself never appears in a URL.
                    val id = sha256(key).joinToString("") { "%02x".format(it) }
                    Result.AdjustLimit("https://openrouter.ai/keys/$id")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            return Result.Unavailable
        } finally {
            synchronized(this) { attempt.checking = false }
        }
    }

    private companion object {
        const val TEN_MINUTES_MS = 10 * 60 * 1000L
        val CODE = Regex("[A-Za-z0-9_.~-]{1,2048}")
        val KEY = Regex("sk-or-[A-Za-z0-9_.~-]{1,1024}")
        const val MAX_ADDRESS = 4096
        fun randomToken(): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))
        fun sha256(input: String): ByteArray = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.US_ASCII))
    }
}

/**
 * Hands the address the browser opened to the sign-in on screen. Only the open sign-in knows whether it is the answer
 * to its own question, so nothing is trusted or kept here longer than that.
 */
internal object OpenRouterReturn {
    private val waiting = MutableStateFlow<String?>(null)
    val address: StateFlow<String?> = waiting

    fun callback(applicationId: String) = "$applicationId://openrouter"

    /** True when [answer] is meant for this sign-in, whether or not one is open. */
    fun offer(applicationId: String, answer: String): Boolean {
        if (answer.substringBefore('?') != callback(applicationId)) return false
        waiting.value = answer
        return true
    }

    fun clear() { waiting.value = null }
}
