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

    /** The linked text of each reference and the 1-based photo it opens. */
    private fun references(text: String): List<Pair<String, Int>> {
        val opened = mutableListOf<Int>()
        val shown = render(text, PhotoLinks(500) { opened += it + 1 })
        return shown.getLinkAnnotations(0, shown.length).sortedBy { it.start }.map { link ->
            val click = link.item as LinkAnnotation.Clickable
            click.linkInteractionListener!!.onClick(click)
            shown.text.substring(link.start, link.end) to opened.last()
        }
    }

    @Test fun everyNumberInAListOpensItsOwnPhoto() {
        assertEquals(listOf("Photos 3" to 3, "7" to 7, "12" to 12), references("Photos 3, 7 and 12 match."))
        assertEquals(listOf("photos 3" to 3, "7" to 7, "12" to 12), references("See photos 3, 7, and 12."))
        assertEquals(listOf("photos: 3" to 3, "7" to 7), references("Q1: 4.20 (photos: 3,7)"))
        assertEquals(listOf("photos #3" to 3, "#40" to 40), references("photos **#3** & **#40**"))
        assertEquals(listOf("photos 21" to 21, "40" to 40), references("photos 21–40"))
        assertEquals(listOf("photos 21" to 21, "40" to 40), references("photos 21 to 40 show it"))
        assertEquals(listOf("Photo 2" to 2, "photos 5" to 5, "6" to 6), references("Photo 2, then photos 5 and 6."))
    }

    @Test fun countsAndUnclearListsStayPlain() {
        assertEquals(listOf("photos 3" to 3, "7" to 7), references("photos 3, 7 and 2 others"))
        assertEquals(listOf("photos 3" to 3), references("photos 3 and 501"))
        for (text in listOf("photos 3", "3 photos", "photos 1,234", "photos 3 and 7x", "photos 2, 4.png", "photos 0, 01",
            "myphotos 3, 7", "photos 3/7", "`photos 3, 7`")) {
            assertEquals(text, emptyList<Pair<String, Int>>(), references(text))
        }
    }

    @Test fun chineseAnswersOpenTheirPhotosToo() {
        assertEquals(listOf("照片3" to 3), references("见照片3。"))
        assertEquals(listOf("照片 3" to 3), references("照片 3 显示总额"))
        assertEquals(listOf("照片 3" to 3, "7" to 7, "12" to 12), references("在照片 3、7 和 12 中"))
        assertEquals(listOf("第 3 张照片" to 3), references("总额在第 3 张照片里"))
        assertEquals(listOf("第3" to 3, "7" to 7), references("第3、7张图片"))
        for (text in listOf("照片3张", "照片 3 月拍摄", "3张照片", "第3张收据", "照片 3.5", "照片 1,234", "照片 501")) {
            assertEquals(text, emptyList<Pair<String, Int>>(), references(text))
        }
    }
}
