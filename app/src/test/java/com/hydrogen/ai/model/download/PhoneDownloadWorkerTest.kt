package com.hydrogen.ai.model.download

import androidx.work.NetworkType
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@org.robolectric.annotation.Config(sdk = [35], application = android.app.Application::class)
@RunWith(RobolectricTestRunner::class)
class PhoneDownloadWorkerTest {
    private val ref = ModelFileRef("test/model", "3".repeat(40), "a.gguf", 500_000_001, "a".repeat(64))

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
