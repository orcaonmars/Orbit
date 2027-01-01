package com.hydrogen.ai.ui

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.hydrogen.ai.R
import com.hydrogen.ai.data.profile
import com.hydrogen.ai.model.download.PhoneDownloadWorker
import com.hydrogen.ai.model.offline.ModelStore
import com.hydrogen.ai.ondevice.PhoneOffers
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhoneModelOwnerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val offer = PhoneOffers.TWO.copy(bytes = 3)
    private val folder = File(context.filesDir, ModelStore.FOLDER)
    private val scope = CoroutineScope(Dispatchers.Default)
    private val seen = java.util.concurrent.CopyOnWriteArrayList<PhoneModelTransfer>()

    @Before fun start() = WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
    @After fun stop() { scope.cancel(); folder.deleteRecursively() }

    private fun until(wanted: PhoneModelTransfer) {
        val end = System.nanoTime() + 15_000_000_000L
        while (seen.lastOrNull() != wanted) {
            assertTrue("Expected $wanted, saw $seen", System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    @Test fun onlyAWholeFileAtItsDigestNameBecomesAnInstalledModel() {
        assertFalse(installFinishedDownload(context, offer))
        folder.mkdirs()
        File(folder, "${offer.sha256}.part").writeText("abc")
        val file = File(folder, "${offer.sha256}.gguf").apply { writeText("ab") }
        assertFalse(installFinishedDownload(context, offer))
        assertNull(ModelStore(context.filesDir).resolve(offer.sha256))
        file.writeText("abc")
        assertTrue(installFinishedDownload(context, offer))
        assertTrue(installFinishedDownload(context, offer))
        val saved = ModelStore(context.filesDir).available().single()
        assertEquals(listOf(offer.repo, offer.file, offer.quant), listOf(saved.repo, saved.file, saved.quant))
        assertEquals("gguf:${offer.sha256}", readInstalledPhoneSettings(context.filesDir).single().id)
    }

    @Test fun theCardSeesTheQueuedDownloadAndItsCancellation() {
        scope.launch { phoneModelTransfer(context, offer, 20).collect { seen += it } }
        until(PhoneModelTransfer.None)
        PhoneDownloadWorker.enqueue(context, offer.ref(), wifiOnly = true)
        val work = WorkManager.getInstance(context).getWorkInfosForUniqueWork(phoneDownloadName(context.profile, offer)).get()
        assertEquals("The name matches the one the worker uses", 1, work.size)
        until(PhoneModelTransfer.Waiting(R.string.model_transfer_waiting_wifi))
        PhoneDownloadWorker.cancel(context, offer.ref())
        until(PhoneModelTransfer.None)
    }

    @Test fun aFinishedFileIsReadyWithoutAskingAndroid() {
        folder.mkdirs()
        File(folder, "${offer.sha256}.gguf").writeText("abc")
        scope.launch { phoneModelTransfer(context, offer).collect { seen += it } }
        until(PhoneModelTransfer.Ready("gguf:${offer.sha256}"))
    }
}
