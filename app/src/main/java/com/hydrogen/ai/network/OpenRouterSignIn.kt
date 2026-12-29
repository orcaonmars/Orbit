package com.hydrogen.ai.network

import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** One short-lived, in-memory paste-back flow. Never use SavedState or log the code, verifier or key. */
internal class OpenRouterSignIn(
    private val api: OpenRouterSignInApi = OpenRouterSignInHttp(),
    private val now: () -> Long = { TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) },
    private val newVerifier: () -> String = {
        Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))
    }
) {
    sealed interface Result {
        class Connected(val key: String) : Result
        class AdjustLimit(val settingsUrl: String) : Result
        object Restart : Result
        object Unavailable : Result
    }

    private class Attempt(val started: Long, var verifier: String?) {
        var key: String? = null
        var checking = false
    }

    private var active: Attempt? = null

    @Synchronized fun begin(): String {
        cancel()
        val verifier = newVerifier()
        active = Attempt(now(), verifier)
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(sha256(verifier))
        // Without a callback_url OpenRouter displays a one-use code for the person to paste back.
        // This public browser URL supports a limit prefill, but not a documented reset-interval prefill.
        return "https://openrouter.ai/auth?code_challenge=$challenge&code_challenge_method=S256&key_label=Orbit&limit=1"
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
            val allowed = api.confirmMonthlyLimit(key)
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
        fun sha256(input: String): ByteArray = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.US_ASCII))
    }
}
