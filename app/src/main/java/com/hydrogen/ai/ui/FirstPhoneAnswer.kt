package com.hydrogen.ai.ui

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.hydrogen.ai.R
import com.hydrogen.ai.ondevice.NanoDiagnosticsConsent
import com.hydrogen.ai.ondevice.MlKitPhoneModel
import com.hydrogen.ai.ondevice.PhoneAnswer
import com.hydrogen.ai.ondevice.PhoneDownload
import com.hydrogen.ai.ondevice.PhoneModel
import com.hydrogen.ai.ondevice.PhoneModelStatus
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonSize
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitPanel
import com.hydrogen.ai.ui.components.OrbitPanelTitle
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.components.OrbitTextField
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/** The package hint does not initialize the SDK. Checking its actual status requires the person's tap. */
internal val LocalFirstPhoneFactory = staticCompositionLocalOf<(Context, () -> Boolean) -> PhoneModel?> {
    { context, foreground -> if (MlKitPhoneModel.mayBeSupported(context)) MlKitPhoneModel(context, foreground) else null }
}
internal val LocalFirstPhoneSave = staticCompositionLocalOf<(String, String) -> Boolean> { { _, _ -> false } }

/** The one main way to start: this phone when it can answer, otherwise [gemini]. */
@Composable
internal fun PhoneFirstRunEntry(onHosted: (String) -> Unit, gemini: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val life = LocalLifecycleOwner.current.lifecycle
    val factory = LocalFirstPhoneFactory.current
    val model = remember(context, life, factory) {
        factory(context) { life.currentState.isAtLeast(Lifecycle.State.STARTED) }
    }
    val other: @Composable () -> Unit = { if (offeredPhoneModel() != null) PhoneModelRecommendation() else gemini() }
    if (model == null) { other(); return }
    DisposableEffect(model) { onDispose { model.close() } }
    FirstPhoneAnswer(model, onHosted, other)
}

