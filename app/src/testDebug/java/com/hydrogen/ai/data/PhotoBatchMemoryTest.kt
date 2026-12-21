package com.hydrogen.ai.data

import android.graphics.Bitmap
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.ImageLimits
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.DispatchImagePacker
import com.hydrogen.ai.network.PhotoBatchReader
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
}
