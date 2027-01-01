package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChineseFilesTest {
    /** Text in a font that names its encoding and has no ToUnicode map. */
    private fun pdf(encoding: String, operators: String) = ("%PDF-1.4\n" +
        "1 0 obj\n<< /Type /Page /Resources << /Font << /F1 5 0 R >> >> /Contents 3 0 R >>\nendobj\n" +
        "3 0 obj\n<< /Length ${operators.length} >>\nstream\n$operators\nendstream\nendobj\n" +
        "5 0 obj\n<< /Type /Font /Subtype /Type0 /BaseFont /Sample /Encoding /$encoding >>\nendobj\n" +
        "trailer\n<< /Root 1 0 R >>\n%%EOF\n").toByteArray(Charsets.ISO_8859_1)

    private fun read(encoding: String, hex: String) = PdfTextExtractor.extract(pdf(encoding, "BT /F1 12 Tf <$hex> Tj ET"))

    @Test
    fun pdfsWithAStandardEncodingAreRead() {
        for ((encoding, hex, text) in listOf(
            Triple("GBK-EUC-H", "C4E3BAC3", "你好"),
            Triple("GB-EUC-H", "C4E3BAC3", "你好"),
            Triple("UniGB-UCS2-H", "4F60597D", "你好"),
            Triple("UniGB-UTF16-H", "4F60597D", "你好"),
            Triple("ETen-B5-H", "A741A66E", "你好"),
            Triple("90ms-RKSJ-H", "93FA967B", "日本"),
            Triple("KSCms-UHC-H", "C7D1B1B9", "한국")
        )) {
            val result = read(encoding, hex)
            assertNull(encoding, result.reason)
            assertEquals(encoding, text, result.text)
        }
    }

    @Test
    fun glyphNumbersWithoutAMapStayUnreadable() {
        assertEquals(PdfTextExtractor.REASON_UNREADABLE, read("Identity-H", "00340058").reason)
    }

    @Test
    fun wordsInSeveralPiecesGetNoSpaces() {
        val result = PdfTextExtractor.extract(pdf("GBK-EUC-H", "BT /F1 10 Tf <C4E3BAC3> Tj 20 0 Td <CAC0BDE7> Tj ET"))
        assertEquals("你好世界", result.text)
    }

    private val table = "姓名,城市,备注\n张伟,上海,周一上午到，请带上合同。\n李娜,北京,已经付款\n"

    @Test
    fun gbkTextIsRead() {
        val bytes = table.toByteArray(charset("GBK"))
        assertEquals(table, FileAttachPolicy.decodeText(bytes))
        // The size limit can cut the last character in two.
        val cut = bytes.copyOf(bytes.size - 2)
        assertEquals(table.dropLast(2), FileAttachPolicy.decodeText(cut))
    }

    @Test
    fun otherTextDoesNotTurnIntoChinese() {
        assertEquals(table, FileAttachPolicy.decodeText(table.toByteArray()))
        for ((text, name) in listOf(
            "이름,도시,메모\n김민수,서울,월요일 오전에 도착합니다. 계약서를 가져오세요.\n" to "EUC-KR",
            "名前、都市、メモ。月曜日の午前中に到着します。契約書を持ってきてください。" to "Shift_JIS",
            "Prénom;Ville;Été\nRené;Orléans;déjà payé, à côté" to "windows-1252",
            "Имя, город, примечание. Приедет в понедельник утром." to "windows-1251"
        )) {
            val decoded = FileAttachPolicy.decodeText(text.toByteArray(charset(name)))!!
            assertTrue(name, '\uFFFD' in decoded)
            assertFalse(name, decoded.any { it in '\u4E00'..'\u9FFF' })
        }
    }

    @Test
    fun everyServiceThatOrbitOffersKeepsALongChat() {
        for (preset in ProviderPreset.entries.filter { it.group == PresetGroup.HOSTED }) {
            val config = RelayConfig(route = preset.route, baseUrl = preset.defaultBaseUrl)
            assertTrue(preset.title, ContextWindowTrimmer.budgetFor(config) >= ContextWindowTrimmer.HOSTED_CONTEXT_BUDGET_CHARS)
        }
        val custom = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1")
        assertEquals(ContextWindowTrimmer.HOSTED_CONTEXT_BUDGET_CHARS, ContextWindowTrimmer.budgetFor(custom))
    }
}
