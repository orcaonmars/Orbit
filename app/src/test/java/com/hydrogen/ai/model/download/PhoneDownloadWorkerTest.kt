package com.hydrogen.ai.model.download

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.net.ConnectivityManager
import com.hydrogen.ai.R
import androidx.work.WorkInfo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.testing.TestWorkerBuilder
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.Executor
import org.robolectric.Shadows.shadowOf
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@org.robolectric.annotation.Config(sdk = [35], application = android.app.Application::class)
@RunWith(RobolectricTestRunner::class)
class PhoneDownloadWorkerTest {
    private val ref = ModelFileRef("test/model", "3".repeat(40), "a.gguf", 500_000_001, "a".repeat(64))

    @Test fun failedDownloadLeavesAnExplanationAfterForegroundEnds() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val worker = TestWorkerBuilder<PhoneDownloadWorker>(
            context, Executor { it.run() }, inputData = Data.Builder().putString("profile", "main").build()
        ).build()
        val result = worker.doWork()
        assertTrue(result is ListenableWorker.Result.Failure)
        assertEquals("metadata", (result as ListenableWorker.Result.Failure).outputData.getString("reason"))
        val manager = context.getSystemService(NotificationManager::class.java)
        assertTrue("A stopped download needs a visible reason", shadowOf(manager).allNotifications.any {
            it.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ==
                context.getString(R.string.model_transfer_metadata) && it.flags and Notification.FLAG_ONGOING_EVENT == 0
        })
    }

    @Test fun deniedNotificationsDoNotLoseTheDurableFailureReason() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val request = PhoneDownloadWorker.request(ref, "main")
        val worker = TestWorkerBuilder<PhoneDownloadWorker>(context, Executor { it.run() },
            inputData = Data.Builder().putString("profile", "main").build()).build()
        val result = worker.doWork() as ListenableWorker.Result.Failure
        val info = WorkInfo(worker.id, WorkInfo.State.FAILED, request.tags, outputData = result.outputData)
        assertEquals(PhoneDownloadReason.METADATA, PhoneDownloadWorker.status(context, info))
        assertTrue(shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.isEmpty())
        val wrongProfile = WorkInfo(worker.id, WorkInfo.State.FAILED,
            PhoneDownloadWorker.request(ref, "b".repeat(16)).tags, outputData = result.outputData)
        assertNull(PhoneDownloadWorker.status(context, wrongProfile))
    }

    @Test fun networkLossLeavesAnExplanationAndRemainsResumable() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        val request = PhoneDownloadWorker.request(ref, "main")
        val worker = TestWorkerBuilder<PhoneDownloadWorker>(context, Executor { it.run() },
            inputData = request.workSpec.input).build()
        assertTrue(worker.doWork() is ListenableWorker.Result.Retry)
        val pending = WorkInfo(worker.id, WorkInfo.State.ENQUEUED, request.tags, runAttemptCount = 1)
        assertEquals(PhoneDownloadReason.WAITING_NETWORK, PhoneDownloadWorker.status(context, pending))
        val manager = context.getSystemService(NotificationManager::class.java)
        assertTrue(shadowOf(manager).allNotifications.any {
            it.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ==
                context.getString(R.string.model_transfer_waiting_network)
        })
    }

    @android.annotation.SuppressLint("RestrictedApi") // Simulate WorkManager stopping its worker.
    @Test fun constraintStopLeavesPartialAndLateEntryCannotEraseTheReason() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val request = PhoneDownloadWorker.request(ref, "main")
        val worker = TestWorkerBuilder<PhoneDownloadWorker>(context, Executor { it.run() },
            inputData = request.workSpec.input).build()
        val folder = File(context.filesDir, "orbit_models").apply { mkdirs() }
        val partial = File(folder, "${ref.sha256}.part").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val receipts = PhoneDownloadReceipts(folder)
        assertTrue(receipts.begin(ref.sha256, worker.id, 0))
        worker.stop(WorkInfo.STOP_REASON_CONSTRAINT_CONNECTIVITY)
        assertEquals(PhoneDownloadReason.SYSTEM_NETWORK, receipts.reason(ref.sha256, worker.id))
        assertThrows(CancellationException::class.java) { worker.doWork() }
        assertArrayEquals(byteArrayOf(1, 2, 3), partial.readBytes())
        assertTrue(shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.any {
            it.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ==
                context.getString(R.string.model_transfer_system_network)
        })
    }

    @Test fun largeFileDefaultsToUnmeteredAndRequiresWifiOnTransfer() {
        val work = PhoneDownloadWorker.request(ref, "main").workSpec
        assertEquals(NetworkType.UNMETERED, work.constraints.requiredNetworkType)
        assertTrue(work.input.getBoolean("wifi", false))
        assertEquals(ref.sha256, work.input.getString("sha256"))
        assertEquals(ref.revision, work.input.getString("revision"))
        assertEquals("main", work.input.getString("profile"))
    }
    @Test fun smallFileCanUseAnyNetwork() {
        val work = PhoneDownloadWorker.request(ref.copy(size = 500_000_000), "b".repeat(16)).workSpec
        assertEquals(NetworkType.CONNECTED, work.constraints.requiredNetworkType)
        assertFalse(work.input.getBoolean("wifi", true))
        assertEquals("b".repeat(16), work.input.getString("profile"))
    }
    @Test fun explicitLargeFileChoicePersists() {
        val work = PhoneDownloadWorker.request(ref, "main", wifiOnly = false).workSpec
        assertEquals(NetworkType.CONNECTED, work.constraints.requiredNetworkType)
        assertFalse(work.input.getBoolean("wifi", true))
    }
}
