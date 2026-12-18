package com.hydrogen.ai.data

import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Attachment imports across two storage instances and a cancelled caller. No production hooks, sleeps or network calls. */
class AttachmentCancellationTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun twoInstancesKeepAnOverlappingImportAndItsExactBytes() = runBlocking {
        val dir = folder.newFolder("attachments")
        val firstStore = LocalAttachmentStorage(dir)
        val secondStore = LocalAttachmentStorage(dir)
        val paused = CountDownLatch(1)
        val release = CountDownLatch(1)
        val firstBytes = ByteArray(31) { (it + 1).toByte() }
        val secondBytes = ByteArray(19) { (it + 100).toByte() }
        val first = async(Dispatchers.IO) {
            firstStore.importFromStream("same.png", "image/png") {
                object : ByteArrayInputStream(firstBytes) {
                    var reads = 0
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (++reads == 2) {
                            paused.countDown()
                            check(release.await(10, TimeUnit.SECONDS))
                        }
                        return super.read(b, off, minOf(len, 4))
                    }
                }
            }
        }
        try {
            assertTrue(paused.await(10, TimeUnit.SECONDS))
            val liveTemp = dir.listFiles()!!.single()
            assertArrayEquals(firstBytes.copyOf(4), liveTemp.readBytes())
            val second = secondStore.importFromStream("same.png", "image/png") {
                ByteArrayInputStream(secondBytes)
            } as AttachmentImportResult.Success
            assertTrue(liveTemp.isFile)
            assertArrayEquals(secondBytes, File(java.net.URI(second.item.localUri)).readBytes())
            release.countDown()
            val firstItem = (first.await() as AttachmentImportResult.Success).item
            assertNotEquals(firstItem.id, second.item.id)
            assertArrayEquals(firstBytes, File(java.net.URI(firstItem.localUri)).readBytes())
            assertEquals(2, dir.listFiles()!!.size)
            assertTrue(dir.listFiles()!!.none { it.name.startsWith(".orbit_import_") })
            assertTrue(secondStore.deleteIfOwned(firstItem.localUri))
            assertArrayEquals(secondBytes, File(java.net.URI(second.item.localUri)).readBytes())
        } finally {
            release.countDown()
            first.cancel()
            first.join()
        }
    }

    /** #166: cancel while the provider's next read is still blocked. The read must be ended, not waited out. */
    @Test fun cancellingDuringABlockedReadClosesTheSourceAndKeepsOtherAttachments() = runBlocking {
        val dir = folder.newFolder("attachments")
        val store = LocalAttachmentStorage(dir)
        val kept = (store.importFromStream("kept.png", "image/png") { ByteArrayInputStream(byteArrayOf(5, 6, 7)) }
            as AttachmentImportResult.Success).item
        val waiting = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val stalled = object : java.io.InputStream() {
            var reads = 0
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (++reads == 1) { b[off] = 1; return 1 }
                waiting.countDown()
                // A stalled provider: this read only ends when the stream is closed (bounded for the test).
                closed.await(10, TimeUnit.SECONDS)
                throw java.io.IOException("Stream closed")
            }
            override fun close() { closed.countDown() }
        }
        val work = async(Dispatchers.IO) { store.importFromStream("stalled.png", "image/png") { stalled } }
        try {
            assertTrue(waiting.await(10, TimeUnit.SECONDS))
            val started = System.nanoTime()
            work.cancel()
            work.join()
            val waitedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
            assertTrue(work.isCancelled)
            assertEquals("Cancelling closed the stalled source", 0L, closed.count)
            assertTrue("Cancel waited ${waitedMs} ms for a stalled read", waitedMs < 5_000)
            assertEquals(listOf(File(java.net.URI(kept.localUri)).name), dir.listFiles()!!.map { it.name })
            assertArrayEquals(byteArrayOf(5, 6, 7), File(java.net.URI(kept.localUri)).readBytes())
        } finally {
            closed.countDown()
            work.cancel()
            work.join()
        }
    }

    private class QueuedUiDispatcher : CoroutineDispatcher() {
        val queue = LinkedBlockingQueue<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { queue.add(block) }
        fun next(): Runnable = checkNotNull(queue.poll(10, TimeUnit.SECONDS)) {
            "Expected a coroutine dispatch within the bounded wait"
        }
    }

    @Test fun cancellationBeforeUiDeliveryDoesNotLeaveAnUnclaimedCommittedFile() = runBlocking {
        val dir = folder.newFolder("attachments")
        val ui = QueuedUiDispatcher()
        val owner = CoroutineScope(SupervisorJob() + ui)
        val ioStarted = CountDownLatch(1)
        val allowIoFinish = CountDownLatch(1)
        var delivered = false
        val work = owner.async {
            LocalAttachmentStorage(dir).importFromStream("private.png", "image/png") {
                ioStarted.countDown()
                check(allowIoFinish.await(10, TimeUnit.SECONDS))
                ByteArrayInputStream(byteArrayOf(11, 22, 33))
            }.also { delivered = true }
        }
        try {
            ui.next().run() // UI starts import and suspends on the real IO dispatcher.
            assertTrue(ioStarted.await(10, TimeUnit.SECONDS))
            allowIoFinish.countDown()
            val returnToUi = ui.next() // IO has finished; the UI has not received its result.
            assertEquals(1, dir.listFiles()!!.size)
            assertArrayEquals(byteArrayOf(11, 22, 33), dir.listFiles()!!.single().readBytes())
            work.cancel() // Activity/composition owner disappears before UI can attach it.
            returnToUi.run()
            while (!work.isCompleted) ui.next().run()
            work.join()
            assertTrue(work.isCancelled)
            assertFalse(delivered)
            assertTrue("Cancelled import left private bytes with no attachment owner", dir.listFiles()!!.isEmpty())
        } finally {
            allowIoFinish.countDown()
            owner.cancel()
            while (!work.isCompleted) ui.next().run()
            while (ui.queue.isNotEmpty()) ui.queue.poll().run()
        }
    }
}
