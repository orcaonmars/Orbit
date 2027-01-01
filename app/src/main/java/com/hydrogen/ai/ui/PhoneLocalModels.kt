package com.hydrogen.ai.ui

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Process
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hydrogen.ai.R
import com.hydrogen.ai.ondevice.NanoDiagnosticsConsent
import com.hydrogen.ai.ondevice.PhoneDownload
import com.hydrogen.ai.ondevice.PhoneHardware
import com.hydrogen.ai.ondevice.PhoneModelOffer
import com.hydrogen.ai.ondevice.PhoneModelRequest
import com.hydrogen.ai.ondevice.PhoneModelStatus
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import com.hydrogen.ai.ui.components.OrbitListRow
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.components.OrbitSwitch
import com.hydrogen.ai.ui.components.orbitToggle
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import java.text.NumberFormat

internal val LocalPhoneHardware = staticCompositionLocalOf<(Context) -> PhoneHardware> {
    { context ->
        val manager = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo()
        manager?.getMemoryInfo(memory)
        memory.toPhoneHardware(Process.is64Bit() && Build.SUPPORTED_64_BIT_ABIS.contains("arm64-v8a"))
    }
}

internal fun ActivityManager.MemoryInfo.toPhoneHardware(arm64: Boolean) = PhoneHardware(
    arm64 = arm64,
    ramBytes = totalMem,
    advertisedRamBytes = if (Build.VERSION.SDK_INT >= 34) advertisedMem else 0,
)

/** UI contract for the verified model inventory and download/navigation owner.
 * Null means this operation is not supported by the current build. No simulated installs or URLs to other apps.
 */
internal data class PhoneModelActions(
    val installed: List<ReadyPhoneFile>? = null,
    val estimateTokensPerSecond: ((PhoneModelOffer) -> Double?)? = null,
    val download: ((PhoneModelRequest) -> Unit)? = null,
    val cancel: ((PhoneModelOffer) -> Unit)? = null,
    /** Follows one offered file while its card is on screen. */
    val transfer: ((PhoneModelOffer) -> Flow<PhoneModelTransfer>)? = null,
    val select: ((String) -> Unit)? = null,
    val importFile: (() -> Unit)? = null,
    val pasteLink: (() -> Unit)? = null,
    val browse: (() -> Unit)? = null,
)

internal val LocalPhoneModelActions = staticCompositionLocalOf { PhoneModelActions() }

@Composable
private fun currentPhone(): PhoneHardware {
    val context = LocalContext.current
    val read = LocalPhoneHardware.current
    return remember(context, read) { read(context) }
}

/** The download this phone gets, or null when the phone or this build can't run one. */
@Composable
internal fun offeredPhoneModel(): PhoneModelOffer? =
    currentPhone().recommendation().takeIf { LocalPhoneModelActions.current.download != null }

/**
 * Shows one recommended download, and confirms its exact file and network preference before dispatch. It then follows
 * the download until the file can answer. Nothing is shown when no download is offered.
 */
