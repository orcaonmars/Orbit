package com.hydrogen.ai.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MarkdownParser
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerPhotosTest {
    private val photos = List(500) {
        AttachmentManifestItem("file-$it", "receipt.png", "image/png", 1, "", omittedFromRemote = it == 0)
    }
    private val question = ChatMessage("q", "turn", MessageRole.USER, "", 1, attachments = photos)
    private val reply = ChatMessage("a", "retry", MessageRole.ASSISTANT, "Photo 37", 2)

    @Test fun bindsTheVisibleQuestionNotTheLatestTurnOrTheWireId() {
        val comparison = reply.copy(id = "second", correlationId = "different", comparison = true)
        val newest = question.copy(id = "later", attachments = photos.reversed())
        val history = listOf(question, reply, comparison, newest, reply.copy(id = "last"))
        assertSame(photos, answerPhotos("thread", history, 1)?.photos)
        assertSame(photos[36], answerPhotos("thread", history, 2)?.photos?.get(36))
        assertSame(newest.attachments[36], answerPhotos("thread", history, 4)?.photos?.get(36))
        assertEquals(AnswerPhotos("thread", "q", "second", photos), answerPhotos("thread", history, 2))
    }

    @Test fun neverSearchesAcrossAnotherQuestionOrAnUnrelatedRow() {
        for (boundary in listOf(
            question.copy(attachments = emptyList()), question.copy(status = MessageStatus.STAGED),
            question.copy(role = MessageRole.SYSTEM), reply
        )) {
            assertNull(answerPhotos("thread", listOf(question, boundary, reply), 2))
        }
        assertNull(answerPhotos(null, listOf(question, reply), 1))
        assertNull(answerPhotos("thread", listOf(question, reply), 0))
        assertNull(answerPhotos("thread", listOf(question, reply), 2))
        // A streaming "photo 3" could still become "photo 37". It must not open the wrong picture.
        for (status in MessageStatus.entries.filterNot { it == MessageStatus.COMPLETED }) {
            assertNull(answerPhotos("thread", listOf(question, reply.copy(status = status)), 1))
        }
    }

    @Test fun malformedComparisonChainDoesNotScanTheChat() {
        var reads = 0
        val history = object : AbstractList<ChatMessage>() {
            override val size = 2_000
            override fun get(index: Int) = reply.copy(comparison = true).also { reads++ }
        }
        assertNull(answerPhotos("thread", history, history.lastIndex))
        assertTrue(reads <= 4)
    }

    private fun render(text: String, links: PhotoLinks?) = spansToAnnotated(
        (MarkdownParser.parse(text).single() as MdBlock.Paragraph).spans, Color.Black, Color.White, links
    )

    @Test fun emphasisAndRepeatedNumbersPreserveTheOriginalTextAndPositions() {
        val opened = mutableListOf<Int>()
        val text = render("See **Photo 37**, photo **#500** and PHOTO 37.", PhotoLinks(500) { opened += it })
        assertEquals("See Photo 37, photo #500 and PHOTO 37.", text.text)
        val links = text.getLinkAnnotations(0, text.length)
        assertEquals(listOf("Photo 37", "photo #500", "PHOTO 37"), links.map { text.text.substring(it.start, it.end) })
        assertTrue(opened.isEmpty())
        for (link in links) {
            val click = link.item as LinkAnnotation.Clickable
            click.linkInteractionListener!!.onClick(click)
        }
        assertEquals(listOf(36, 499, 36), opened)
    }

    @Test fun hundredsOfReferencesUseTheOriginalOneBasedOrder() {
        val opened = mutableListOf<Int>()
        val prose = (1..500).joinToString(", ") { "photo $it" }
        val text = render(prose, PhotoLinks(500) { opened += it })
        val links = text.getLinkAnnotations(0, text.length)
        assertEquals(500, links.size)
        for (index in listOf(499, 0, 36, 213)) {
            val click = links[index].item as LinkAnnotation.Clickable
            click.linkInteractionListener!!.onClick(click)
        }
        assertEquals(listOf(499, 0, 36, 213), opened)
    }

    @Test fun invalidNumbersFilesAndCodeRemainInert() {
        val text = render(
            "photo 0, photo 01, photo -2, photo 501, photo 9999999999999999, photo 1.5, photo 1,234, " +
                "photo 4.png, photo 2/7, /photo 5, screenshotphoto 6, photo 7x, `photo 8`.",
            PhotoLinks(500) { error("Not a local reference") }
        )
        assertTrue(text.getLinkAnnotations(0, text.length).isEmpty())
        val plain = render("Photo 37", null)
        assertTrue(plain.getLinkAnnotations(0, plain.length).isEmpty())
    }

    @Test fun aPhotoLabelCanOnlyOpenTheLocalViewerWhileOrdinaryLinksAreUntouched() {
        val text = render(
            "[photo 37](https://example.invalid/photo) and [photo 503](https://example.invalid/missing) and [photo 0](https://example.invalid/zero) " +
                "or [notes](https://example.invalid/notes)",
            PhotoLinks(500) {}
        )
        val links = text.getLinkAnnotations(0, text.length)
        assertEquals(2, links.size)
        assertEquals("Photo 37", (links.first { it.item is LinkAnnotation.Clickable }.item as LinkAnnotation.Clickable).tag)
        assertEquals("https://example.invalid/notes", (links.first { it.item is LinkAnnotation.Url }.item as LinkAnnotation.Url).url)
    }
}
