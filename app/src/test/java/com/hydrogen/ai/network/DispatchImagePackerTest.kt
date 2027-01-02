package com.hydrogen.ai.network

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Packing paths not covered elsewhere: no grid drawer, numbering offsets, empty limits and cleanup. */
class DispatchImagePackerTest {

    private fun image(i: Int) = AttachmentManifestItem("p$i", "p$i.jpg", "image/jpeg", 100L, "file:/tmp/p$i.jpg")

    private fun message(id: String, role: MessageRole, text: String, photos: List<AttachmentManifestItem>) =
        ChatMessage(id = id, correlationId = "c", role = role, content = text, createdAtEpochMs = 1L,
            attachments = photos)

    private fun user(id: String, text: String, photos: List<AttachmentManifestItem>) =
        message(id, MessageRole.USER, text, photos)

    private fun request(messages: List<ChatMessage>, omitted: Set<String> = emptySet()) = ChatDispatchRequest(
        correlationId = "c", messages = messages, attachments = messages.flatMap { it.attachments }
            .filter { it.id !in omitted }, omittedAttachmentIds = omitted
    )

    private class RecordingComposer(private val failDiscard: Boolean = false) : ImageSheetComposer {
        val made = mutableListOf<Pair<List<String>, Int>>()
        val discardCalls = mutableListOf<String>()
        override suspend fun compose(
            items: List<AttachmentManifestItem>, firstNumber: Int, onUnreadable: (String) -> Unit
        ): AttachmentManifestItem {
            made += items.map { it.id } to firstNumber
            return AttachmentManifestItem("sheet${made.size}", "grid", "image/jpeg", 1L, "file:/cache/sheet${made.size}.jpg")
        }
        override fun discard(item: AttachmentManifestItem) {
            discardCalls += item.id
            if (failDiscard) throw IllegalStateException("cache already gone")
        }
    }

    @Test
    fun canCombineFollowsWhetherAGridDrawerExists() {
        assertTrue(DispatchImagePacker(RecordingComposer()).canCombine)
        assertFalse(DispatchImagePacker(null).canCombine)
    }

    @Test
    fun aRequestWithNoUserMessageIsReturnedAsIs() = runTest {
        val original = request(listOf(message("a", MessageRole.ASSISTANT, "Hello", (1..12).map(::image))))
        val packed = DispatchImagePacker(RecordingComposer()).pack(original, 2)
        assertSame(original, packed.request)
        assertTrue(packed.temporary.isEmpty())
    }

    @Test
    fun alreadyOmittedPhotosDoNotCountTowardTheLimit() = runTest {
        val composer = RecordingComposer()
        val original = request(listOf(user("u", "Hi", (1..10).map(::image))), omitted = setOf("p1", "p2"))
        val packed = DispatchImagePacker(composer).pack(original, 8)
        assertSame(original, packed.request)
        assertTrue(composer.made.isEmpty())
    }

    @Test
    fun withoutAGridDrawerOnlyTheFirstPhotosThatFitAreSent() = runTest {
        val packed = DispatchImagePacker(null).pack(request(listOf(user("u", "Look", (1..10).map(::image)))), 8)
        val sent = packed.request.messages.single()
        assertEquals((1..8).map { "p$it" }, sent.attachments.map { it.id })
        assertEquals("Look\n\n[Pagoda note: 2 more of the 10 photos could not be included.]", sent.content)
        assertEquals(setOf("p9", "p10"), packed.request.omittedAttachmentIds)
        assertEquals((1..8).map { "p$it" }, packed.request.attachments.map { it.id })
        assertTrue(packed.temporary.isEmpty())
    }

    @Test
    fun aZeroLimitSendsNoPhotosAndSaysSo() = runTest {
        val composer = RecordingComposer()
        val packed = DispatchImagePacker(composer).pack(request(listOf(user("u", "", (1..3).map(::image)))), 0)
        val sent = packed.request.messages.single()
        assertTrue(sent.attachments.isEmpty())
        assertEquals("[Pagoda note: 3 more of the 3 photos could not be included.]", sent.content)
        assertEquals(setOf("p1", "p2", "p3"), packed.request.omittedAttachmentIds)
        assertTrue(packed.request.attachments.isEmpty())
        assertTrue(composer.made.isEmpty())
    }

