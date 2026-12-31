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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.hydrogen.ai.R
import com.hydrogen.ai.model.download.ModelDownload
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A sender can include the page title as the subject. Only the unmodified text extra is a candidate. */
internal fun sharedModelLink(intent: Intent?): String? = runCatching {
    if (intent?.action != Intent.ACTION_SEND || intent.type?.substringBefore(';') != "text/plain" ||
        intent.hasExtra(Intent.EXTRA_STREAM)) return null
    val clip = intent.clipData
    if (clip != null && (clip.itemCount != 1 || clip.getItemAt(0).uri != null || clip.getItemAt(0).intent != null)) return null
    val raw = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: return null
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
    var selection by remember { mutableStateOf<ModelDownload?>(null) }
    var work by rememberSaveable { mutableStateOf<String?>(null) }
    val catalog = remember(ctx) { PhoneHubCatalog(ctx) { selection = it } }
    val pending = selection
    if (pending == null && work == null) {
        HuggingFaceBrowser(catalog, catalog.limit, link, onDismiss)
    } else {
        key(pending, work) {
            ModelDownloadSheet(pending, work, { work = it }, onDismiss)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelDownloadSheet(plan: ModelDownload?, work: String?, change: (String?) -> Unit, close: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val manager = remember(ctx) { WorkManager.getInstance(ctx) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(plan, work) {
        if (work == null && plan != null) {
            try {
                change(withContext(Dispatchers.IO) { PhoneDownloadWorker.enqueue(ctx, plan) }.toString())
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { failed = true }
        }
    }
    val info = work?.let {
        val request = remember(it) { manager.getWorkInfoByIdFlow(UUID.fromString(it)) }
        request.collectAsStateWithLifecycle(initialValue = null).value
    }
    val space = OrbitTheme.space
    OrbitSheet(onDismiss = close) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = space.l).padding(bottom = space.l),
            verticalArrangement = Arrangement.spacedBy(space.m)) {
            Text(plan?.model?.path ?: info?.tags?.firstOrNull { it.startsWith("file:") }?.removePrefix("file:")
                ?: stringResource(R.string.hub_browser_title), style = OrbitTheme.type.titleMedium)
            when {
                failed || info?.state == WorkInfo.State.FAILED -> {
                    val error = when (info?.outputData?.getString("reason")) {
                        "storage" -> R.string.hub_browser_disk_error
                        "metadata", "verification" -> R.string.hub_browser_download_invalid
                        else -> R.string.hub_browser_download_error
                    }
                    OrbitProblem(stringResource(error))
                    if (plan != null && !failed) {
                        OrbitButton(stringResource(R.string.reply_try_again), { change(null) }, Modifier.fillMaxWidth())
                    }
                }
                info?.state == WorkInfo.State.SUCCEEDED -> Text(stringResource(R.string.hub_browser_ready))
                info?.state == WorkInfo.State.CANCELLED -> {
                    Text(stringResource(R.string.hub_browser_paused))
                    if (plan != null) OrbitButton(stringResource(R.string.ui_continue), { change(null) }, Modifier.fillMaxWidth())
                }
                else -> {
                    val waiting = info?.state == WorkInfo.State.ENQUEUED && plan?.let { PhoneDownloadWorker.preferWifi(it.bytes) } == true
                    Text(stringResource(if (waiting) R.string.hub_browser_wifi else R.string.hub_browser_transfer))
                    if (info != null) OrbitButton(stringResource(R.string.hub_browser_pause), {
                        scope.launch(Dispatchers.IO) { manager.cancelWorkById(info.id) }
                    }, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Secondary)
                }
            }
            OrbitButton(stringResource(R.string.ui_close), close, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Ghost)
        }
    }
}
