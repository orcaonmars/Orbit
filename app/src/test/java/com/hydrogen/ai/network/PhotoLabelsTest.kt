package com.hydrogen.ai.network

import com.hydrogen.ai.data.EncodedImagePayload
import com.hydrogen.ai.data.ImageLoadResult
import com.hydrogen.ai.data.ImagePayloadLoader
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.ImageSheetPlanner
import com.hydrogen.ai.model.MessageRole
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every image goes out with the number the person sees on it, whatever was combined, split or left out. */
class PhotoLabelsTest {
    private val loader = object : ImagePayloadLoader {
        override suspend fun loadImage(localUri: String, expectedMimeType: String): ImageLoadResult =
            ImageLoadResult.Success(EncodedImagePayload("image/jpeg", "IMG(${localUri.substringAfterLast('/')})", 3L))
    }

    private class Grids(private val unreadable: Set<String> = emptySet(), private val failFrom: Int? = null) : ImageSheetComposer {
        override suspend fun compose(
            items: List<AttachmentManifestItem>, firstNumber: Int, onUnreadable: (String) -> Unit
        ): AttachmentManifestItem? {
            if (firstNumber == failFrom) return null
            items.forEach { if (it.id in unreadable) onUnreadable(it.id) }
            return AttachmentManifestItem("grid$firstNumber", "g", "image/jpeg", 1L, "file:///grid$firstNumber")
        }
        override fun discard(item: AttachmentManifestItem) = Unit
    }

    private fun photos(count: Int) = (1..count).map { AttachmentManifestItem("p$it", "same.png", "image/jpeg", 1L, "file:///p$it") }
    private fun user(id: String, photos: List<AttachmentManifestItem>) =
        ChatMessage(id, id, MessageRole.USER, "Which?", 1L, attachments = photos)
    private fun request(vararg messages: ChatMessage, omitted: Set<String> = emptySet()) =
        ChatDispatchRequest("c", "m", messages.toList(), emptyList(), omittedAttachmentIds = omitted)

    /** The label right before each image, or "" when there is none, in the order each service gets them. */
    private suspend fun labels(request: ChatDispatchRequest): List<Pair<String, String>> {
        val bodies = listOf(
            HttpGeminiHydrogenRelayBackend(loader).buildPayload("m", false, request).body.toString(),
            HttpAnthropicMessagesBackend(loader).buildPayload(request, "m", safe = false).body.toString(),
            HttpGoogleAiStudioBackend(loader).buildPayload(request).body.toString()
        )
        val token = Regex(""""text":"(Photos? [0-9 to]+:)"|IMG\(([^)]*)\)""")
        val each = bodies.map { body ->
            var label = ""
            token.findAll(body).mapNotNull { match ->
                if (match.groupValues[1].isNotEmpty()) null.also { label = match.groupValues[1] }
                else (label to match.groupValues[2]).also { label = "" }
            }.toList()
        }
        assertEquals(each[0], each[1])
        assertEquals(each[0], each[2])
        return each[0]
    }

    @Test fun severalPhotosAreNumberedInOrderAndOneAloneIsNot() = runTest {
        assertEquals(listOf("Photo 1:" to "p1", "Photo 2:" to "p2", "Photo 3:" to "p3"), labels(request(user("u", photos(3)))))
        assertEquals(listOf("" to "p1"), labels(request(user("u", photos(1)))))
    }

    @Test fun aPhotoLeftOutOfAnEarlierMessageKeepsItsNumber() = runTest {
        val sent = labels(request(user("u", photos(4)), user("later", emptyList()), omitted = setOf("p1", "p3")))
        assertEquals(listOf("Photo 2:" to "p2", "Photo 4:" to "p4"), sent)
    }

    @Test fun gridsAndSinglesNameTheOriginalNumbersInEveryPart() = runTest {
        val packer = DispatchImagePacker(Grids())
        assertEquals(listOf("Photo 21:" to "p1", "Photo 22:" to "p2", "Photos 23 to 26:" to "grid23"),
            labels(packer.pack(request(user("u", photos(6))), 3, firstPhotoNumber = 21).request))
        assertEquals(listOf("Photo 21:" to "p1", "Photo 22:" to "p2"),
            labels(packer.pack(request(user("u", photos(2))), 3, firstPhotoNumber = 21).request))
    }

    @Test fun gapsAreNamedInsteadOfOnlyCounted() = runTest {
        val tile = DispatchImagePacker(Grids(unreadable = setOf("p3"))).pack(request(user("u", photos(8))), 2)
        assertTrue(tile.request.messages.single().content.endsWith(
            "[Pagoda note: photo 3 could not be attached. Do not guess at missing photos.]"))
        val grid = DispatchImagePacker(Grids(unreadable = setOf("p1"), failFrom = 5))
            .pack(request(user("u", photos(8))), 2, notesCoverAll = true)
        assertTrue(grid.request.messages.single().content.endsWith(
            "[Pagoda note: photos 1 and 5 to 8 could not be attached; see the notes above.]"))
        assertEquals(listOf("Photos 1 to 4:" to "grid1"), labels(grid.request))
    }

    @Test fun numberListsStayShort() {
        assertEquals("", ImageSheetPlanner.numberList(emptyList()))
        assertEquals("7", ImageSheetPlanner.numberList(listOf(7)))
        assertEquals("3, 5 to 8 and 12", ImageSheetPlanner.numberList(listOf(3, 5, 6, 7, 8, 12)))
    }
}
