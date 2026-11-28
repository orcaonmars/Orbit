package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareIntentParserTest {

    private val send = ShareIntentParser.ACTION_SEND
    private val sendMultiple = ShareIntentParser.ACTION_SEND_MULTIPLE

    @Test
    fun sharedTextAndSubjectBecomeDraftText() {
        val shared = ShareIntentParser.parse(send, "text/plain", "https://example.com/a", "Great article", emptyList())!!
        assertEquals("Great article\n\nhttps://example.com/a", shared.text)
        assertTrue(shared.imageUris.isEmpty())
        val noDup = ShareIntentParser.parse(send, "text/plain", "Great article https://x.y", "Great article", emptyList())!!
        assertEquals("Great article https://x.y", noDup.text)
    }

    @Test
    fun nonShareActionsAndEmptySharesAreIgnored() {
        assertNull(ShareIntentParser.parse("android.intent.action.MAIN", null, "hi", null, emptyList()))
        assertNull(ShareIntentParser.parse(null, "text/plain", "hi", null, emptyList()))
        assertNull(ShareIntentParser.parse(send, "text/plain", "   ", null, emptyList()))
    }

    @Test
    fun onlyContentImageStreamsAreAcceptedAndCapped() {
        val streams = (1..12).map { "content://media/external/images/$it" } +
            listOf("file:///data/data/com.hydrogen.ai/files/secret.png", null)
        val shared = ShareIntentParser.parse(sendMultiple, "image/*", null, null, streams)!!
        assertEquals(ShareIntentParser.MAX_SHARED_IMAGES, shared.imageUris.size)
        assertTrue(shared.imageUris.all { it.startsWith("content://") })
        assertEquals(3, shared.droppedItems) // 2 over the cap + the file:// uri
        assertNull(shared.declaredImageType) // wildcard is never used as a type hint
        val png = ShareIntentParser.parse(send, "image/png", null, null, listOf("content://media/1"))!!
        assertEquals("image/png", png.declaredImageType)
    }

    @Test
    fun nonImageStreamsAreNotRead() {
        val shared = ShareIntentParser.parse(send, "application/pdf", null, null, listOf("content://docs/1"))!!
        assertTrue(shared.isEmpty)
        assertEquals(1, shared.droppedItems)
        val onlyFile = ShareIntentParser.parse(send, "image/png", null, null, listOf("FILE:///sdcard/x.png"))!!
        assertTrue(onlyFile.imageUris.isEmpty())
        assertEquals(1, onlyFile.droppedItems)
    }

    @Test
    fun longTextIsTruncated() {
        val shared = ShareIntentParser.parse(send, "text/plain", "a".repeat(30_000), null, emptyList())!!
        assertEquals(ShareIntentParser.MAX_SHARED_TEXT_CHARS, shared.text!!.length)
    }

    @Test
    fun mergeKeepsWhatTheUserAlreadyTyped() {
        assertEquals("shared", ShareIntentParser.mergeIntoDraft("", " shared "))
        assertEquals("mine\n\nshared", ShareIntentParser.mergeIntoDraft("mine  ", "shared"))
        assertEquals("mine", ShareIntentParser.mergeIntoDraft("mine", null))
    }

    @Test
    fun ownFileProviderStreamsAreNeverRead() {
        assertTrue(!ShareIntentParser.isAcceptableStream("content://com.hydrogen.ai.fileprovider/camera/a.jpg"))
        assertTrue(!ShareIntentParser.isAcceptableStream("CONTENT://com.hydrogen.ai.debug.fileprovider/documents/x.pdf"))
        assertTrue(!ShareIntentParser.isAcceptableStream("content://0@com.hydrogen.ai.fileprovider/camera/a.jpg"))
        assertTrue(!ShareIntentParser.isAcceptableStream("content:///nothing"))
        assertTrue(ShareIntentParser.isAcceptableStream("content://media/external/images/media/12"))
        assertTrue(ShareIntentParser.isAcceptableStream("content://com.hydrogen.aimore.provider/x"))
        val shared = ShareIntentParser.parse(
            ShareIntentParser.ACTION_SEND, "image/jpeg", null, null,
            listOf("content://com.hydrogen.ai.fileprovider/camera/a.jpg")
        )
        assertEquals(1, shared?.droppedItems)
        assertTrue(shared!!.imageUris.isEmpty())
    }

    @Test
    fun mimeTypeParametersAndWhitespaceDoNotDiscardSharedImages() {
        val padded = ShareIntentParser.parse(send, " image/jpeg ", null, null, listOf("content://media/1"))!!
        assertEquals(listOf("content://media/1"), padded.imageUris)
        assertEquals(0, padded.droppedItems)
        assertEquals("image/jpeg", padded.declaredImageType)
        val parameterized = ShareIntentParser.parse(send, "IMAGE/PNG; charset=utf-8", null, null, listOf("content://media/2"))!!
        assertEquals(listOf("content://media/2"), parameterized.imageUris)
        assertEquals(0, parameterized.droppedItems)
        assertEquals("image/png", parameterized.declaredImageType)
        val blocked = ShareIntentParser.parse(send, " image/png; charset=utf-8 ", null, null,
            listOf("content://com.hydrogen.ai.fileprovider/camera/x.png"))!!
        assertTrue(blocked.imageUris.isEmpty())
        assertEquals(1, blocked.droppedItems)
    }
}
