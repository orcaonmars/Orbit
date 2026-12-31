package com.hydrogen.ai.ondevice

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MlKitPhoneModelTest {
    private class Fake(var feature: Int) : PhoneModelCalls {
        var statusReads = 0
        var downloads = 0
        var closed = 0
        val prompts = mutableListOf<String>()
        var response: suspend (String) -> String? = { "Two moons." }
        var events: Flow<DownloadStatus> = flowOf(DownloadStatus.DownloadCompleted)
        override suspend fun status() = feature.also { statusReads++ }
        override fun download() = events.also { downloads++ }
        override suspend fun generate(text: String) = response(text.also { prompts.add(it) })
        override fun close() { closed++ }
    }

    @Test fun noSdkInitializationUntilForegroundAndNoReuseAfterClose() = runBlocking {
        var foreground = false
        var creations = 0
        val calls = Fake(FeatureStatus.AVAILABLE)
        val model = MlKitPhoneModel({ foreground }) { calls.also { creations++ } }
        assertEquals(PhoneModelStatus.UNAVAILABLE, model.status())
        assertEquals(listOf(PhoneDownload.Failed), model.download().toList())
        assertEquals(PhoneAnswer.Unavailable, model.answer("A question"))
        assertEquals(0, creations)
        foreground = true
        assertEquals(PhoneModelStatus.AVAILABLE, model.status())
        assertEquals(PhoneAnswer.Text("Two moons."), model.answer("How many moons does Mars have?"))
        assertEquals(listOf("How many moons does Mars have?"), calls.prompts)
        model.close()
        model.close()
        assertEquals(PhoneModelStatus.UNAVAILABLE, model.status())
        assertEquals(1, calls.closed)
        assertEquals(1, creations)
    }

    @Test fun firstRunSamplesOnlyAnAvailableCompletedLocalAnswer() = runBlocking {
        val calls = Fake(FeatureStatus.DOWNLOADABLE)
        val samples = mutableListOf<Pair<String, Long>>()
        var clock = 0L
        val model = MlKitPhoneModel({ true }, { answer, elapsed -> samples += answer to elapsed }, { clock }) { calls }
        assertEquals(PhoneAnswer.Unavailable, model.answer("Hello"))
        calls.feature = FeatureStatus.AVAILABLE
        calls.response = { clock += 400_000_000L; "One word." }
        assertEquals(PhoneAnswer.Text("One word."), model.answer("Hello"))
        calls.response = { " " }
        assertEquals(PhoneAnswer.Failed, model.answer("Hello"))
        assertEquals(listOf("One word." to 400_000_000L), samples)
    }

    @Test fun checkingOrAskingNeverDownloadsEvenWithUnknownStatus() = runBlocking {
        val calls = Fake(FeatureStatus.DOWNLOADABLE)
        val model = MlKitPhoneModel({ true }) { calls }
        for ((flag, status) in listOf(
            FeatureStatus.DOWNLOADABLE to PhoneModelStatus.DOWNLOADABLE,
            FeatureStatus.DOWNLOADING to PhoneModelStatus.DOWNLOADING,
            FeatureStatus.UNAVAILABLE to PhoneModelStatus.UNAVAILABLE,
            999 to PhoneModelStatus.UNAVAILABLE,
        )) {
            calls.feature = flag
            assertEquals(status, model.status())
            assertEquals(PhoneAnswer.Unavailable, model.answer("Hello"))
        }
        assertEquals(emptyList<String>(), calls.prompts)
        assertEquals(0, calls.downloads)
        assertEquals(listOf(PhoneDownload.Failed), model.download().toList())
        assertEquals(0, calls.downloads)
    }

    @Test fun reportsOnlyRealBytesAndAnExplicitCompletion() = runBlocking {
        val calls = Fake(FeatureStatus.DOWNLOADING)
        calls.events = flowOf(
            DownloadStatus.DownloadProgress(7), DownloadStatus.DownloadStarted(1200),
            DownloadStatus.DownloadProgress(72), DownloadStatus.DownloadCompleted,
        )
        val model = MlKitPhoneModel({ true }) { calls }
        assertEquals(listOf(PhoneDownload.Progress(7, null), PhoneDownload.Progress(0, 1200),
            PhoneDownload.Progress(72, 1200), PhoneDownload.Ready), model.download().toList())
        calls.events = flowOf(DownloadStatus.DownloadStarted(-1))
        assertEquals(listOf(PhoneDownload.Progress(0, null), PhoneDownload.Failed), model.download().toList())
        calls.feature = FeatureStatus.AVAILABLE
        assertEquals(listOf(PhoneDownload.Ready), model.download().toList())
        assertEquals(2, calls.downloads)
    }

    @Test fun cancellationIsNotPresentedAsFailureOrCloudFallback() {
        val calls = Fake(FeatureStatus.AVAILABLE)
        val model = MlKitPhoneModel({ true }) { calls }
        calls.response = { throw CancellationException("screen stopped") }
        assertThrows(CancellationException::class.java) { runBlocking { model.answer("A question") } }
        calls.feature = FeatureStatus.DOWNLOADABLE
        calls.events = flow { throw CancellationException("screen stopped") }
        assertThrows(CancellationException::class.java) { runBlocking { model.download().toList() } }
    }

    @Test fun reportsNoTextOrLostForegroundWithoutLeakingAnAnswer() = runBlocking {
        var foreground = true
        val calls = Fake(FeatureStatus.AVAILABLE)
        val model = MlKitPhoneModel({ foreground }) { calls }
        calls.response = { "   " }
        assertEquals(PhoneAnswer.Failed, model.answer("Hello"))
        calls.response = { foreground = false; "A late answer" }
        assertEquals(PhoneAnswer.Unavailable, model.answer("Hello"))
    }

    @Test fun onlyResourceFailuresSuggestHostedHandoff() {
        assertEquals(PhoneAnswer.Busy, MlKitPhoneModel.failure(GenAiException.ErrorCode.BUSY))
        assertEquals(PhoneAnswer.BatteryQuota, MlKitPhoneModel.failure(GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED))
        assertEquals(PhoneAnswer.Unavailable, MlKitPhoneModel.failure(GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED))
        assertEquals(PhoneAnswer.Failed, MlKitPhoneModel.failure(GenAiException.ErrorCode.RESPONSE_PROCESSING_ERROR))
    }
}