    @Test
    fun photosAreNumberedFromWhereThisPartStarts() = runTest {
        val composer = RecordingComposer()
        val packed = DispatchImagePacker(composer)
            .pack(request(listOf(user("u", "Part two", (1..10).map(::image)))), 8, firstPhotoNumber = 21)
        assertEquals(listOf(listOf("p8", "p9", "p10") to 28), composer.made)
        val sent = packed.request.messages.single()
        assertTrue(sent.content.startsWith("Part two\n\n[Pagoda note: Photos 21 to 27 are attached as they are."))
        assertTrue(sent.content.contains("photos 28 to 30."))
    }

    @Test
    fun leftOverPhotosAreDescribedAsCoveredWhenNotesCameFirst() = runTest {
        val composer = RecordingComposer()
        val packed = DispatchImagePacker(composer)
            .pack(request(listOf(user("u", "", (1..50).map(::image)))), 5, notesCoverAll = true)
        assertEquals(listOf(1, 10, 19, 28, 37), composer.made.map { it.second })
        assertTrue(composer.made.all { it.first.size == 9 })
        val sent = packed.request.messages.single()
        assertEquals((1..5).map { "sheet$it" }, sent.attachments.map { it.id })
        assertTrue(sent.content.startsWith("[Pagoda note: The other photos are combined"))
        assertTrue(sent.content.contains("The last 5 of the 50 photos aren't attached again; the notes above cover them."))
        assertEquals((46..50).map { "p$it" }.toSet(), packed.request.omittedAttachmentIds)
        assertEquals(5, packed.temporary.size)
    }

    @Test
    fun earlierPhotosAreAllDroppedBeforeTheNewMessageIsCombinedAndNumberingStartsAtOne() = runTest {
        val composer = RecordingComposer()
        val history = listOf(
            user("old", "Before", (1..3).map(::image)),
            message("a", MessageRole.ASSISTANT, "Seen them", emptyList()),
            user("u", "Now", (4..13).map(::image))
        )
        val packed = DispatchImagePacker(composer).pack(request(history), 8)
        assertEquals(setOf("p1", "p2", "p3"), packed.request.omittedAttachmentIds)
        assertEquals(listOf(listOf("p11", "p12", "p13") to 8), composer.made)
        val sent = packed.request.messages[2]
        assertEquals((4..10).map { "p$it" } + "sheet1", sent.attachments.map { it.id })
        assertTrue(sent.content.contains("Photos 1 to 7 are attached as they are."))
        assertTrue(sent.content.contains("photos 8 to 10."))
        // The earlier messages themselves are left as they were.
        assertEquals("Before", packed.request.messages[0].content)
        assertEquals((1..3).map { "p$it" }, packed.request.messages[0].attachments.map { it.id })
        assertSame(history[1], packed.request.messages[1])
        assertEquals((4..10).map { "p$it" } + "sheet1", packed.request.attachments.map { it.id })
    }

    @Test
    fun theNewestUserMessageIsPackedEvenWhenAReplyFollowsIt() = runTest {
        val composer = RecordingComposer()
        val history = listOf(
            user("u", "Compare", (1..9).map(::image)),
            message("a", MessageRole.ASSISTANT, "Working on it", emptyList())
        )
        val packed = DispatchImagePacker(composer).pack(request(history), 8)
        assertEquals((1..7).map { "p$it" } + "sheet1", packed.request.messages[0].attachments.map { it.id })
        assertEquals("Working on it", packed.request.messages[1].content)
    }

    @Test
    fun discardTriesEveryGridEvenWhenOneFails() = runTest {
        val composer = RecordingComposer(failDiscard = true)
        val packer = DispatchImagePacker(composer)
        val packed = packer.pack(request(listOf(user("u", "", (1..12).map(::image)))), 8)
        assertEquals(2, packed.temporary.size)
        packer.discard(packed)
        assertEquals(listOf("sheet1", "sheet2"), composer.discardCalls)
    }

    @Test
    fun discardWithoutAGridDrawerDoesNothing() = runTest {
        val packer = DispatchImagePacker(null)
        val packed = packer.pack(request(listOf(user("u", "", (1..10).map(::image)))), 8)
        packer.discard(packed)
        assertTrue(packed.temporary.isEmpty())
    }
}
