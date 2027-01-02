package com.hydrogen.ai.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.data.CrashReports
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h740dp-mdpi")
class CrashReportTest {
    @get:Rule(order = 0) val folder = TemporaryFolder()
    @get:Rule(order = 1) val compose = createNamedComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private val file get() = File(folder.root, CrashReports.FILE_NAME)
    private val versions = "Pagoda 1.2.0 (14), Android 15, Demo Phone"
    private fun reports(target: File = file) = CrashReports(app, versions, target).apply { allow(true) }

    @Test fun aFreshInstallAndAnUpgradeBothWaitForConsent() {
        file.writeText("Earlier report")
        val off = CrashReports(app, versions, file)
        assertFalse(off.enabled)
        assertNull(off.pending)
        assertFalse(file.exists())
        val error = crash()
        var forwarded: Throwable? = null
        off.handler { _, cause -> forwarded = cause }.uncaughtException(Thread(), error)
        assertSame(error, forwarded)
        assertFalse(file.exists())
        off.allow(true)
        assertNull(CrashReports(app, versions, file).pending)
    }

    @Test fun onlyTheLastCrashIsKeptAndTurningItOffForgetsIt() {
        val active = reports()
        active.record(IllegalArgumentException("Earlier"))
        active.record(crash())
        val restarted = CrashReports(app, versions, file)
        assertTrue(restarted.enabled)
        val report = checkNotNull(restarted.pending)
        assertTrue(report.contains("IllegalStateException"))
        assertFalse(report.contains("IllegalArgumentException"))
        restarted.allow(false)
        assertNull(restarted.pending)
        assertFalse(file.exists())
        active.record(crash())
        assertFalse(file.exists())
        assertFalse(CrashReports(app, versions, file).enabled)
    }

    private val secret = "sk-ant-demo1234567890"
    private val prompt = "My private question about tide tables"
    private fun crash() = IllegalStateException("$prompt $secret", RuntimeException("C:/private/notes.txt at 192.168.1.20"))
        .apply { addSuppressed(IllegalArgumentException(prompt)) }

    private fun afterACrash() = reports().record(crash()).let { reports() }

    @Test fun theReportSaysWhereButNeverQuotesTheError() {
        val report = checkNotNull(afterACrash().pending)
        assertTrue(report.startsWith(versions))
        assertTrue(report.contains("java.lang.IllegalStateException"))
        assertTrue(report.contains("Caused by java.lang.RuntimeException"))
        assertTrue(report.contains("CrashReportTest"))
        for (private in listOf(secret, prompt, "tide", "notes.txt", "192.168")) assertFalse(private, report.contains(private))
    }

    @Test fun stackFramesCannotQuoteFilePathsKeysOrChatText() {
        val question = "private words from a chat"
        val key = "sk-proj-fixture123456789"
        val error = IllegalStateException(question, RuntimeException(key)).apply {
            stackTrace = arrayOf(
                StackTraceElement("com.example.Screen", "open", "/home/someone/Notes.kt", 42),
                StackTraceElement("com.example.$key", "reply", "Notes.kt", 43),
                StackTraceElement("com.example.Chat", question, "D:\\home\\someone\\Notes.kt", 44)
            )
            addSuppressed(IllegalArgumentException("$question $key"))
        }
        reports().record(error)
        val report = checkNotNull(reports().pending)
        assertEquals(report, file.readText())
        assertTrue(report.contains("com.example.Screen.open"))
        assertTrue(report.contains("42"))
        for (private in listOf(key, question, "someone", "Notes.kt")) assertFalse(private, report.contains(private))
    }

    @Test fun aHugeOrCircularErrorStaysSmall() {
        val first = IllegalStateException()
        val second = RuntimeException(first)
        first.initCause(second)
        first.stackTrace = Array(5_000) { StackTraceElement("com.example.Deep", "again", "Deep.kt", it) }
        val report = CrashReports.describe(first, versions)
        assertTrue(report.length <= CrashReports.MAX_CHARS)
        assertTrue(report.contains("and 4970 more"))
        assertEquals(1, Regex("Caused by").findAll(report).count())
        // Browsers and GitHub refuse very long addresses.
        assertTrue(crashIssueIntent("\n".repeat(CrashReports.MAX_CHARS / 40) + "x".repeat(3_900)).dataString!!.length < 8_000)
        assertTrue(crashIssueIntent(report).dataString!!.length < 8_000)
    }

    @Test fun everyCrashIsPassedOnEvenWhenTheReportCannotBeWritten() {
        val passedOn = mutableListOf<Throwable>()
        val error = crash()
        reports().handler { _, it -> passedOn += it }.uncaughtException(Thread(), error)
        assertTrue(file.exists())
        reports(File(folder.newFile("taken"), "report")).handler { _, it -> passedOn += it }
            .uncaughtException(Thread(), error)
        assertEquals(2, passedOn.size)
        assertSame(error, passedOn[1])
    }

    @Test fun nothingIsOfferedWithoutACrashOrFromADamagedFile() {
        assertNull(reports().pending)
        file.writeText("x".repeat(20_000))
        assertNull(reports().pending)
    }

    private fun show(reports: CrashReports) = compose.setContent { HydrogenAITheme(darkTheme = true) { CrashReportDialog(reports) } }

    @Test fun gitHubOpensWithTheReportFilledInAndTheFileIsGone() {
        val reports = afterACrash()
        val report = checkNotNull(reports.pending)
        show(reports)
        compose.onNodeWithText(report).assertExists()
        assertNull(shadowOf(app).nextStartedActivity)
        keep()
        compose.onNodeWithText("Report on GitHub").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals("github.com", opened.data?.host)
        assertEquals("/orcaonmars/Orbit/issues/new", opened.data?.path)
        assertTrue(opened.data?.getQueryParameter("body").orEmpty().contains(report))
        compose.onNodeWithText("Pagoda closed unexpectedly").assertDoesNotExist()
        assertFalse(file.exists())
    }

    @Test fun emailOpensADraft() {
        val reports = afterACrash()
        val report = checkNotNull(reports.pending)
        show(reports)
        compose.onNodeWithText("Send by email").assertIsDisplayed().performClick()
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_SENDTO, opened.action)
        assertTrue(opened.dataString!!.startsWith("mailto:orcaonmars@gmail.com?subject="))
        assertTrue(android.net.Uri.decode(opened.dataString).contains(report))
    }

    @Test fun notSendingDeletesItAndOpensNothing() {
        show(afterACrash())
        compose.onNodeWithText("Don’t send").assertIsDisplayed().performClick()
        assertNull(shadowOf(app).nextStartedActivity)
        assertFalse(file.exists())
        assertNull(reports().pending)
    }

    @Test fun theChoicesFitAtLargeText() {
        val reports = afterACrash()
        compose.atLargeType { CrashReportDialog(reports) }
        for (label in listOf("Report on GitHub", "Send by email", "Don’t send")) {
            compose.onNodeWithText(label).assertIsDisplayed().assertTextFits()
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w680dp-h240dp-land-mdpi")
    fun aShortWindowStillLetsYouReadTheReportBeforeDeciding() {
        val reports = afterACrash()
        val report = checkNotNull(reports.pending)
        compose.atLargeType { CrashReportDialog(reports) }
        compose.onNodeWithText("Pagoda closed unexpectedly").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(report).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Report on GitHub").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Send by email").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Don’t send").performScrollTo().assertIsDisplayed().performClick()
        assertNull(shadowOf(app).nextStartedActivity)
        assertNull(reports.pending)
        assertFalse(file.exists())
    }

    private fun keep() {
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "crash").apply { mkdirs() } } ?: return
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "report.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
