package com.hydrogen.ai.model

import com.hydrogen.ai.model.ScreenshotPreset.NOTES
import com.hydrogen.ai.model.ScreenshotPreset.RECEIPTS
import com.hydrogen.ai.model.ScreenshotPreset.TIMELINE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotResultsTest {
    private val header = "Photo | Merchant | Date | Total | Currency"

    @Test fun changingThePresetKeepsTheWritersWordsAndOnlyOneVisibleRequest() {
        val text = "  Focus on Tuesday.\n\nLeave out personal details.  "
        val first = RECEIPTS.insertInto(text)
        assertEquals(RECEIPTS, ScreenshotPreset.fromQuestion(first))
        assertEquals(first, RECEIPTS.insertInto(first))
        assertEquals(text, RECEIPTS.removeFrom(first))
        assertEquals(first, NOTES.removeFrom(first))
        assertEquals("", RECEIPTS.removeFrom(RECEIPTS.prompt))
        assertEquals(NOTES.prompt + "\n\n" + text, NOTES.insertInto(first))
        assertEquals(TIMELINE.prompt, TIMELINE.insertInto(""))
        assertNull(ScreenshotPreset.fromQuestion(header))
        assertNull(ScreenshotPreset.fromQuestion("Quoted: $first"))
        assertNull(ScreenshotPreset.fromQuestion(first.replace("receipt", "summary")))
    }

    @Test fun receiptFieldsStayLiteralWithNoGuessedAmountsOrCurrency() {
        val result = requireNotNull(ScreenshotResults.decode(RECEIPTS, 3, """
            | $header |
            | :--- | --- | ---: | :---: | --- |
            | Photo #1 | Market, "West" | ~Tuesday | 1.234,56 | € |
            | 3 | ? | | ~19.99 | ~USD |
        """.trimIndent()))
        assertEquals(1, result.missingPhotos)
        assertEquals(listOf(1, 3), result.rows.map { it.photo })
        assertEquals(
            "\"Photo\",\"Merchant\",\"Date\",\"Total\",\"Currency\"\r\n" +
                "\"1\",\"Market, \"\"West\"\"\",\"Inferred: Tuesday\",\"1.234,56\",\"€\"\r\n" +
                "\"3\",\"Not visible\",\"Not visible\",\"Not visible\",\"Not visible\"\r\n",
            result.exportText()
        )
    }

    @Test fun spreadsheetsReceiveTextEvenWithInvisiblePrefixesAndWideFormulaOperators() {
        for (op in "=+-@＝＋－＠") {
            val value = "\uFEFF\u200B $op(3)"
            val data = requireNotNull(ScreenshotResults.decode(RECEIPTS, 1, "$header\n1| $value |$value|$value|$value"))
            assertEquals("$op(3)", data.rows.single().fields.first())
            assertEquals(4, data.exportText().split("\"'$op(3)\"").size - 1)
        }
    }

    @Test fun invisiblePrefixesDoNotTurnInferredValuesIntoObservedOnes() {
        val data = requireNotNull(ScreenshotResults.decode(RECEIPTS, 1,
            "$header\n1|Store|\uFEFF~Tuesday|\u200B~19.99|\u200D~USD"))
        assertEquals(listOf("Store", "Inferred: Tuesday", "Not visible", "Not visible"), data.rows.single().fields)
    }

    @Test fun missingCellsExtraRowsAndAmbiguousSourcesNeverProduceAPartialFile() {
        val good = "1|Store|Monday|4.00|?"
        for (bad in listOf(
            "0|X|?|?|?", "-1|X|?|?|?", "01|X|?|?|?", "3|X|?|?|?", "1.5|X|?|?|?",
            "2|X|?|?", "2|X|?|?|?|USD", "2|X|\t=?|?|?", "2|X|?|?\u0000|?", "2|X|?|?\u2028|?",
            "2|X|?|?\u2029|?", "2|X|?|?\u202e|?", "2|X|?|?\u2066|?", "2|X|?|?\rMore|?", good, header, "Anything else"
        )) assertNull(bad, ScreenshotResults.decode(RECEIPTS, 2, "$header\n$good\n$bad"))
        assertNull(ScreenshotResults.decode(RECEIPTS, 0, "$header\n$good"))
        assertNull(ScreenshotResults.decode(RECEIPTS, 1, header))
        assertNull(ScreenshotResults.decode(RECEIPTS, 1, good))
        assertNull(ScreenshotResults.decode(NOTES, 1, "$header\n$good"))
    }

    @Test fun timelineKeepsEventOrderAndNotesExportAsPlainTextEvenWhenTheyContainMarkup() {
        val timeline = requireNotNull(ScreenshotResults.decode(TIMELINE, 2,
            "photo|time|speaker|message\r\n2|08:00|Team|Meet here.\r\n2|?|~Host|When?\r\n1|09:00|Team|Now."))
        assertEquals("08:00, Team (Photo 2)\nMeet here.\n\nNot visible, Inferred: Host (Photo 2)\nWhen?\n\n" +
            "09:00, Team (Photo 1)\nNow.", timeline.exportText())
        val markup = "<b>diagram</b> ![chart](https://example.invalid/chart)"
        val notes = requireNotNull(ScreenshotResults.decode(NOTES, 1, "Photo|Heading|Paragraph\n1|Draft|$markup"))
        assertEquals("Draft (Photo 1)\n$markup", notes.exportText())
        assertTrue(notes.preset.fileName.endsWith(".txt"))
    }

    @Test fun payloadRowAndLineLimitsApplyBeforeFormatting() {
        val heading = "Photo|Heading|Paragraph\n"
        assertNull(ScreenshotResults.decode(NOTES, 1, heading + "1|H|" + "x".repeat(2_048)))
        assertNull(ScreenshotResults.decode(NOTES, 1, heading + "1|H|W\n".repeat(1_001)))
        assertNull(ScreenshotResults.decode(NOTES, 1, heading + "1|H|W\n" + "\n".repeat(256_000)))
        assertEquals(1_000, ScreenshotResults.decode(NOTES, 1, heading + "1|H|W\n".repeat(1_000))?.rows?.size)
    }

    @Test fun twoHundredSyntheticReceiptsMaintainTheirSourceNumbersAndUtf8() {
        val rows = (1..200).joinToString("\n") { "$it | 店 $it | ? | $it.00 | 元" }
        val result = requireNotNull(ScreenshotResults.decode(RECEIPTS, 200, "$header\n$rows"))
        assertEquals(0, result.missingPhotos)
        assertEquals(200, result.rows.size)
        assertEquals("店 37", result.rows[36].fields.first())
        assertTrue(result.exportText().endsWith("\"200\",\"店 200\",\"Not visible\",\"200.00\",\"元\"\r\n"))
    }
}
