package com.hydrogen.ai.model.download

import androidx.work.Data
import androidx.work.WorkInfo
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PhoneDownloadStatusTest {
    @get:Rule val folder = TemporaryFolder()
    private val id = UUID.randomUUID()
    private val digest = "7".repeat(64)

    private fun reason(state: WorkInfo.State, code: String? = null, remembered: PhoneDownloadReason? = null,
                       stop: Int = WorkInfo.STOP_REASON_UNKNOWN, attempts: Int = 0, wifi: Boolean = false): PhoneDownloadReason {
        val info = WorkInfo(id, state, if (wifi) setOf(PhoneDownloadWorker.WIFI_TAG) else emptySet(),
            outputData = Data.Builder().apply { if (code != null) putString("reason", code) }.build(),
            runAttemptCount = attempts)
        return PhoneDownloadStatus.reason(info, remembered, stop)
    }

    @Test fun terminalFailuresAlwaysHaveAnHonestLocalizableReason() {
        val cases = mapOf(
            "profile_changed" to PhoneDownloadReason.PROFILE_CHANGED,
            "metadata" to PhoneDownloadReason.METADATA,
            "storage" to PhoneDownloadReason.STORAGE,
            "verification" to PhoneDownloadReason.VERIFICATION,
            "network" to PhoneDownloadReason.CONNECTION,
            "foreground" to PhoneDownloadReason.FOREGROUND,
            "access" to PhoneDownloadReason.ACCESS
        )
        for ((code, expected) in cases) {
            assertEquals(expected, reason(WorkInfo.State.FAILED, code))
            assertNotEquals(0, expected.message)
        }
        assertEquals(PhoneDownloadReason.UNKNOWN, reason(WorkInfo.State.FAILED))
        assertEquals(PhoneDownloadReason.UNKNOWN, reason(WorkInfo.State.FAILED, "Exception: raw secret"))
        assertEquals(PhoneDownloadReason.UNKNOWN, reason(WorkInfo.State.FAILED, "running"))
    }

    @Test fun pendingWorkIsNotPresentedAsFailureOrSpecificUnknownCause() {
        assertEquals(PhoneDownloadReason.QUEUED, reason(WorkInfo.State.ENQUEUED))
        assertEquals(PhoneDownloadReason.WAITING_WIFI, reason(WorkInfo.State.ENQUEUED, wifi = true))
        assertEquals(PhoneDownloadReason.WAITING_NETWORK, reason(WorkInfo.State.ENQUEUED,
            remembered = PhoneDownloadReason.WAITING_NETWORK, attempts = 1))
        assertEquals(PhoneDownloadReason.RETRY_CONNECTION, reason(WorkInfo.State.ENQUEUED,
            remembered = PhoneDownloadReason.RETRY_CONNECTION, attempts = 2))
        assertEquals(PhoneDownloadReason.RETRY_FOREGROUND, reason(WorkInfo.State.ENQUEUED,
            remembered = PhoneDownloadReason.RETRY_FOREGROUND, attempts = 1))
        assertEquals(PhoneDownloadReason.RETRY_FOREGROUND,
            PhoneDownloadStatus.interruption(WorkInfo.STOP_REASON_UNKNOWN, PhoneDownloadReason.RETRY_FOREGROUND))
        assertEquals(PhoneDownloadReason.RETRY_UNKNOWN, reason(WorkInfo.State.ENQUEUED, attempts = 2))
        assertEquals(PhoneDownloadReason.SYSTEM_NETWORK, reason(WorkInfo.State.ENQUEUED,
            remembered = PhoneDownloadReason.RETRY_CONNECTION, stop = WorkInfo.STOP_REASON_CONSTRAINT_CONNECTIVITY))
        assertEquals(PhoneDownloadReason.SYSTEM_LIMIT, reason(WorkInfo.State.ENQUEUED,
            stop = WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT))
        assertEquals(PhoneDownloadReason.RETRY_CONNECTION,
            PhoneDownloadStatus.interruption(WorkInfo.STOP_REASON_UNKNOWN, PhoneDownloadReason.RETRY_CONNECTION))
        assertEquals(PhoneDownloadReason.SYSTEM_NETWORK,
            PhoneDownloadStatus.interruption(WorkInfo.STOP_REASON_CONSTRAINT_CONNECTIVITY, PhoneDownloadReason.RETRY_CONNECTION))
        assertEquals(PhoneDownloadReason.RUNNING, reason(WorkInfo.State.RUNNING, remembered = PhoneDownloadReason.RETRY_CONNECTION))
        assertEquals(PhoneDownloadReason.VERIFIED, reason(WorkInfo.State.SUCCEEDED, remembered = PhoneDownloadReason.USER_CANCELLED))
    }

    @Test fun cancelledWithoutOutputDoesNotInventUserAction() {
        val cancelled = WorkInfo.State.CANCELLED
        assertEquals(PhoneDownloadReason.UNKNOWN, reason(cancelled))
        assertEquals(PhoneDownloadReason.APP_CANCELLED, reason(cancelled, stop = WorkInfo.STOP_REASON_CANCELLED_BY_APP))
        assertEquals(PhoneDownloadReason.USER_CANCELLED, reason(cancelled, remembered = PhoneDownloadReason.USER_CANCELLED,
            stop = WorkInfo.STOP_REASON_CANCELLED_BY_APP))
        assertEquals(PhoneDownloadReason.SYSTEM_STORAGE, reason(cancelled, stop = WorkInfo.STOP_REASON_CONSTRAINT_STORAGE_NOT_LOW))
        assertEquals(PhoneDownloadReason.SYSTEM_STOP, reason(cancelled, stop = WorkInfo.STOP_REASON_CONSTRAINT_CHARGING))
    }

    @Test fun reasonsSurviveReopenAndOldCallbacksCannotOverwriteNewAttemptOrAnotherWork() {
        val store = PhoneDownloadReceipts(folder.root)
        assertTrue(store.begin(digest, id, 0))
        assertTrue(store.record(digest, id, 0, PhoneDownloadReason.RETRY_CONNECTION))
        assertEquals(PhoneDownloadReason.RETRY_CONNECTION, PhoneDownloadReceipts(folder.root).reason(digest, id))
        val other = UUID.randomUUID()
        assertNull(store.reason(digest, other))
        assertNull(store.reason("8".repeat(64), id))
        assertTrue(store.begin(digest, id, 1))
        assertFalse(store.record(digest, id, 0, PhoneDownloadReason.UNKNOWN))
        assertEquals(PhoneDownloadReason.RUNNING, store.reason(digest, id))
        assertTrue(store.cancelled(digest, other, 0)) // queued work can be cancelled before it starts
        assertFalse(store.record(digest, other, 0, PhoneDownloadReason.APP_CANCELLED))
        assertEquals(PhoneDownloadReason.USER_CANCELLED, PhoneDownloadReceipts(folder.root).reason(digest, other))
        assertEquals(PhoneDownloadReason.RUNNING, store.reason(digest, id))
    }
}
