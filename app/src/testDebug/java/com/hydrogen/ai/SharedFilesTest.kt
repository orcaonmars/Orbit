package com.hydrogen.ai

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import com.hydrogen.ai.model.ShareIntentParser
import com.hydrogen.ai.model.SharedContent
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SharedFilesTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun takes(action: String, type: String) = app.packageManager
        .queryIntentActivities(Intent(action).setType(type).setPackage(app.packageName), 0).any { it.activityInfo.name == MainActivity::class.java.name }

    @Test fun orbitIsInTheShareSheetForTheFilesItCanRead() {
        for (action in listOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) {
            for (type in listOf("application/pdf", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/json", "text/plain", "text/csv", "image/png")) assertTrue("$action $type", takes(action, type))
            assertFalse(action, takes(action, "video/mp4"))
        }
    }

    /** Each chat window holds every chat in memory, so a second one saves over what was written in the first. */
    @Test fun aShareOrTheAssistantNeverOpensASecondChatWindow() {
        for (intent in listOf(Intent(Intent.ACTION_SEND).setType("text/plain"), Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/png"),
            Intent(Intent.ACTION_ASSIST), Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER))) {
            val window = app.packageManager.queryIntentActivities(intent.setPackage(app.packageName), 0)
                .single { it.activityInfo.name == MainActivity::class.java.name }.activityInfo
            assertEquals(intent.action, ActivityInfo.LAUNCH_SINGLE_TASK, window.launchMode)
        }
    }

    private fun select(words: CharSequence?, action: String = Intent.ACTION_PROCESS_TEXT, state: Bundle? = null): Intent? {
        val entry = Intent(action).setType("text/plain").setComponent(ComponentName(app, ProcessTextActivity::class.java))
        if (words != null) entry.putExtra(Intent.EXTRA_PROCESS_TEXT, words)
        val controller = Robolectric.buildActivity(ProcessTextActivity::class.java, entry).create(state)
        val activity = controller.get()
        assertTrue(activity.isFinishing)
        return shadowOf(activity).nextStartedActivity.also { controller.destroy() }
    }

    @Test fun selectedTextGoesToTheMessageBoxLikeAShare() {
        val entry = app.packageManager.queryIntentActivities(Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").setPackage(app.packageName), 0).single()
        assertEquals("Ask Orbit", entry.loadLabel(app.packageManager).toString())
        val next = select("A quick note")!!
        assertEquals(MainActivity::class.java.name, next.component?.className)
        assertEquals("A quick note", ShareIntentParser.parse(next.action, next.type, next.getStringExtra(Intent.EXTRA_TEXT), null, emptyList())?.text)
        assertTrue(next.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0 && next.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
        val long = select("x".repeat(500_000))!!.getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue(ShareIntentParser.parse(Intent.ACTION_SEND, "text/plain", long, null, emptyList())!!.textTruncated)
    }

    @Test fun nothingOpensWithoutWordsOrTwice() {
        assertNull(select(null))
        assertNull(select("  "))
        assertNull(select("words", action = Intent.ACTION_SEND))
        assertNull(select("words", state = Bundle()))
    }

    @Test fun aShareNobodyTookYetSurvivesANewScreen() {
        val share = Intent(Intent.ACTION_SEND).setClass(app, MainActivity::class.java).setType("application/pdf")
            .putExtra(Intent.EXTRA_STREAM, Uri.parse("content://docs/report.pdf")).putExtra(Intent.EXTRA_TEXT, "Summarize")
        val saved = Bundle()
        Robolectric.buildActivity(MainActivity::class.java, share).create().saveInstanceState(saved).destroy()
        val again = Bundle()
        Robolectric.buildActivity(MainActivity::class.java, share).create(saved).saveInstanceState(again).destroy()
        val kept = Json.decodeFromString<SharedContent>(again.getString("pendingShare")!!)
        assertEquals("Summarize" to listOf("content://docs/report.pdf"), kept.text to kept.fileUris)
    }
}
