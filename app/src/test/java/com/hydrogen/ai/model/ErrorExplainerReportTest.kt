package com.hydrogen.ai.model

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorExplainerReportTest {

    private val utc = TimeZone.getTimeZone("UTC")

    private fun fullEntry() = ErrorLogEntry(
        id = "e1",
        atEpochMs = 0L,
        category = ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429,
        httpStatus = 429,
        service = "OpenAI",
        modelId = "gpt-x",
        message = "Too many requests right now.",
        detail = "rate_limit_exceeded",
        sourceLayer = "provider",
        retryAfterSeconds = 30
    )

    @Test
    fun formatTimeUsesTheGivenZone() {
        assertEquals("2023-11-14 22:13:20", ErrorExplainer.formatTime(1_700_000_000_000L, utc))
        assertEquals(
            "2023-11-15 03:43:20",
            ErrorExplainer.formatTime(1_700_000_000_000L, TimeZone.getTimeZone("GMT+05:30"))
        )
        assertEquals("1969-12-31 16:00:00", ErrorExplainer.formatTime(0L, TimeZone.getTimeZone("GMT-08:00")))
    }

    @Test
    fun fullEntryListsEveryFieldInOrder() {
        val expected = "Pagoda error report\n" +
            "Time: 1970-01-01 00:00:00\n" +
            "Problem: Too many requests\n" +
            "Provider: OpenAI\n" +
            "Model: gpt-x\n" +
            "Status: 429\n" +
            "Where: provider\n" +
            "Retry after: 30 s\n" +
            "Message: Too many requests right now.\n" +
            "Details: rate_limit_exceeded\n" +
            "App: Pagoda 1.2.3\n" +
            "Chat text and API keys are never included."
        assertEquals(expected, ErrorExplainer.report(fullEntry(), "1.2.3", utc))
    }

    @Test
    fun theLastStepIsShownOnlyWhenItWasRecorded() {
        assertFalse(ErrorExplainer.report(fullEntry(), "1", utc).contains("Last step"))
        for (step in RequestStep.values()) {
            val report = ErrorExplainer.report(fullEntry().copy(lastStep = step), "1", utc)
            assertTrue(report, report.contains("Where: provider\n" + ErrorExplainer.lastStepText(step) + "\nRetry after"))
        }
    }

    @Test
    fun theErrorLogKeepsTheLastStepAndReadsEntriesWithoutOne() {
        val error = ProviderError(ProviderErrorCategory.NETWORK_TIMEOUT, userMessage = "No answer.", lastStep = RequestStep.SENT)
        val entry = ErrorLog.entryFor("e", error, 1L, "OpenAI", "", "m")
        assertEquals(RequestStep.SENT, ErrorLog.decode(ErrorLog.encode(listOf(entry))).single().lastStep)
        val older = """[{"id":"e","atEpochMs":1,"category":"NETWORK_TIMEOUT","message":"No answer."}]"""
        assertEquals(null, ErrorLog.decode(older).single().lastStep)
    }

    @Test
    fun ownServerEntryShowsHostAndSkipsEmptyFields() {
        val entry = ErrorLogEntry(
            id = "e2",
            atEpochMs = 1_700_000_000_000L,
            category = ProviderErrorCategory.NETWORK_TIMEOUT,
            serverHost = "192.168.1.5:1234",
            message = "No answer."
        )
        val expected = "Pagoda error report\n" +
            "Time: 2023-11-14 22:13:20\n" +
            "Problem: Can't reach the server\n" +
            "Provider: 192.168.1.5:1234\n" +
            "Where: client\n" +
            "Message: No answer.\n" +
            "App: Pagoda 0.9\n" +
            "Chat text and API keys are never included."
        assertEquals(expected, ErrorExplainer.report(entry, "0.9", utc))
    }

    @Test
    fun noServiceAndNoHostSaysYourServer() {
        val entry = ErrorLogEntry(
            id = "e3",
            atEpochMs = 0L,
            category = ProviderErrorCategory.SERVER_5XX,
            modelId = "   ",
            message = "Broke.",
            detail = "  "
        )
        val report = ErrorExplainer.report(entry, "1.0", utc)
        assertTrue(report.contains("\nProvider: Your server\n"))
        assertTrue(report.contains("\nProblem: Server problem\n"))
        // Blank model and blank detail leave their lines out.
        assertFalse(report.contains("Model:"))
        assertFalse(report.contains("Details:"))
        assertFalse(report.contains("Status:"))
        assertFalse(report.contains("Retry after:"))
    }

    @Test
    fun namedServiceWinsOverServerHost() {
        val entry = fullEntry().copy(serverHost = "10.0.0.2:8080")
        val report = ErrorExplainer.report(entry, "1.2.3", utc)
        assertTrue(report.contains("\nProvider: OpenAI\n"))
        assertFalse(report.contains("10.0.0.2"))
    }

    @Test
    fun reportNeverEndsWithANewline() {
        assertTrue(ErrorExplainer.report(fullEntry(), "1.2.3", utc).endsWith("never included."))
    }

    @Test
    fun emptyLogSaysSo() {
        assertEquals("Pagoda error log is empty.", ErrorExplainer.reportAll(emptyList(), "1.2.3", utc))
    }

    @Test
    fun reportAllJoinsReportsWithABlankLineInTheGivenOrder() {
        val first = fullEntry()
        val second = fullEntry().copy(id = "e9", atEpochMs = 1_700_000_000_000L, message = "Again.")
        val all = ErrorExplainer.reportAll(listOf(first, second), "1.2.3", utc)
        assertEquals(
            ErrorExplainer.report(first, "1.2.3", utc) + "\n\n" + ErrorExplainer.report(second, "1.2.3", utc),
            all
        )
        assertTrue(all.indexOf("Message: Too many requests right now.") < all.indexOf("Message: Again."))
    }

    @Test
    fun singleEntryReportAllIsThatReport() {
        assertEquals(
            ErrorExplainer.report(fullEntry(), "2.0", utc),
            ErrorExplainer.reportAll(listOf(fullEntry()), "2.0", utc)
        )
    }
}
