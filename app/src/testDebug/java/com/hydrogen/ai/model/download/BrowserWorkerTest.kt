package com.hydrogen.ai.model.download

import android.app.Application
import androidx.work.NetworkType
import androidx.work.WorkInfo
import com.hydrogen.ai.model.offline.ModelStore
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BrowserWorkerTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val weights = ModelFileRef("test/demo", "c".repeat(40), "demo.gguf", 490_000_000, "b".repeat(64))
    private val vision = weights.copy(size = 20_000_000, path = "mmproj.gguf", sha256 = "a".repeat(64))
    private val plan = ModelDownload(weights, "mit", vision)
    private val request get() = PhoneDownloadWorker.request(weights, "main", PhoneDownloadWorker.preferWifi(plan.bytes), plan)

    @Test fun thePairKeepsItsWifiRequirementAndProfileScopedRetryReason() {
        val work = request
        assertEquals(NetworkType.UNMETERED, work.workSpec.constraints.requiredNetworkType)
        val automatic = PhoneDownloadWorker.request(weights, "main", install = plan)
        assertEquals(NetworkType.UNMETERED, automatic.workSpec.constraints.requiredNetworkType)
        assertTrue(automatic.workSpec.input.getBoolean("wifi", false))
        assertEquals(NetworkType.CONNECTED,
            PhoneDownloadWorker.request(weights, "main", install = plan.copy(vision = null)).workSpec.constraints.requiredNetworkType)
        assertEquals(plan, PhoneDownloadWorker.selection(work.workSpec.input, weights))
        val pending = WorkInfo(work.id, WorkInfo.State.ENQUEUED, work.tags)
        assertEquals(PhoneDownloadReason.WAITING_WIFI, PhoneDownloadWorker.status(ctx, pending))
        val receipts = PhoneDownloadReceipts(File(ctx.filesDir, ModelStore.FOLDER))
        assertTrue(receipts.begin(weights.sha256, work.id, 0))
        assertTrue(receipts.record(weights.sha256, work.id, 0, PhoneDownloadReason.RETRY_FOREGROUND))
        assertEquals(PhoneDownloadReason.RETRY_FOREGROUND, PhoneDownloadWorker.status(ctx, pending))
        assertEquals(PhoneDownloadReason.WAITING_WIFI, PhoneDownloadWorker.status(ctx,
            WorkInfo(UUID.randomUUID(), WorkInfo.State.ENQUEUED, work.tags)))
    }

    @Test fun anExplicitPauseSurvivesLateCallbacksAndDoesNotApplyToOtherWork() {
        val work = request
        val receipts = PhoneDownloadReceipts(File(ctx.filesDir, ModelStore.FOLDER))
        assertTrue(receipts.paused(weights.sha256, work.id, 1))
        assertFalse(receipts.begin(weights.sha256, work.id, 1))
        assertFalse(receipts.record(weights.sha256, work.id, 0, PhoneDownloadReason.APP_CANCELLED))
        val paused = WorkInfo(work.id, WorkInfo.State.CANCELLED, work.tags,
            stopReason = WorkInfo.STOP_REASON_CANCELLED_BY_APP)
        assertEquals(PhoneDownloadReason.PAUSED, PhoneDownloadWorker.status(ctx, paused))
        assertNotEquals(PhoneDownloadReason.PAUSED, PhoneDownloadWorker.status(ctx,
            WorkInfo(UUID.randomUUID(), WorkInfo.State.CANCELLED, work.tags)))
        assertThrows(IllegalArgumentException::class.java) { PhoneDownloadWorker.pause(ctx, plan.copy(vision = null), paused) }
    }
}
