package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Test

class DocumentTextTest {
    private fun words(spans: List<MdSpan>) = spans.joinToString("") { it.text }

    @Test fun theTitleIsAddedUnlessTheDocumentHasOne() {
        val added = DocumentText.read("Notes", "## Part\n\nText")
        assertEquals(MdBlock.Heading(1, listOf(MdSpan("Notes"))), added.first())
        assertEquals(3, added.size)
        assertEquals("Mine", words((DocumentText.read("Notes", "# Mine\n\nText").first() as MdBlock.Heading).spans))
        assertEquals(1, DocumentText.read("Notes", "").size)
    }

    @Test fun aBreakTagIsANewLineButNotInCode() {
        val table = DocumentText.read("T", "| A | B |\n| --- | --- |\n| one<br>two | `<br>` |").last() as MdBlock.Table
        assertEquals("one\ntwo", words(table.rows[0][0]))
        assertEquals("<br>", words(table.rows[0][1]))
        assertEquals("a\nb\nc", words((DocumentText.read("T", "a<br/>b<BR />c").last() as MdBlock.Paragraph).spans))
    }

    @Test fun tasksGetABox() {
        val items = DocumentText.read("T", "- [x] Done\n- [ ] Open\n- [link](https://example.com)\n- [y] Text").drop(1).map { words((it as MdBlock.ListItem).spans) }
        assertEquals(listOf("☑ Done", "☐ Open", "link", "[y] Text"), items)
    }

    @Test fun theFontFollowsTheLanguage() {
        assertEquals("zh-CN" to "Microsoft YaHei", DocumentText.asianFont("水温"))
        assertEquals("ja" to "Yu Gothic", DocumentText.asianFont("水の温度"))
        assertEquals("ko" to "Malgun Gothic", DocumentText.asianFont("온도"))
    }

    @Test fun aWordFileHasItsOwnEnding() {
        assertEquals("Tide pools.docx", PdfMarkdown.fileName("Tide/pools", ".docx"))
        assertEquals("Tide pools.pdf", PdfMarkdown.fileName("Tide/pools"))
    }
}
