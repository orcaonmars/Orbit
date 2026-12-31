package com.hydrogen.ai.network

import android.content.Context
import com.hydrogen.ai.R
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.ondevice.NanoDiagnosticsConsent
import com.hydrogen.ai.ondevice.MlKitPhoneModel
import com.hydrogen.ai.ondevice.PhoneAnswer
import com.hydrogen.ai.ondevice.PhoneModel
import com.hydrogen.ai.ondevice.PhoneModelStatus
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Each checked or generated prompt owns one client. Leaving chat cancels it and closes the client. */
internal class NanoChatBackend(
    private val foreground: StateFlow<Boolean>,
    private val consent: () -> Boolean,
    private val open: () -> PhoneModel,
    private val text: (Int) -> String,
) : ChatBackend {
    private fun failure(id: Int) = ProviderError(category = ProviderErrorCategory.UNSUPPORTED_CAPABILITY,
        userMessage = text(id), sourceLayer = "phone_model")

    private suspend fun <T> active(absent: T, use: suspend (PhoneModel) -> T): T {
        if (!foreground.value || !consent()) return absent
        return coroutineScope {
            val job = async {
                if (!foreground.value || !consent()) absent else open().use { use(it) }
            }
            val guard = launch { foreground.first { !it }; job.cancel() }
            try { job.await() } finally { guard.cancel() }
        }
    }

    override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult {
        val absent = RelayHealthResult.Failure(failure(R.string.first_phone_unavailable))
        return active<RelayHealthResult>(absent) { model ->
            if (model.status() == PhoneModelStatus.AVAILABLE) RelayHealthResult.Reachable(false, "Gemini Nano") else absent
        }
    }

    override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
        onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult =
        sendMeasuredChat(request) {}

    internal suspend fun sendMeasuredChat(request: ChatDispatchRequest, onGenerated: (Long) -> Unit): ChatDispatchResult {
        val turns = request.messages.filterNot { it.comparison }
        if (turns.lastOrNull()?.role != MessageRole.USER || turns.sumOf { it.content.length.toLong() } > 16000L ||
            turns.size > 64) return ChatDispatchResult.Failure(failure(R.string.offline_too_long))
        val prompt = if (turns.size == 1) turns.single().content else turns.joinToString("\n\n") {
            "${it.role.name}: ${it.content}"
        }
        return active<ChatDispatchResult>(ChatDispatchResult.Failure(failure(R.string.first_phone_unavailable))) { model ->
            when (val result = model.answerWithTiming(prompt, onGenerated)) {
                is PhoneAnswer.Text -> ChatDispatchResult.Success(result.value, "nano")
                PhoneAnswer.Busy -> ChatDispatchResult.Failure(failure(R.string.first_phone_busy))
                PhoneAnswer.BatteryQuota -> ChatDispatchResult.Failure(failure(R.string.first_phone_quota))
                PhoneAnswer.Unavailable -> ChatDispatchResult.Failure(failure(R.string.first_phone_unavailable))
                PhoneAnswer.Failed -> ChatDispatchResult.Failure(failure(R.string.first_phone_failed))
            }
        }
    }

    companion object {
        // Keep the route's existing read compatible with the preference written by Settings.
        private const val CONSENT = "nano_diagnostics_consent_v1"
        fun allow(context: Context): Boolean = NanoDiagnosticsConsent.allow(context)
        fun create(context: Context, foreground: StateFlow<Boolean>): ChatBackend? {
            val ctx = context.applicationContext
            if (!MlKitPhoneModel.mayBeSupported(ctx)) return null
            return NanoChatBackend(foreground, {
                ctx.getSharedPreferences("orbit_phone_load", Context.MODE_PRIVATE).getBoolean(CONSENT, false)
            }, { MlKitPhoneModel.forRoutedChat(ctx) { foreground.value } }, { ctx.getString(it) })
        }
    }
}
