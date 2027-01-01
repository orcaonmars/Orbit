package com.hydrogen.ai.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.hydrogen.ai.R
import com.hydrogen.ai.data.profile
import com.hydrogen.ai.desktop.DeskFix
import com.hydrogen.ai.model.download.ModelDownload
import com.hydrogen.ai.model.download.PhoneDownloadReason
import com.hydrogen.ai.model.download.PhoneDownloadWorker
import com.hydrogen.ai.model.offline.HubModelLink
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitListRow
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.components.OrbitSheet
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A sender can include the page title as the subject. Only the unmodified text extra is a candidate. */
internal fun sharedModelLink(intent: Intent?): String? = runCatching {
    if (intent?.action != Intent.ACTION_SEND || intent.type?.substringBefore(';') != "text/plain" ||
        DeskFix.isEntry(intent) || intent.hasExtra(Intent.EXTRA_STREAM)) return null
    val clip = intent.clipData
    if (clip != null && (clip.itemCount != 1 || clip.getItemAt(0).uri != null || clip.getItemAt(0).intent != null)) return null
    val raw = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: return null
    val clipText = clip?.getItemAt(0)?.text
    if (clipText != null && clipText.toString().trim() != raw.trim()) return null
    raw.takeIf { HubModelLink.parse(it) != null }?.trim()
}.getOrNull()

@Composable
internal fun PhoneBrowserEntry(enabled: Boolean) {
    var open by rememberSaveable { mutableStateOf(false) }
    OrbitListRow(stringResource(R.string.hub_browser_browse), { open = true },
        modifier = Modifier.padding(bottom = OrbitTheme.space.m),
        subtitle = stringResource(R.string.hub_browser_browse_hint), enabled = enabled, showChevron = true)
    if (open && enabled) PhoneModelBrowser { open = false }
}

@Composable
internal fun PhoneModelBrowser(link: String = "", onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val profile = ctx.profile
    val saver = remember(profile) {
        listSaver<BrowserTransfer?, String>(
            save = { it?.save(profile).orEmpty() },
            restore = { BrowserTransfer.restore(profile, it) }
        )
    }
    var transfer by rememberSaveable(profile, link, stateSaver = saver) { mutableStateOf<BrowserTransfer?>(null) }
    val catalog = remember(ctx, link) { PhoneHubCatalog(ctx) { transfer = BrowserTransfer(it) } }
    val current = transfer
    if (current == null) {
        HuggingFaceBrowser(catalog, catalog.limit, link, onDismiss)
    } else {
        key(current) {
            ModelDownloadSheet(current.plan, current.work, { transfer = current.copy(work = it) }, onDismiss)
        }
    }
}

private data class TransferUpdate(val info: WorkInfo?, val reason: PhoneDownloadReason?)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelDownloadSheet(plan: ModelDownload, work: UUID?, change: (UUID?) -> Unit, close: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val manager = remember(ctx) { WorkManager.getInstance(ctx) }
    var failed by remember { mutableStateOf(false) }
    var pauseFailed by remember { mutableStateOf(false) }
    LaunchedEffect(plan, work, failed) {
        if (work == null && !failed) {
            try {
                change(withContext(Dispatchers.IO) { PhoneDownloadWorker.enqueue(ctx, plan) })
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { failed = true }
        }
    }
    val update = work?.let { id ->
        val request = remember(id) {
            manager.getWorkInfoByIdFlow(id).map { info ->
                TransferUpdate(info, info?.let { PhoneDownloadWorker.status(ctx, it) })
            }.flowOn(Dispatchers.IO)
        }
        request.collectAsStateWithLifecycle(initialValue = null).value
    }
    val info = update?.info
    val reason = update?.reason
    val space = OrbitTheme.space
    OrbitSheet(onDismiss = close) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = space.l).padding(bottom = space.l),
            verticalArrangement = Arrangement.spacedBy(space.m)) {
            Text(plan.model.path, style = OrbitTheme.type.titleMedium)
            when {
                update != null && reason == null -> OrbitProblem(stringResource(R.string.model_transfer_unknown))
                failed || info?.state == WorkInfo.State.FAILED -> {
                    val error = when (reason) {
                        PhoneDownloadReason.STORAGE -> R.string.hub_browser_disk_error
                        PhoneDownloadReason.METADATA, PhoneDownloadReason.VERIFICATION -> R.string.hub_browser_download_invalid
                        else -> reason?.message ?: R.string.hub_browser_download_error
                    }
                    OrbitProblem(stringResource(error))
                    if (reason != PhoneDownloadReason.PROFILE_CHANGED && error != R.string.hub_browser_download_invalid) {
                        OrbitButton(stringResource(R.string.reply_try_again), {
                            if (failed) failed = false else change(null)
                        }, Modifier.fillMaxWidth())
                    }
                }
                info?.state == WorkInfo.State.SUCCEEDED -> Text(stringResource(R.string.hub_browser_ready))
                info?.state == WorkInfo.State.CANCELLED -> {
                    Text(stringResource(reason?.message ?: R.string.model_transfer_unknown))
                    OrbitButton(stringResource(R.string.ui_continue), { change(null) }, Modifier.fillMaxWidth())
                }
                else -> {
                    val message = when (val status = reason) {
                        null -> R.string.model_transfer_queued
                        PhoneDownloadReason.WAITING_WIFI -> R.string.hub_browser_wifi
                        PhoneDownloadReason.RUNNING -> R.string.hub_browser_transfer
                        else -> status.message
                    }
                    Text(stringResource(message))
                    if (pauseFailed) OrbitProblem(stringResource(R.string.hub_browser_pause_failed))
                    if (info != null) OrbitButton(stringResource(R.string.hub_browser_pause), {
                        scope.launch {
                            pauseFailed = false
                            try {
                                withContext(Dispatchers.IO) { PhoneDownloadWorker.pause(ctx, plan, info) }
                            } catch (e: CancellationException) { throw e }
                              catch (_: Exception) { pauseFailed = true }
                        }
                    }, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Secondary)
                }
            }
            OrbitButton(stringResource(R.string.ui_close), close, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Ghost)
        }
    }
}