@Composable
internal fun FirstPhoneAnswer(model: PhoneModel, onHosted: (String) -> Unit, other: @Composable () -> Unit) {
    val life = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val save = LocalFirstPhoneSave.current
    val space = OrbitTheme.space
    var consentFailure by remember(model) { mutableStateOf(false) }
    var consent by remember(model) { mutableStateOf(false) }
    var panel by remember(model) { mutableStateOf(false) }
    var status by remember(model) { mutableStateOf<PhoneModelStatus?>(null) }
    var work by remember(model) { mutableStateOf<Job?>(null) }
    var downloading by remember(model) { mutableStateOf(false) }
    var progress by remember(model) { mutableStateOf<PhoneDownload.Progress?>(null) }
    var question by remember(model) { mutableStateOf("") }
    var failure by remember(model) { mutableStateOf<Int?>(null) }
    var unsavedAnswer by remember(model) { mutableStateOf<String?>(null) }
    fun stop() { work?.cancel(); work = null; downloading = false }
    fun dismiss() { stop(); panel = false; failure = null; unsavedAnswer = null }

    DisposableEffect(model, life) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) stop() }
        life.addObserver(observer)
        onDispose { life.removeObserver(observer); stop() }
    }
    LaunchedEffect(model, life, consent) {
        if (consent) life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            status = model.status()
            if (status == PhoneModelStatus.UNAVAILABLE) panel = false
        }
    }
    val available = status != null && status != PhoneModelStatus.UNAVAILABLE
    if (status != PhoneModelStatus.UNAVAILABLE) {
        OrbitButton(
            text = stringResource(if (consent) R.string.first_phone_title else R.string.first_phone_check),
            onClick = {
                if (consent) panel = true
                else if (work == null && life.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    work = scope.launch(start = CoroutineStart.LAZY) {
                        try {
                            consentFailure = !withContext(Dispatchers.IO) {
                                NanoDiagnosticsConsent.allow(context)
                            }
                            if (!consentFailure && life.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                                consent = true; panel = true
                            }
                        } finally { if (work === currentCoroutineContext().job) work = null }
                    }
                    work?.start()
                }
            },
            modifier = Modifier.fillMaxWidth(),
            size = OrbitButtonSize.L, loading = consent && status == null
        )
        if (consentFailure) OrbitProblem(stringResource(R.string.phone_model_consent_save_failed))
        Text(stringResource(if (consent) R.string.first_phone_small else R.string.first_phone_notice),
            Modifier.fillMaxWidth().padding(top = space.s, bottom = space.l),
            style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted)
    } else {
        Text(stringResource(R.string.first_phone_unavailable), style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted)
        Spacer(Modifier.height(space.s))
    }
    if (status == PhoneModelStatus.AVAILABLE) Text(stringResource(R.string.phone_model_ready),
        style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted)
    if (status == PhoneModelStatus.UNAVAILABLE) other()
    if (!panel || !available) return
    OrbitPanel(onDismiss = ::dismiss, strayTaps = false) {
        Column {
            OrbitPanelTitle(stringResource(R.string.first_phone_title), stringResource(R.string.ui_close), ::dismiss)
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(space.l),
                verticalArrangement = Arrangement.spacedBy(space.m)) {
                Text(stringResource(R.string.first_phone_small), style = OrbitTheme.type.bodySmall)
                Text(stringResource(R.string.first_phone_history), style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted)
                if (status != PhoneModelStatus.AVAILABLE) {
                    val size = progress?.totalBytes
                    Text(when {
                        size != null -> stringResource(R.string.first_phone_bytes,
                            Formatter.formatShortFileSize(context, progress!!.downloadedBytes), Formatter.formatShortFileSize(context, size))
                        downloading || status == PhoneModelStatus.DOWNLOADING -> stringResource(R.string.first_phone_downloading)
                        else -> stringResource(R.string.first_phone_download_size)
                    }, style = OrbitTheme.type.bodyMedium)
                    OrbitButton(stringResource(if (status == PhoneModelStatus.DOWNLOADING) R.string.first_phone_follow_download
                        else R.string.first_phone_download), {
                        if (work != null) return@OrbitButton
                        failure = null; progress = null; downloading = true
                        work = scope.launch(start = CoroutineStart.LAZY) {
                            try {
                                model.download().collect { event ->
                                    when (event) {
                                        is PhoneDownload.Progress -> progress = event
                                        PhoneDownload.Ready -> status = PhoneModelStatus.AVAILABLE
                                        PhoneDownload.Failed -> failure = R.string.first_phone_download_failed
                                    }
                                }
                            } finally { if (work === currentCoroutineContext().job) { downloading = false; work = null } }
                        }
                        work?.start()
                    }, Modifier.fillMaxWidth(), enabled = work == null)
                } else {
                    OrbitTextField(question, { question = it; failure = null; unsavedAnswer = null },
                        stringResource(R.string.first_phone_question), Modifier.fillMaxWidth(),
                        enabled = work == null, singleLine = false, maxLines = 4)
                    OrbitButton(stringResource(R.string.first_phone_ask), {
                        if (work != null || question.isBlank()) return@OrbitButton
                        val prompt = question.trim()
                        failure = null; unsavedAnswer = null
                        work = scope.launch(start = CoroutineStart.LAZY) {
                            try {
                                val result = model.answer(prompt)
                                currentCoroutineContext().ensureActive()
                                when (result) {
                                    is PhoneAnswer.Text -> if (save(prompt, result.value)) panel = false else {
                                        unsavedAnswer = result.value; failure = R.string.first_phone_not_saved
                                    }
                                    PhoneAnswer.Busy -> failure = R.string.first_phone_busy
                                    PhoneAnswer.BatteryQuota -> failure = R.string.first_phone_quota
                                    PhoneAnswer.Unavailable -> failure = R.string.first_phone_unavailable
                                    PhoneAnswer.Failed -> failure = R.string.first_phone_failed
                                }
                            } finally { if (work === currentCoroutineContext().job) work = null }
                        }
                        work?.start()
                    }, Modifier.fillMaxWidth(), enabled = question.isNotBlank(), loading = work != null)
                }
                unsavedAnswer?.let { Text(it, style = OrbitTheme.type.bodyLarge) }
                failure?.let { id ->
                    OrbitProblem(stringResource(id))
                    OrbitButton(stringResource(R.string.first_phone_hosted), {
                        dismiss(); onHosted(question)
                    }, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Secondary)
                }
            }
        }
    }
}
