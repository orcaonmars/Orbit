package com.hydrogen.ai.data

import android.graphics.Bitmap
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.ImageLimits
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.PhotoCoverage
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.DispatchImagePacker
import com.hydrogen.ai.network.PhotoBatchReader
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class PhotoBatchMemoryTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun anUnreadableTileIsExcludedEvenWhenItsGridWasSent() = runBlocking {
        val packer = DispatchImagePacker(AndroidImageSheetComposer(RuntimeEnvironment.getApplication(), folder.newFolder()))
        val file = folder.newFile("photo.jpg")
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        try {
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it)) }
        } finally {
            bitmap.recycle()
        }
        val good = AttachmentManifestItem("a", file.name, "image/jpeg", file.length(), file.toURI().toString())
        val bad = good.copy(id = "b", localUri = folder.newFile("empty.jpg").toURI().toString())
        val photos = listOf(good, bad)
        val message = ChatMessage("q", "turn", MessageRole.USER, "Read", 1L, attachments = photos)
        val packed = packer.pack(ChatDispatchRequest("turn", messages = listOf(message), attachments = photos), 1)
        try {
            assertEquals(1, packed.temporary.size)
            val reply = ChatDispatchResult.Success("Answer", "test", usedVision = true)
            assertEquals(setOf("a"), packed.confirmedPhotoIds(reply))
        } finally {
            packer.discard(packed)
        }
    }

    @Test fun fiveHundredFilesUseOnlyOneRoundOfTemporaryImages() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val originals = folder.newFolder()
        val grids = folder.newFolder()
        val packer = DispatchImagePacker(AndroidImageSheetComposer(context, grids))
        val reader = PhotoBatchReader(packer)
        val loader = AndroidContentImagePayloadLoader(context)
        val cap = ImageLimits.batchCap(RelayConfig(maxImagesPerRequest = 100), 192L * 1_024 * 1_024)
        assertEquals(8, cap)

        val source = Bitmap.createBitmap(96, 64, Bitmap.Config.ARGB_8888)
        val images = try {
            List(500) { i ->
                source.eraseColor(0xff000000.toInt() or (i * 7919))
                val photo = File(originals, "$i.jpg")
                photo.outputStream().use { assertTrue(source.compress(Bitmap.CompressFormat.JPEG, 80, it)) }
                AttachmentManifestItem("$i", photo.name, "image/jpeg", photo.length(), photo.toURI().toString())
            }
        } finally {
            source.recycle()
        }
        val question = ChatMessage("q", "turn", MessageRole.USER, "Sort these", 1L, attachments = images)
        val request = ChatDispatchRequest("turn", messages = listOf(question), attachments = images)
        var sent = 0
        val outcome = reader.prepare(request, cap, "test", { part ->
            assertEquals(cap, part.attachments.size)
            assertEquals(cap, grids.listFiles().orEmpty().size)
            part.attachments.forEach { item ->
                val result = loader.loadImage(item.localUri, item.mimeType)
                assertTrue(result is ImageLoadResult.Success)
                assertTrue((result as ImageLoadResult.Success).payload.sizeBytes <= ImageSendSizing.PASSTHROUGH_MAX_BYTES)
            }
            sent++
            ChatDispatchResult.Success("Notes $sent", "test", usedVision = true)
        }) as PhotoBatchReader.Outcome.Ready

        assertEquals(16, sent)
        assertEquals(0, outcome.roundsMissed)
        assertTrue(grids.listFiles().orEmpty().isEmpty())
        val answer = packer.pack(outcome.request, cap, notesCoverAll = true)
        try {
            assertEquals(cap, answer.request.attachments.size)
            assertTrue(answer.request.messages.single().content.contains("Notes 16"))
        } finally {
            packer.discard(answer)
        }
        assertTrue(grids.listFiles().orEmpty().isEmpty())
        assertEquals(500, originals.listFiles().orEmpty().size)
    }

    /** One damaged file must not cost its whole part, or fail the answer after every part was paid for. */
    @Test fun oneDamagedPhotoAnywhereInABatchLeavesTheOthersReadable() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val file = folder.newFile("ok.jpg")
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        try {
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it)) }
        } finally {
            bitmap.recycle()
        }
        val good = AttachmentManifestItem("", file.name, "image/jpeg", file.length(), file.toURI().toString())
        val damaged = folder.newFile("damaged.jpg").apply { writeText("not an image") }
        val loader = AndroidContentImagePayloadLoader(context)
        // As the real backends do: any current photo that can't be encoded fails the whole request.
        suspend fun send(part: ChatDispatchRequest): ChatDispatchResult =
            if (part.attachments.all { loader.loadImage(it.localUri, it.mimeType) is ImageLoadResult.Success })
                ChatDispatchResult.Success("Notes", "test", usedVision = true)
            else ChatDispatchResult.Failure(ProviderError(ProviderErrorCategory.BAD_REQUEST_400, userMessage = "Nothing was sent."))

        // 40 photos at 8 per request: photo 1 is sent as it is, photo 12 inside a grid, 21 leads the second part.
        for (bad in listOf(1, 12, 21, 40)) {
            val packer = DispatchImagePacker(AndroidImageSheetComposer(context, folder.newFolder()))
            val photos = (1..40).map {
                good.copy(id = "$it", localUri = if (it == bad) damaged.toURI().toString() else good.localUri)
            }
            val question = ChatMessage("q", "turn", MessageRole.USER, "Sort", 1L, attachments = photos)
            val outcome = PhotoBatchReader(packer).prepare(ChatDispatchRequest("turn", messages = listOf(question),
                attachments = photos), 8, "test", ::send) as PhotoBatchReader.Outcome.Ready
            assertEquals("photo $bad", listOf(bad), outcome.notes.flatMap { it.missing })
            val answer = packer.pack(outcome.request, 8, skipUnreadable = true)
            try {
                val result = send(answer.request)
                assertTrue("photo $bad", result is ChatDispatchResult.Success)
                assertEquals(PhotoCoverage(listOf(bad), emptyList()),
                    answer.coverage(result as ChatDispatchResult.Success, outcome.notes))
            } finally {
                packer.discard(answer)
            }
        }
    }

    private fun encoded(format: Bitmap.CompressFormat, size: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        try {
            for (x in 0 until size step 3) bitmap.setPixel(x, (x * 31) % size, 0xff3366cc.toInt())
            return java.io.ByteArrayOutputStream().also { check(bitmap.compress(format, 90, it)) }.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    private fun attachment(id: Int, name: String, mime: String, bytes: ByteArray): AttachmentManifestItem {
        val file = File(folder.root, name).apply { writeBytes(bytes) }
        return AttachmentManifestItem("$id", name, mime, file.length(), file.toURI().toString())
    }

    /** Android decodes a cut-off file with the rest blank, so it must be named as missing, not counted as read. */
    @Test fun cutOffFilesAreNamedAsMissingAndNeverFailTheirPart() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val loader = AndroidContentImagePayloadLoader(context)
        val whole = mapOf(
            "image/png" to encoded(Bitmap.CompressFormat.PNG, 1_800), "image/jpeg" to encoded(Bitmap.CompressFormat.JPEG, 1_800),
            "image/webp" to encoded(Bitmap.CompressFormat.WEBP_LOSSY, 1_800)
        )
        val good = encoded(Bitmap.CompressFormat.JPEG, 64)
        for ((mime, bytes) in whole) {
            assertFalse(mime, AndroidImageCodec.isCutOff(bytes))
            assertFalse("$mime with extra data at the end", AndroidImageCodec.isCutOff(bytes + ByteArray(50)))
            for (size in listOf(20, 700, bytes.size / 2, bytes.size - 2)) {
                val cut = bytes.copyOf(size)
                assertTrue("$mime cut to $size", AndroidImageCodec.isCutOff(cut))
                // Photo 1 goes as it is; photo 12 goes in a grid.
                for (at in listOf(1, 12)) {
                    val photos = (1..40).map {
                        if (it == at) attachment(it, "cut", mime, cut) else attachment(it, "ok.jpg", "image/jpeg", good)
                    }
                    val packer = DispatchImagePacker(AndroidImageSheetComposer(context, folder.newFolder()))
                    val question = ChatMessage("q", "turn", MessageRole.USER, "Sort", 1L, attachments = photos)
                    val outcome = PhotoBatchReader(packer).prepare(
                        ChatDispatchRequest("turn", messages = listOf(question), attachments = photos), 8, "test",
                        { part ->
                            part.attachments.forEach {
                                assertTrue(loader.loadImage(it.localUri, it.mimeType) is ImageLoadResult.Success)
                            }
                            ChatDispatchResult.Success("Notes", "test", usedVision = true)
                        }
                    ) as PhotoBatchReader.Outcome.Ready
                    assertEquals("$mime cut to $size, photo $at", listOf(at), outcome.notes.flatMap { it.missing })
                }
            }
        }
    }

    /** A request with no photo left in it would only cost money. */
    @Test fun aPartWithNoReadablePhotoIsReportedWithoutBeingSent() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val good = encoded(Bitmap.CompressFormat.JPEG, 64)
        suspend fun read(bad: IntRange, reply: ChatDispatchResult): Pair<PhotoBatchReader.Outcome, Int> {
            var sent = 0
            val packer = DispatchImagePacker(AndroidImageSheetComposer(context, folder.newFolder()))
            val photos = (1..40).map {
                if (it in bad) attachment(it, "bad.jpg", "image/jpeg", "not an image".toByteArray())
                else attachment(it, "ok.jpg", "image/jpeg", good)
            }
            val question = ChatMessage("q", "turn", MessageRole.USER, "Sort", 1L, attachments = photos)
            val reader = PhotoBatchReader(packer)
            val request = ChatDispatchRequest("turn", messages = listOf(question), attachments = photos)
            val outcome = reader.prepare(request, 8, "test", { sent++; reply })
            if (outcome is PhotoBatchReader.Outcome.Ready) {
                val answer = packer.pack(outcome.request, 8, skipUnreadable = true)
                assertEquals(null, reader.nothingToAnswerFrom(outcome, answer))
                packer.discard(answer)
                val gone = question.copy(attachments = photos.map { it.copy(localUri = "file:///gone") })
                val empty = packer.pack(request.copy(messages = listOf(gone)), 8, skipUnreadable = true)
                assertFalse(empty.carriesPhotos)
                // Notes alone can still answer; without them there is nothing to send.
                assertEquals(outcome.notes.all { it.notes == null }, reader.nothingToAnswerFrom(outcome, empty) != null)
            }
            return outcome to sent
        }
        val notes = ChatDispatchResult.Success("Notes", "test", usedVision = true)
        val (partly, one) = read(1..20, notes)
        assertEquals(1, one)
        assertEquals((1..20).toList(), (partly as PhotoBatchReader.Outcome.Ready).notes.flatMap { it.missing })
        val (none, zero) = read(1..40, notes)
        assertEquals(0, zero)
        val failure = (none as PhotoBatchReader.Outcome.Failed).failure
        assertTrue(failure.error.userMessage, failure.error.userMessage.contains("weren't sent"))
        // A model that never looked at the photos gives no notes, but the photos themselves can still be sent.
        val (unseen, _) = read(IntRange.EMPTY, ChatDispatchResult.Success("Text only", "test", usedVision = false))
        assertEquals(40, (unseen as PhotoBatchReader.Outcome.Ready).notes.flatMap { it.missing }.size)
    }
}