@Composable
internal fun PhoneModelRecommendation(settings: Boolean = false) {
    val offer = offeredPhoneModel() ?: return
    val actions = LocalPhoneModelActions.current
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val space = OrbitTheme.space
    val follow by rememberUpdatedState(actions.transfer)
    val transfer by produceState<PhoneModelTransfer>(PhoneModelTransfer.None, offer, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { follow?.invoke(offer)?.collect { value = it } }
    }
    val estimate = actions.estimateTokensPerSecond?.invoke(offer)?.takeIf { it.isFinite() && it > 0.0 }
    val reference = 2_000_000_000.0 / offer.parameters * 2.0 // Core SpeedEstimator's conservative unknown-SoC CPU seed.
    val speed = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(estimate ?: reference)
    var confirm by remember(offer) { mutableStateOf(false) }
    var wifi by remember(offer) { mutableStateOf(true) }
    val size = Formatter.formatShortFileSize(context, offer.bytes)
    val detail = stringResource(R.string.phone_model_metadata, offer.quant, size, offer.licence)
    // On the welcome screen this is the one filled button.
    val main = if (settings) OrbitButtonStyle.Secondary else OrbitButtonStyle.Primary
    Surface(shape = OrbitTheme.shapes.l, color = OrbitTheme.colors.surface) {
        Column(Modifier.fillMaxWidth().padding(space.l), verticalArrangement = Arrangement.spacedBy(space.s)) {
            Text(
                stringResource(if (settings) R.string.phone_model_recommended else R.string.phone_model_title),
                style = OrbitTheme.type.titleSmall, modifier = Modifier.semantics { heading() },
            )
            Text(offer.title, style = OrbitTheme.type.bodyLarge)
            Text(detail, style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted)
            Text(
                stringResource(if (estimate == null) R.string.phone_model_reference_speed else R.string.phone_model_speed, speed),
                style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted,
            )
            when (val now = transfer) {
                is PhoneModelTransfer.Ready -> {
                    Text(stringResource(R.string.phone_model_downloaded), style = OrbitTheme.type.bodyMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    OrbitButton(stringResource(R.string.phone_model_use), { actions.select?.invoke(now.id) },
                        Modifier.fillMaxWidth(), style = main, enabled = actions.select != null)
                }
                is PhoneModelTransfer.Running, is PhoneModelTransfer.Waiting -> {
                    if (now is PhoneModelTransfer.Running) {
                        Text(stringResource(R.string.first_phone_bytes, Formatter.formatShortFileSize(context, now.bytes), size),
                            style = OrbitTheme.type.bodyMedium)
                        LinearProgressIndicator({ (now.bytes.toFloat() / offer.bytes).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                    } else if (now is PhoneModelTransfer.Waiting) Text(stringResource(now.message), style = OrbitTheme.type.bodyMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    actions.cancel?.let { cancel ->
                        OrbitButton(stringResource(R.string.phone_model_cancel), { cancel(offer) }, Modifier.fillMaxWidth(),
                            style = OrbitButtonStyle.Secondary)
                    }
                }
                is PhoneModelTransfer.Failed, PhoneModelTransfer.None -> {
                    if (now is PhoneModelTransfer.Failed) OrbitProblem(stringResource(now.message))
                    OrbitButton(stringResource(R.string.first_phone_download), {
                        wifi = true
                        confirm = true
                    }, Modifier.fillMaxWidth(), style = main)
                    Text(stringResource(R.string.phone_model_wifi_default), style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted)
                }
            }
        }
    }
    if (!settings) Spacer(Modifier.height(space.l))
    val download = actions.download
    if (confirm && download != null) OrbitDialog(
        title = stringResource(R.string.phone_model_confirm),
        onDismiss = { confirm = false },
        confirm = OrbitDialogAction(stringResource(R.string.first_phone_download)) {
            confirm = false
            download(PhoneModelRequest(offer, wifi))
        },
        dismiss = OrbitDialogAction(stringResource(R.string.saved_prompts_cancel)) { confirm = false },
    ) {
        Text(stringResource(R.string.phone_model_confirm_detail, offer.title, size, offer.licence))
        Text(offer.repo + "/" + offer.file, style = OrbitTheme.type.bodySmall)
        Row(
            Modifier.fillMaxWidth().heightIn(min = space.touch).orbitToggle(wifi) { wifi = it },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(space.m),
        ) {
            Text(stringResource(R.string.phone_model_wifi), modifier = Modifier.weight(1f))
            OrbitSwitch(wifi)
        }
    }
}

@Composable
internal fun PhoneModelSettingsGroup(chooseRegistered: ((String) -> Unit)? = null) {
    val hardware = currentPhone()
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val factory = LocalFirstPhoneFactory.current
    val nano = remember(context, lifecycle, factory) {
        factory(context) { lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
    }
    val actions = LocalPhoneModelActions.current
    val registry = LocalPhoneSettingsRegistry.current
    val hasActions = actions.installed != null || actions.download != null || actions.importFile != null ||
        actions.pasteLink != null || actions.browse != null
    if (nano == null && registry == null && (!hasActions || hardware.recommendation() == null)) return
    val read = registry?.read
    var inventory by remember(read) { mutableStateOf<List<ReadyPhoneFile>?>(null) }
    var readFailed by remember(read) { mutableStateOf(false) }
    LaunchedEffect(read, lifecycle) {
        if (read != null) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                inventory = withContext(Dispatchers.IO) { read() }
                readFailed = false
            } catch (_: java.io.IOException) { inventory = null; readFailed = true }
            kotlinx.coroutines.awaitCancellation()
        }
    }
    val spacing = OrbitTheme.space
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.s)) {
        Text(stringResource(R.string.phone_model_title), style = OrbitTheme.type.titleMedium,
            modifier = Modifier.semantics { heading() })
        if (nano != null) {
            val scope = rememberCoroutineScope()
            var status by remember(nano) { mutableStateOf<PhoneModelStatus?>(null) }
            var work by remember(nano) { mutableStateOf<Job?>(null) }
            var consentFailure by remember(nano) { mutableStateOf(false) }
            var failure by remember(nano) { mutableStateOf(false) }
            var progress by remember(nano) { mutableStateOf<PhoneDownload.Progress?>(null) }
            DisposableEffect(nano, lifecycle) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_STOP) { work?.cancel(); work = null; progress = null; status = null }
                }
                lifecycle.addObserver(observer)
                onDispose { lifecycle.removeObserver(observer); work?.cancel(); nano.close() }
            }
            OrbitListRow(
                title = "Gemini Nano",
                subtitle = progress?.takeIf { status == PhoneModelStatus.DOWNLOADING && it.totalBytes != null }?.let {
                    stringResource(R.string.first_phone_bytes, Formatter.formatShortFileSize(context, it.downloadedBytes),
                        Formatter.formatShortFileSize(context, requireNotNull(it.totalBytes)))
                } ?: stringResource(when (status) {
                    null -> R.string.first_phone_notice
                    PhoneModelStatus.AVAILABLE -> R.string.phone_model_ready
                    PhoneModelStatus.UNAVAILABLE -> R.string.first_phone_unavailable
                    PhoneModelStatus.DOWNLOADING -> R.string.first_phone_downloading
                    PhoneModelStatus.DOWNLOADABLE -> R.string.first_phone_download_size
                }),
                enabled = work == null,
                onClick = {
                    if (work == null) {
                        failure = false
                        work = scope.launch(start = CoroutineStart.LAZY) {
                            try {
                                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
                                consentFailure = !withContext(Dispatchers.IO) {
                                    NanoDiagnosticsConsent.allow(context)
                                }
                                if (!consentFailure && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) status = nano.status()
                            }
                            finally { if (work === currentCoroutineContext().job) work = null }
                        }
                        work?.start()
                    }
                },
                trailingText = stringResource(R.string.first_phone_check),
            )
            if (consentFailure) Text(stringResource(R.string.phone_model_consent_save_failed), style = OrbitTheme.type.bodySmall)
            if (status == PhoneModelStatus.DOWNLOADABLE || status == PhoneModelStatus.DOWNLOADING) {
                OrbitButton(stringResource(R.string.first_phone_download), {
                    if (work == null) {
                        failure = false
                        work = scope.launch(start = CoroutineStart.LAZY) {
                            try {
                                nano.download().collect { event ->
                                    when (event) {
                                        PhoneDownload.Ready -> status = PhoneModelStatus.AVAILABLE
                                        PhoneDownload.Failed -> { status = PhoneModelStatus.DOWNLOADABLE; failure = true }
                                        is PhoneDownload.Progress -> { progress = event; status = PhoneModelStatus.DOWNLOADING }
                                    }
                                }
                            } finally { if (work === currentCoroutineContext().job) work = null }
                        }
                        work?.start()
                    }
                }, Modifier.fillMaxWidth(), enabled = work == null, style = OrbitButtonStyle.Secondary)
                if (failure) Text(stringResource(R.string.first_phone_download_failed), style = OrbitTheme.type.bodySmall)

            }
        }
        PhoneModelRecommendation(settings = true)
        if (read != null || actions.installed != null) {
            Text(stringResource(R.string.phone_model_installed), style = OrbitTheme.type.titleSmall,
                modifier = Modifier.semantics { heading() })
            val files = (inventory.orEmpty() + actions.installed.orEmpty()).distinctBy { it.id }
            if (readFailed) Text(stringResource(R.string.phone_model_inventory_error), style = OrbitTheme.type.bodySmall)
            else if (files.isEmpty() && (read == null || inventory != null))
                Text(stringResource(R.string.phone_model_no_files), style = OrbitTheme.type.bodySmall)
            files.forEach { file ->
                val select = if (inventory?.any { it.id == file.id } == true)
                    chooseRegistered.takeIf { registry?.canSelect == true } else actions.select
                OrbitListRow(file.title, onClick = { select?.invoke(file.id) },
                    subtitle = Formatter.formatShortFileSize(context, file.bytes), enabled = select != null)
            }
        }
        if (hardware.recommendation() != null) {
            listOf(R.string.phone_model_import to actions.importFile,
                R.string.phone_model_paste to actions.pasteLink, R.string.phone_model_browse to actions.browse).forEach { (label, open) ->
                if (open != null) OrbitListRow(stringResource(label), onClick = open, showChevron = true)
            }
        }
    }
}
