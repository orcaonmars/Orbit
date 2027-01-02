package com.hydrogen.ai

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.hydrogen.ai.data.FileChatDraftStore
import com.hydrogen.ai.data.StoredChatDraft
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.SharedPrefsRelayConfigStore
import com.hydrogen.ai.model.*
import java.io.File
import kotlinx.coroutines.runBlocking

/** Rendered accessibility regression, only for an explicitly designated disposable debug emulator.
 * The owning harness clears this package before every run and discards the no-snapshot emulator afterward.
 * Synthetic seeds intentionally survive this runner so that harness can test a real process restart.
 */
class ReleaseUiInstrumentation : Instrumentation() {
    private var disposable = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        disposable = arguments?.getString("disposableSynthetic") == "true"
        start()
    }
    private fun nodes(root: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> {
        if (root == null) return emptyList()
        val list = mutableListOf(root)
        for (index in 0 until root.childCount) list += nodes(root.getChild(index))
        return list
    }
    override fun onStart() {
        super.onStart()
        val report = Bundle()
        var activity: Activity? = null
        var originalAutomationFlags: Int? = null
        fun captureNodes() {
            File(targetContext.filesDir, "release-ui-nodes.txt").writeText(nodes(uiAutomation.rootInActiveWindow).joinToString("\n") {
                "${it.className}\tvisible=${it.isVisibleToUser}\tfocused=${it.isAccessibilityFocused}\t${it.text}\t${it.contentDescription}"
            })
            uiAutomation.takeScreenshot()?.let { screenshot ->
                File(targetContext.filesDir, "release-ui.png").outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
                screenshot.recycle()
            }
        }
        try {
            check(disposable && Build.HARDWARE in listOf("ranchu", "goldfish") &&
                targetContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                "This test requires disposableSynthetic=true on a disposable debug emulator"
            }
            // Compose requires real touch exploration for accessibility focus. Request it through this
            // test automation service's public capability; never force Compose's test-only focus override.
            val service = uiAutomation.serviceInfo
            check(service.capabilities and android.accessibilityservice.AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_TOUCH_EXPLORATION != 0) {
                "Automation service cannot request touch exploration"
            }
            originalAutomationFlags = service.flags
            service.flags = service.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE
            uiAutomation.serviceInfo = service
            val manager = targetContext.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
            for (attempt in 0 until 30) { if (manager.isTouchExplorationEnabled) break; Thread.sleep(50) }
            check(manager.isEnabled && manager.isTouchExplorationEnabled) { "Touch exploration did not become available to the test service" }
            val config = RelayConfig(baseUrl = "http://127.0.0.1:1", modelId = "synthetic-ui-only")
            SharedPrefsRelayConfigStore(targetContext).saveConfig(config)
            val body = "SYNTHETIC_LONG_START " + "The entire reply must remain accessible. ".repeat(60) + " SYNTHETIC_LONG_END"
            check(body.length > MessageA11y.MAX_BODY_CHARS * 4) { "Fixture must exceed the historical cutoff" }
            val draftText = "SYNTHETIC_SEEDED_DRAFT\nPreserve whitespace.  "
            val chat = Conversation("release-ui", "Synthetic accessibility", 1L, 2L, modelId = config.modelId,
                messages = listOf(ChatMessage("q", "q", MessageRole.USER, "Synthetic accessibility question", 1L),
                    ChatMessage("a", "a", MessageRole.ASSISTANT, body, 2L)))
            runBlocking { FileConversationStore(File(targetContext.filesDir, "hydrogen_chats")).saveConversations(listOf(chat)) }
            val draftImage = File(targetContext.filesDir, "hydrogen_attachments/release-draft.png").apply {
                check(parentFile!!.isDirectory || parentFile!!.mkdirs())
                val bitmap = Bitmap.createBitmap(96, 64, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(android.graphics.Color.rgb(20, 100, 180))
                    outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                } finally { bitmap.recycle() }
            }
            runBlocking {
                FileChatDraftStore(targetContext.filesDir).save(mapOf(chat.id to StoredChatDraft(draftText, listOf(
                    AttachmentManifestItem("release-draft-image", draftImage.name, "image/png", draftImage.length(), draftImage.toURI().toString())
                ))))
            }
            declineUpdateChecks(targetContext)
            activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitForIdleSync()
            // Fresh seeded history triggers the real upgrade sheet. Dismiss it through its accessible button.
            for (attempt in 0 until 40) {
                val startChatting = nodes(uiAutomation.rootInActiveWindow).firstOrNull { it.text?.toString() == "Start chatting" }
                if (startChatting != null) {
                    var button = startChatting
                    while (button != null && !button.isClickable) button = button.parent
                    check(button?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) { "Could not dismiss update sheet" }
                    waitForIdleSync()
                    Thread.sleep(300)
                    break
                }
                Thread.sleep(100)
            }
            var label: String? = null
            for (attempt in 0 until 40) {
                val found = nodes(uiAutomation.rootInActiveWindow).firstOrNull { node ->
                    node.contentDescription?.toString()?.contains("SYNTHETIC_LONG_START") == true
                }
                if (found != null) {
                    captureNodes()
                    check(found.isVisibleToUser) { "Assistant reply node is not visible" }
                    check(found.contentDescription.toString().startsWith("Pagoda,")) { "Matched node is not the assistant semantic label" }
                    val focused = found.isAccessibilityFocused || found.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
                    File(targetContext.filesDir, "release-ui-focus.txt").writeText(
                        "touchExploration=${manager.isTouchExplorationEnabled}\nenabled=${manager.isEnabled}\ncapabilities=${service.capabilities}\nserviceFlags=${service.flags}\nassistantVisible=${found.isVisibleToUser}\naccessibilityFocus=$focused\n")
                    check(focused) { "Assistant node cannot receive accessibility focus" }
                    label = found.contentDescription.toString(); break
                }
                if (label == null) Thread.sleep(100)
            }
            val root = uiAutomation.rootInActiveWindow
            captureNodes()
            // On a tablet the chat list's search field stays visible beside the composer.
            val labelMessage = targetContext.getString(R.string.ui_message)
            val composer = nodes(root).single { field ->
                field.className?.toString() == "android.widget.EditText" && field.isVisibleToUser &&
                    nodes(field).any { it.contentDescription?.toString() == labelMessage }
            }
            check(composer.text?.toString() == draftText) {
                "Seeded draft whitespace/newline did not reach the actual composer EditText"
            }
            check(nodes(root).any { it.contentDescription?.toString() == "Remove release-draft.png" }) {
                "A saved staged image was not restored to the real composer"
            }
            check(label != null) { "Completed assistant accessibility node was not exposed" }
            check(label.contains("SYNTHETIC_LONG_END")) {
                "Completed assistant accessibility label truncates the reply: labelChars=${label.length}, bodyChars=${body.length}"
            }
            // A real Android keyboard can send Tab as a character to a multiline text field.
            val ui = SyntheticUi(this, disposable)
            check(composer.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            ui.waitFor("focused draft") { it.isEditable && it.isFocused && it.text?.toString() == draftText }
            sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            waitForIdleSync()
            val field = ui.waitFor("composer after Tab") { node ->
                node.isEditable && nodes(node).any { it.contentDescription?.toString() == labelMessage }
            }
            check(field.text?.toString() == draftText) { "Tab changed the restored draft" }
            val addPhotos = targetContext.getString(R.string.ui_add_photos_and_files)
            ui.waitFor("keyboard focus on attachments") { node ->
                node.isFocused && nodes(node).any { it.contentDescription?.toString() == addPhotos }
            }
            report.putString("stream", "ORBIT_RELEASE_UI_PASS: visible assistant focus and exact seeded draft; full long reply accessible; bodyChars=${body.length}")
            finish(Activity.RESULT_OK, report)
        } catch (failure: Throwable) {
            report.putString("stream", "ORBIT_RELEASE_UI_FAIL: ${failure.message}\n${failure.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, report)
        } finally {
            activity?.let { runOnMainSync { it.finish() } }
            originalAutomationFlags?.let { flags -> val service = uiAutomation.serviceInfo; service.flags = flags; uiAutomation.serviceInfo = service }
        }
    }
}
