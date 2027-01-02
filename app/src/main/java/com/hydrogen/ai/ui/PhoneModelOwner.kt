package com.hydrogen.ai.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.hydrogen.ai.R
import com.hydrogen.ai.data.profile
import com.hydrogen.ai.model.OpenAiProtocol
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.model.download.ModelFileRef
import com.hydrogen.ai.model.download.PhoneDownloadReason
import com.hydrogen.ai.model.download.PhoneDownloadWorker
import com.hydrogen.ai.model.offline.InstalledModel
import com.hydrogen.ai.model.offline.ModelStore
import com.hydrogen.ai.model.offline.PhoneModelFileUse
import com.hydrogen.ai.model.offline.SpeedEstimator
import com.hydrogen.ai.model.offline.rememberModelDocumentPicker
import com.hydrogen.ai.ondevice.PhoneModelOffer
import com.hydrogen.ai.ondevice.PhoneOffers
import com.hydrogen.ai.ui.components.OrbitNotices
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the recommended file is, from nothing on this phone to ready for a chat. */
internal sealed interface PhoneModelTransfer {
    data object None : PhoneModelTransfer
    /** [message] says what Android is waiting for. */
    data class Waiting(val message: Int) : PhoneModelTransfer
    data class Running(val bytes: Long) : PhoneModelTransfer
    data class Failed(val message: Int) : PhoneModelTransfer
    data class Ready(val id: String) : PhoneModelTransfer
}

internal fun PhoneModelOffer.ref() = ModelFileRef(repo, revision, file, bytes, sha256)

/** The same name [PhoneDownloadWorker.enqueue] gives its unique work. */
internal fun phoneDownloadName(profile: String, offer: PhoneModelOffer) = "model-file-$profile-${offer.sha256}"

/**
 * Makes a finished download a model Pagoda can use. [com.hydrogen.ai.model.download.VerifiedModelTransfer] moves a file
 * to its digest name only after checking its SHA-256, so a file there with the right size is the offered one.
 */
internal fun installFinishedDownload(context: Context, offer: PhoneModelOffer): Boolean {
    val store = ModelStore(context.filesDir)
    if (store.resolve(offer.sha256) != null) return true
    val file = File(File(context.filesDir, ModelStore.FOLDER), "${offer.sha256}.gguf")
    if (!file.isFile || file.length() != offer.bytes) return false
    val use = PhoneModelFileUse.claim(offer.sha256) ?: return false
    use.use {
        store.put(InstalledModel(offer.repo, offer.file, offer.sha256, offer.bytes, offer.licence, offer.quant, offer.parameters))
        // A crash noted for an older copy says nothing about this one.
        PhoneModelFileUse.clearReceipt(context, offer.sha256)
    }
    return store.resolve(offer.sha256) != null
}

internal fun phoneModelTransfer(context: Context, offer: PhoneModelOffer, pollMs: Long = 1_000): Flow<PhoneModelTransfer> = channelFlow {
    val ctx = context.applicationContext
    val part = File(File(ctx.filesDir, ModelStore.FOLDER), "${offer.sha256}.part")
    suspend fun ready(): Boolean {
        val done = try { installFinishedDownload(ctx, offer) } catch (_: IOException) { false }
        if (done) send(PhoneModelTransfer.Ready("gguf:${offer.sha256}"))
        return done
    }
    if (ready()) return@channelFlow
    WorkManager.getInstance(ctx).getWorkInfosForUniqueWorkFlow(phoneDownloadName(ctx.profile, offer)).collectLatest { all ->
        val info = all.firstOrNull { !it.state.isFinished } ?: all.lastOrNull()
        val reason = info?.let { PhoneDownloadWorker.status(ctx, it) }
        when (info?.state) {
            null -> send(PhoneModelTransfer.None)
            WorkInfo.State.RUNNING -> while (true) {
                send(PhoneModelTransfer.Running(part.length()))
                delay(pollMs)
            }
            // Removed again since: Android keeps the finished work for a while.
            WorkInfo.State.SUCCEEDED -> if (!ready()) send(PhoneModelTransfer.None)
            WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED ->
                send(PhoneModelTransfer.Waiting((reason ?: PhoneDownloadReason.QUEUED).message))
            WorkInfo.State.FAILED -> send(PhoneModelTransfer.Failed((reason ?: PhoneDownloadReason.UNKNOWN).message))
            WorkInfo.State.CANCELLED -> {
                // The worker notes who cancelled just after Android reports it. Your own Cancel is not a problem to show.
                var why = reason
                var tries = 0
                while (why != PhoneDownloadReason.USER_CANCELLED && tries++ < 10) {
                    delay(200)
                    why = PhoneDownloadWorker.status(ctx, info)
                }
                send(if (why == PhoneDownloadReason.USER_CANCELLED) PhoneModelTransfer.None
                    else PhoneModelTransfer.Failed((why ?: PhoneDownloadReason.UNKNOWN).message))
            }
        }
    }
}.distinctUntilChanged().flowOn(Dispatchers.IO)

/** Switches this chat to an installed file. Nothing is loaded or sent until the next message. */
internal fun ChatViewModel.choosePhoneModel(id: String) {
    val state = uiState.value
    if (state.isLoading || state.isSending || state.isDeletingLocalData) return
    val config = state.relayConfig
    saveRelaySettings(ProviderRoute.LOCAL_OFFLINE, "", id, null, config.maxContextTokensBudget, config.maxImagesPerRequest,
        config.streamingEnabled, config.rememberTokenInKeystore, webSearchEnabled = false,
        reasoningMode = ReasoningMode.AUTO, openAiProtocol = OpenAiProtocol.CHAT_COMPLETIONS)
}

/** The real operations behind [LocalPhoneModelActions]: downloads, imports and the files already on this phone. */
@Composable
internal fun rememberPhoneModelActions(canSelect: Boolean, select: (String) -> Unit): PhoneModelActions {
    val context = LocalContext.current.applicationContext
    val resources = LocalResources.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var installed by remember { mutableStateOf<List<ReadyPhoneFile>?>(null) }
    LaunchedEffect(context, lifecycle, revision) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            installed = withContext(Dispatchers.IO) {
                try {
                    // A download can finish while Pagoda is closed.
                    for (offer in PhoneOffers.ALL) installFinishedDownload(context, offer)
                    readInstalledPhoneSettings(context.filesDir)
                } catch (_: IOException) { null }
            }
            awaitCancellation()
        }
    }
    val import = rememberModelDocumentPicker { saved ->
        revision++
        OrbitNotices.show(resources.getString(if (saved) R.string.phone_model_imported else R.string.phone_model_import_failed))
    }
    val soc = remember { phoneRatingSoc() }
    return PhoneModelActions(
        installed = installed,
        estimateTokensPerSecond = { SpeedEstimator.estimate(soc, it.parameters).tokensPerSecond },
        download = { request ->
            scope.launch(Dispatchers.IO) { PhoneDownloadWorker.enqueue(context, request.model.ref(), request.wifiOnly) }
        },
        cancel = { offer ->
            scope.launch(Dispatchers.IO) {
                try { PhoneDownloadWorker.cancel(context, offer.ref()) }
                // The card keeps showing what Android reports, so it can be cancelled again.
                catch (_: java.util.concurrent.TimeoutException) { }
                catch (_: java.util.concurrent.ExecutionException) { }
                catch (_: IOException) { }
            }
        },
        transfer = { phoneModelTransfer(context, it) },
        select = select.takeIf { canSelect },
        importFile = import,
    )
}
