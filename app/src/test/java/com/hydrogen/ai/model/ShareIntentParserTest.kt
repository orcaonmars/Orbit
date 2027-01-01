package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareIntentParserTest {

    private val send = ShareIntentParser.ACTION_SEND
    private val sendMultiple = ShareIntentParser.ACTION_SEND_MULTIPLE

    @Test fun aPhotoListedTwiceIsAddedOnceAndCounted() {
        val uris = listOf("content://media/1", "content://media/2", "content://media/1", "content://media/1")
        val shared = ShareIntentParser.parse(ShareIntentParser.ACTION_SEND_MULTIPLE, "image/*", null, null, uris)!!
        assertEquals(listOf("content://media/1", "content://media/2"), shared.imageUris)
        assertEquals(2, shared.repeated)
        assertEquals("A repeat is not an unsupported item", 0, shared.droppedItems)
        assertEquals(0, shared.overLimit)
    }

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
        val streams = (1..ShareIntentParser.MAX_SHARED_IMAGES + 2).map { "content://media/external/images/$it" } +
            listOf("file:///data/data/com.hydrogen.ai/files/secret.png", null)
        val shared = ShareIntentParser.parse(sendMultiple, "image/*", null, null, streams)!!
        assertEquals(ShareIntentParser.MAX_SHARED_IMAGES, shared.imageUris.size)
        assertTrue(shared.imageUris.all { it.startsWith("content://") })
        assertEquals(1, shared.droppedItems) // the file:// uri
        assertEquals(2, shared.overLimit)
        assertEquals(200, ShareIntentParser.parse(sendMultiple, "image/*", null, null,
            (1..200).map { "content://media/external/images/$it" })!!.imageUris.size)
        assertNull(shared.declaredImageType) // wildcard is never used as a type hint
        val png = ShareIntentParser.parse(send, "image/png", null, null, listOf("content://media/1"))!!
        assertEquals("image/png", png.declaredImageType)
    }

    @Test
    fun documentsGoTheWayOfTheFilesButton() {
        val pdf = ShareIntentParser.parse(send, "application/pdf", null, null, listOf("content://docs/1"))!!
        assertEquals(listOf("content://docs/1"), pdf.fileUris)
        assertTrue(pdf.imageUris.isEmpty())
        assertFalse(pdf.isEmpty)
        assertEquals(0, pdf.droppedItems)
        // A text file from a file manager has the type of shared words, but its words are in the stream.
        val note = ShareIntentParser.parse(send, "text/plain", null, null, listOf("content://docs/note.txt"))!!
        assertEquals(listOf("content://docs/note.txt"), note.fileUris)
        val onlyFile = ShareIntentParser.parse(send, "image/png", null, null, listOf("FILE:///sdcard/x.png"))!!
        assertTrue(onlyFile.imageUris.isEmpty())
        assertEquals(1, onlyFile.droppedItems)
    }

    @Test
    fun aMixedShareKeepsPhotosAndDocumentsButNeverOrbitsOwnFiles() {
        val shared = ShareIntentParser.parse(sendMultiple, "*/*", "Compare these", null, listOf(
            "content://media/1", "content://docs/2.pdf", "content://docs/2.pdf", "file:///data/secret",
            "content://com.hydrogen.ai.fileprovider/documents/x.pdf"))!!
        assertEquals(listOf("content://media/1", "content://docs/2.pdf"), shared.fileUris)
        assertEquals("Compare these", shared.text)
        assertEquals(2, shared.droppedItems)
        assertEquals(0, shared.repeated)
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
    fun releasedAppFileProviderStreamsAreNeverRead() {
        // The released app's FileProvider is "io.github.orcaonmars.orbit.fileprovider" (applicationId + suffix).
        val release = "content://io.github.orcaonmars.orbit.fileprovider/camera/a.jpg"
        assertTrue(!ShareIntentParser.isAcceptableStream(release))
        assertTrue(!ShareIntentParser.isAcceptableStream("CONTENT://IO.GITHUB.ORCAONMARS.ORBIT.FILEPROVIDER/documents/x.pdf"))
        assertTrue(!ShareIntentParser.isAcceptableStream("content://0@io.github.orcaonmars.orbit.fileprovider/camera/a.jpg"))
        assertTrue(!ShareIntentParser.isAcceptableStream("content://io%2Egithub%2Eorcaonmars%2Eorbit.fileprovider/camera/a.jpg"))
        assertTrue(!ShareIntentParser.isAcceptableStream("content://io.github.orcaonmars.orbit/x"))
        assertTrue(!ShareIntentParser.isAcceptableStream("content://io.github.orcaonmars.orbit.debug.fileprovider/camera/a.jpg"))
        assertTrue(ShareIntentParser.isAcceptableStream("content://io.github.orcaonmars.orbitmore.provider/x"))
        val shared = ShareIntentParser.parse(ShareIntentParser.ACTION_SEND, "image/jpeg", null, null, listOf(release))!!
        assertTrue(shared.imageUris.isEmpty())
        assertEquals(1, shared.droppedItems)
    }

    @Test
    fun theRunningPackageIsRefusedWhateverItIsCalled() {
        val forked = "content://org.example.orbitfork.fileprovider/camera/a.jpg"
        assertTrue(ShareIntentParser.isAcceptableStream(forked))
        assertTrue(!ShareIntentParser.isAcceptableStream(forked, ownPackage = "org.example.orbitfork"))
        assertTrue(ShareIntentParser.isAcceptableStream(forked, ownPackage = " "))
        val shared = ShareIntentParser.parse(
            ShareIntentParser.ACTION_SEND_MULTIPLE, "image/*", null, null,
            listOf(forked, "content://media/external/images/media/3"),
            ownPackage = "org.example.orbitfork"
        )!!
        assertEquals(listOf("content://media/external/images/media/3"), shared.imageUris)
        assertEquals(1, shared.droppedItems)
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

    @Test
    fun disguisedOwnAuthoritiesAreRejected() {
        val disguised = listOf(
            "content://com%2Ehydrogen%2Eai.fileprovider/camera/a.jpg",
            "content://com%2ehydrogen%2eai/x",
            "content://com.hydrogen.ai#x/camera/a.jpg",
            "content://com.hydrogen.ai?x=1/camera/a.jpg",
            "content://com.hydrogen.ai\\x/camera/a.jpg",
            "content://com.hydrogen.ai:8080/camera/a.jpg",
            "content://com.hydrogen.ai.fileprovider:443/camera/a.jpg",
            "content://user:pw@com.hydrogen.ai.fileprovider/camera/a.jpg",
            "content://x%40com.hydrogen.ai.fileprovider/camera/a.jpg",
            "content://com.hydrogen.ai./camera/a.jpg",
            "content://COM.HYDROGEN.AI.FILEPROVIDER/camera/a.jpg"
        )
        disguised.forEach { assertFalse(it, ShareIntentParser.isAcceptableStream(it)) }
        val shared = ShareIntentParser.parse(send, "image/jpeg", null, null, disguised)!!
        assertTrue(shared.imageUris.isEmpty())
        assertEquals(disguised.size, shared.droppedItems)
    }

    @Test
    fun malformedOrUnsafeAuthoritiesAreRejected() {
        assertFalse(ShareIntentParser.isAcceptableStream("content://com.example%zz/a"))
        assertFalse(ShareIntentParser.isAcceptableStream("content://com.example%2/a"))
        assertFalse(ShareIntentParser.isAcceptableStream("content://com.example%FF/a"))
        assertFalse(ShareIntentParser.isAcceptableStream("content://com.ex%20ample/a"))
        assertFalse(ShareIntentParser.isAcceptableStream("content://com.ex%0Aample/a"))
        assertFalse(ShareIntentParser.isAcceptableStream("content://#frag"))
        assertFalse(ShareIntentParser.isAcceptableStream("content://user@/a"))
    }

    @Test
    fun legitimateThirdPartyAuthoritiesStillWork() {
        assertTrue(ShareIntentParser.isAcceptableStream("content://com.android.providers.media.documents/document/image%3A1"))
        assertTrue(ShareIntentParser.isAcceptableStream("content://com.android.providers.media.documents/document/image:1"))
        assertTrue(ShareIntentParser.isAcceptableStream("content://media/external/images/media/12?x=1"))
        assertTrue(ShareIntentParser.isAcceptableStream("content://com.hydrogen.aimore.provider/x"))
    }

    @Test
    fun subjectIsDroppedOnlyWhenTheBodyOpensWithItOrRepeatsTheLink() {
        assertEquals("a\n\nCheck out a great article",
            ShareIntentParser.parse(send, "text/plain", "Check out a great article", "a", emptyList())!!.text)
        assertEquals("Re\n\nPlease reply: Re the meeting",
            ShareIntentParser.parse(send, "text/plain", "Please reply: Re the meeting", "Re", emptyList())!!.text)
        assertEquals("great article: details",
            ShareIntentParser.parse(send, "text/plain", "great article: details", " Great Article ", emptyList())!!.text)
        assertEquals("HELLO", ShareIntentParser.parse(send, "text/plain", "HELLO", "hello", emptyList())!!.text)
        assertEquals("Read https://example.com/a now",
            ShareIntentParser.parse(send, "text/plain", "Read https://example.com/a now", "https://example.com/a", emptyList())!!.text)
    }

    @Test
    fun truncationKeepsSurrogatePairsWholeAndIsReported() {
        val short = ShareIntentParser.parse(send, "text/plain", "short text", null, emptyList())!!
        assertFalse(short.textTruncated)
        val exact = ShareIntentParser.parse(send, "text/plain", "a".repeat(ShareIntentParser.MAX_SHARED_TEXT_CHARS), null, emptyList())!!
        assertFalse(exact.textTruncated)
        assertEquals(ShareIntentParser.MAX_SHARED_TEXT_CHARS, exact.text!!.length)

        val atBoundary = "a".repeat(ShareIntentParser.MAX_SHARED_TEXT_CHARS - 1) + "😀" + "tail"
        val cut = ShareIntentParser.parse(send, "text/plain", atBoundary, null, emptyList())!!
        assertTrue(cut.textTruncated)
        assertEquals(ShareIntentParser.MAX_SHARED_TEXT_CHARS - 1, cut.text!!.length)
        assertTrue(cut.text!!.none { Character.isSurrogate(it) })

        val long = ShareIntentParser.parse(send, "text/plain", "a".repeat(30_000), null, emptyList())!!
        assertTrue(long.textTruncated)
        assertFalse(ShareIntentParser.parse(send, "image/png", null, null, listOf("content://media/1"))!!.textTruncated)
    }
}
