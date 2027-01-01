package com.hydrogen.ai.ondevice

import android.content.Context
import android.content.pm.PackageManager
import com.google.mlkit.common.MlKit
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.Generation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow

internal interface PhoneModelCalls : AutoCloseable {
    suspend fun status(): Int
    fun download(): Flow<DownloadStatus>
    suspend fun generate(text: String): String?
}

/** Construct after informed opt-in. No client, download, generation or network fallback on construction. */
internal class MlKitPhoneModel internal constructor(
    private val isForeground: () -> Boolean,
    private val sample: (suspend (String, Long) -> Unit)? = null,
    private val now: () -> Long = System::nanoTime,
    private val create: () -> PhoneModelCalls,
) : PhoneModel {
    constructor(context: Context, isForeground: () -> Boolean) :
        this(isForeground, { text, elapsed ->
            val rate = com.hydrogen.ai.network.PhoneWordSpeed.rate(text, elapsed)
            if (rate != null) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.hydrogen.ai.network.PhoneModelSpeedTest.recordNano(context.applicationContext, rate)
            }
        }, create = createCalls(context.applicationContext))

    private var instance: PhoneModelCalls? = null
    @Volatile private var closed = false
    private fun active() = !closed && isForeground()

    @Synchronized
    private fun client(): PhoneModelCalls? =
        if (!active()) null else instance ?: create().also { instance = it }

    override suspend fun status(): PhoneModelStatus = try {
        when (client()?.status()) {
            FeatureStatus.AVAILABLE -> PhoneModelStatus.AVAILABLE
            FeatureStatus.DOWNLOADABLE -> PhoneModelStatus.DOWNLOADABLE
            FeatureStatus.DOWNLOADING -> PhoneModelStatus.DOWNLOADING
            else -> PhoneModelStatus.UNAVAILABLE
        }.takeIf { active() } ?: PhoneModelStatus.UNAVAILABLE
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        PhoneModelStatus.UNAVAILABLE
    }

    override fun download(): Flow<PhoneDownload> = flow {
        val model = client()
        val status = model?.status()
        if (model == null || !active() || status == FeatureStatus.UNAVAILABLE) {
            emit(PhoneDownload.Failed)
            return@flow
        }
        if (status == FeatureStatus.AVAILABLE) {
            emit(PhoneDownload.Ready)
            return@flow
        }
        if (status != FeatureStatus.DOWNLOADABLE && status != FeatureStatus.DOWNLOADING) {
            emit(PhoneDownload.Failed)
            return@flow
        }
        var total: Long? = null
        val terminal = model.download().firstOrNull { event ->
            if (!active()) return@firstOrNull true
            when (event) {
                is DownloadStatus.DownloadStarted -> {
                    total = event.bytesToDownload.takeIf { it > 0 }
                    emit(PhoneDownload.Progress(0, total))
                }
                is DownloadStatus.DownloadProgress ->
                    emit(PhoneDownload.Progress(event.totalBytesDownloaded.coerceAtLeast(0), total))
                is DownloadStatus.DownloadFailed, DownloadStatus.DownloadCompleted -> return@firstOrNull true
            }
            false
        }
        emit(if (active() && terminal == DownloadStatus.DownloadCompleted) PhoneDownload.Ready else PhoneDownload.Failed)
    }.catch { error ->
        if (error is CancellationException || error !is Exception) throw error
        emit(PhoneDownload.Failed)
    }

    override suspend fun answer(prompt: String): PhoneAnswer = answerWithTiming(prompt) {}

    override suspend fun answerWithTiming(prompt: String, onGenerated: (Long) -> Unit): PhoneAnswer {
        if (prompt.isBlank()) return PhoneAnswer.Failed
        return try {
            val model = client() ?: return PhoneAnswer.Unavailable
            // Some SDK calls implicitly acquire missing assets; never generate until the user has them.
            if (model.status() != FeatureStatus.AVAILABLE || !active()) return PhoneAnswer.Unavailable
            val start = now()
            val text = model.generate(prompt)
            val elapsed = now() - start
            if (!active()) PhoneAnswer.Unavailable
            else text?.takeIf { it.isNotBlank() }?.let {
                sample?.invoke(it, elapsed)
                if (active()) {
                    onGenerated(elapsed)
                    PhoneAnswer.Text(it)
                } else PhoneAnswer.Unavailable
            } ?: PhoneAnswer.Failed
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: GenAiException) {
            failure(error.errorCode)
        } catch (_: Exception) {
            PhoneAnswer.Failed
        }
    }

    @Synchronized
    override fun close() {
        closed = true
        instance?.close()
        instance = null
    }

    companion object {
        /** Local package lookup only. Presence is a hint, never a substitute for checkStatus(). */
        @Suppress("DEPRECATION")
        fun mayBeSupported(context: Context): Boolean = try {
            context.packageManager.getApplicationInfo("com.google.android.aicore", 0).enabled
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }

        internal fun failure(code: Int): PhoneAnswer = when (code) {
            GenAiException.ErrorCode.BUSY -> PhoneAnswer.Busy
            GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED -> PhoneAnswer.BatteryQuota
            GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED, GenAiException.ErrorCode.NOT_AVAILABLE,
            GenAiException.ErrorCode.NOT_SUPPORTED -> PhoneAnswer.Unavailable
            else -> PhoneAnswer.Failed
        }

        private var initialized = false
        @Synchronized private fun initialize(context: Context) {
            if (!initialized) {
                MlKit.initialize(context)
                initialized = true
            }
        }

        // The routed backend saves its own sample (also used by an explicit speed test).
        fun forRoutedChat(context: Context, foreground: () -> Boolean): MlKitPhoneModel =
            MlKitPhoneModel(foreground, create = createCalls(context.applicationContext))

        private fun createCalls(context: Context): () -> PhoneModelCalls = {
            initialize(context)
            val model = Generation.getClient()
            object : PhoneModelCalls {
                override suspend fun status() = model.checkStatus()
                override fun download() = model.download()
                override suspend fun generate(text: String) = model.generateContent(text).candidates.firstOrNull()?.text
                override fun close() = model.close()
            }
        }
    }
}
