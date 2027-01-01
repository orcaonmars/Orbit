package com.hydrogen.ai

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.SharedPrefsAppVersionStore
import com.hydrogen.ai.data.SharedPrefsRelayConfigStore
import com.hydrogen.ai.model.*
import java.io.File
import kotlinx.coroutines.runBlocking

/** Synthetic saved answer and real Compose controls. No key, browser launch, provider request or paid call. */
class WebSearchInstrumentation : Instrumentation() {
    private var disposable = false

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        disposable = arguments?.getString("disposableSynthetic") == "true"
        start()
    }

    private fun nodes(root: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> {
        if (root == null) return emptyList()
        return buildList {
            add(root)
            for (i in 0 until root.childCount) addAll(nodes(root.getChild(i)))
        }
    }

    private fun screen() = nodes(uiAutomation.rootInActiveWindow)

    private fun waitFor(label: String): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 12_000
        while (SystemClock.uptimeMillis() < deadline) {
            screen().firstOrNull { it.isVisibleToUser && (it.text?.toString() == label ||
                it.contentDescription?.toString() == label) }?.let { return it }
            Thread.sleep(100)
        }
        error("Could not find $label")
    }

    private fun click(label: String) {
        var node: AccessibilityNodeInfo? = waitFor(label)
        while (node != null && !node.isClickable) node = node.parent
        check(node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) { "Could not press $label" }
        waitForIdleSync()
        Thread.sleep(350)
    }

    private fun capture(name: String) {
        val base = "web-search-$name"
        File(targetContext.filesDir, "$base.txt").writeText(screen().joinToString("\n") {
            "${it.className}\t${it.text}\t${it.contentDescription}\t${it.isClickable}"
        })
        uiAutomation.takeScreenshot()?.let { bitmap ->
            File(targetContext.filesDir, "$base.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }

    override fun onStart() {
        super.onStart()
        check(disposable && Build.HARDWARE in listOf("ranchu", "goldfish") &&
            targetContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            "Run only on a disposable debug emulator with disposableSynthetic=true"
        }
        var activity: Activity? = null
        val report = Bundle()
        try {
            val settings = SharedPrefsRelayConfigStore(targetContext)
            val config = RelayConfig(baseUrl = "https://api.openai.com", modelId = "gpt-5.4", openAiProtocol = OpenAiProtocol.RESPONSES)
            settings.saveConfig(config)
            // Simulate a 1.0 connection carrying the stale Google preference after switching providers.
            targetContext.getSharedPreferences("hydrogen_relay_config", Context.MODE_PRIVATE).edit()
                .remove("openai_web_search_enabled").putBoolean("web_search_enabled", true).apply()
            check(!settings.loadConfig().webSearchEnabled) { "Inherited Google consent" }
            SharedPrefsAppVersionStore(targetContext).recordSeen(BuildConfig.VERSION_CODE)
            val answer = "The next viewing night is Friday. Bring a red flashlight."
            val results = WebSearchResult(listOf(
                WebSource("Public observing nights", "https://sky.example/events", "sky.example", listOf(answer.indexOf('.') + 1)),
                WebSource("A guide to dark skies", "https://park.example/visit", "park.example", listOf(answer.length)),
                WebSource("Unsafe link", "javascript:invalid", "fake.example")
            ))
            val chat = Conversation("search", "Stargazing", 1L, 2L, modelId = config.modelId,
                messages = listOf(
                    ChatMessage("question", "q", MessageRole.USER, "When can we visit the observatory?", 1L),
                    ChatMessage("answer", "q", MessageRole.ASSISTANT, answer, 2L, modelId = config.modelId,
                        turnMetadata = GeminiTurnMetadata(webSearch = results),
                        requestProfile = ReplyRequestProfile.from(config.copy(webSearchEnabled = true)))
                ))
            runBlocking { FileConversationStore(File(targetContext.filesDir, "hydrogen_chats")).saveConversations(listOf(chat)) }
            declineUpdateChecks(targetContext)
            activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitForIdleSync()
            val toggle = "Web search with OpenAI"
            waitFor(toggle)
            click(toggle)
            waitFor("Allow search")
            capture("consent")
            click("Cancel")
            check(!settings.loadConfig().webSearchEnabled) { "Cancel enabled search" }
            click(toggle)
            click("Allow search")
            check(settings.loadConfig().webSearchEnabled) { "Consent did not persist" }
            waitFor("2 sources")
            capture("answer")
            click("2 sources")
            waitFor("A guide to dark skies")
            check(screen().none { it.text?.toString() == "Unsafe link" })
            capture("expanded")
            click(toggle)
            check(!settings.loadConfig().webSearchEnabled) { "Could not turn search off" }
            report.putString("stream", "ORBIT_WEB_SEARCH_PASS legacy flag, consent, cancel, opt-out, safe source list\n")
            finish(Activity.RESULT_OK, report)
        } catch (failure: Throwable) {
            runCatching { capture("failure") }
            report.putString("stream", "ORBIT_WEB_SEARCH_FAIL ${failure.stackTraceToString()}\n")
            finish(Activity.RESULT_CANCELED, report)
        } finally {
            activity?.let { runOnMainSync { it.finish() } }
        }
    }
}
