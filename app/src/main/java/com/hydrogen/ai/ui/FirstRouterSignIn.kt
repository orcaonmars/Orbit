package com.hydrogen.ai.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.hydrogen.ai.R
import com.hydrogen.ai.model.OpenAiProtocol
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.network.OpenRouterSignIn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import com.hydrogen.ai.network.OpenRouterReturn
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitPanel
import com.hydrogen.ai.ui.components.OrbitPanelTitle
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.components.OrbitTextField
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

internal val LocalFirstRouterFactory = staticCompositionLocalOf<() -> OpenRouterSignIn> { { OpenRouterSignIn() } }
internal val LocalFirstBrowser = staticCompositionLocalOf<(Context, String) -> Boolean> { ::openWebPage }
internal val LocalFirstRouterSave = staticCompositionLocalOf<(String) -> Boolean> { { false } }

/** Save only the verified key to the fixed OpenRouter destination. Signing in never sends a prompt. */
internal fun ChatViewModel.saveFirstRouterConnection(key: String): Boolean {
    val state = uiState.value
    if (state.isLoading || state.isDeletingLocalData || state.readiness.configured) return false
    val preset = ProviderPreset.OPENROUTER
    val config = state.relayConfig
    saveRelaySettings(preset.route, preset.defaultBaseUrl, preset.defaultModelId, key,
        config.maxContextTokensBudget, config.maxImagesPerRequest, config.streamingEnabled,
        rememberTokenInKeystore = true, webSearchEnabled = false,
        reasoningMode = ReasoningMode.AUTO, openAiProtocol = OpenAiProtocol.CHAT_COMPLETIONS)
    return uiState.value.hasToken && uiState.value.relayConfig.modelId == preset.defaultModelId
}

@Composable
internal fun FirstRouterSignIn(onPasteKey: () -> Unit, content: @Composable (() -> Unit) -> Unit) {
    val context = LocalContext.current
    val factory = LocalFirstRouterFactory.current
    val open = LocalFirstBrowser.current
    val save = LocalFirstRouterSave.current
    val scope = rememberCoroutineScope()
    // All session state, including the masked one-time code, dies with this screen.
    var shown by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf<OpenRouterSignIn?>(null) }
    // The browser shows a code to paste back instead of returning to Pagoda.
    var pasting by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var settings by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<Int?>(null) }
    var restart by remember { mutableStateOf(false) }
    var work by remember { mutableStateOf<Job?>(null) }
    fun clear() {
        work?.cancel(); work = null
        session?.cancel(); session = null; code = ""; settings = null; note = null; restart = false
        OpenRouterReturn.clear()
    }
    fun close() { clear(); shown = false }
    fun begin(paste: Boolean = false) {
        clear()
        val flow = factory()
        session = flow
        pasting = paste
        if (!open(context, flow.begin(if (paste) null else OpenRouterReturn.callback(context.packageName)))) {
            flow.cancel(); note = R.string.first_router_no_browser; restart = true
        }
    }
    DisposableEffect(Unit) { onDispose { clear() } }
    content { clear(); shown = true }
    if (!shown) return
    val active = session
    fun check(returned: String? = null) {
        if (active == null || work != null || restart) return
        val pasted = returned ?: code
        code = ""; note = null
        work = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = if (active.canRecheck) active.recheck() else active.finish(pasted)
                currentCoroutineContext().ensureActive()
                if (active !== session) return@launch
                when (result) {
                    is OpenRouterSignIn.Result.Connected -> {
                        if (save(result.key)) close()
                        else { restart = true; note = R.string.first_router_save_failed }
                    }
                    is OpenRouterSignIn.Result.AdjustLimit -> {
                        settings = result.settingsUrl; note = R.string.first_router_limit
                    }
                    OpenRouterSignIn.Result.Restart -> { restart = true; note = R.string.first_router_restart_note }
                    OpenRouterSignIn.Result.Unavailable -> {
                        restart = !active.canRecheck; note = R.string.first_router_unavailable
                    }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { restart = true; note = R.string.first_router_unavailable }
            finally { if (active === session) work = null }
        }
        work?.start()
    }
    val connect by rememberUpdatedState<(String) -> Unit> { check(it) }
    LaunchedEffect(active) {
        if (active != null) OpenRouterReturn.address.filterNotNull().collect { address ->
            OpenRouterReturn.clear()
            active.codeFrom(address)?.let { connect(it) }
        }
    }
    OrbitPanel(onDismiss = ::close, strayTaps = false, secure = true) {
        Column {
            OrbitPanelTitle(stringResource(R.string.first_router_sign_in), stringResource(R.string.ui_close), ::close)
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(OrbitTheme.space.l),
                verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)) {
                Text(stringResource(when {
                    active == null -> R.string.first_router_intro
                    pasting -> R.string.first_router_instructions
                    else -> R.string.first_router_waiting
                }), style = OrbitTheme.type.bodyMedium)
                Text(stringResource(R.string.setup_openrouter_data), style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted)
                note?.let { OrbitProblem(stringResource(it)) }
                when {
                    active == null -> {
                        OrbitButton(stringResource(R.string.first_router_sign_in), { begin() }, Modifier.fillMaxWidth())
                        OrbitButton(stringResource(R.string.first_router_paste_key), { close(); onPasteKey() }, Modifier.fillMaxWidth(),
                            style = OrbitButtonStyle.Secondary)
                    }
                    restart -> OrbitButton(stringResource(R.string.first_router_restart), { begin(pasting) }, Modifier.fillMaxWidth())
                    active.canRecheck || settings != null -> {
                        settings?.let { url ->
                            OrbitButton(stringResource(R.string.first_router_settings), {
                                if (!open(context, url)) note = R.string.first_router_no_browser
                            }, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Secondary, enabled = work == null)
                        }
                        OrbitButton(stringResource(R.string.first_router_recheck), { check() }, Modifier.fillMaxWidth(), loading = work != null)
                    }
                    !pasting -> {
                        OrbitButton(stringResource(R.string.first_router_open_again), { begin() }, Modifier.fillMaxWidth(), loading = work != null)
                        OrbitButton(stringResource(R.string.first_router_use_code), { begin(paste = true) }, Modifier.fillMaxWidth(),
                            style = OrbitButtonStyle.Secondary, enabled = work == null)
                    }
                    else -> {
                        OrbitTextField(code, { value -> code = value.take(2048) }, stringResource(R.string.first_router_code),
                            Modifier.fillMaxWidth(), enabled = work == null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                            visualTransformation = PasswordVisualTransformation())
                        OrbitButton(stringResource(R.string.first_router_connect), { check() }, Modifier.fillMaxWidth(),
                            enabled = code.isNotBlank() || work != null, loading = work != null)
                    }
                }
            }
        }
    }
}
