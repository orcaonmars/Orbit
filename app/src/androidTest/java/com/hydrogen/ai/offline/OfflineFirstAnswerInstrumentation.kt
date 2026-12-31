package com.hydrogen.ai.offline

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import com.hydrogen.ai.MainActivity
import com.hydrogen.ai.R
import com.hydrogen.ai.SyntheticUi
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.SharedPrefsRelayConfigStore
import com.hydrogen.ai.model.MessageA11y
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.offline.InstalledModel
import com.hydrogen.ai.model.offline.ModelStore
import com.hydrogen.ai.network.PhoneEngineConnection
import com.hydrogen.ai.ui.SpokenMessageWords
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Fresh, offline debug install. Model acquisition ends at the same verified-file/index boundary as an importer. */
class OfflineFirstAnswerInstrumentation : Instrumentation() {
    private var disposable = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        disposable = arguments?.getString("disposableSynthetic") == "true"
        start()
    }

    private fun capture(activity: Activity, name: String) {
        var top = 0
        runOnMainSync { top = activity.window.decorView.rootWindowInsets.getInsets(WindowInsets.Type.statusBars()).top }
        val frame = checkNotNull(uiAutomation.takeScreenshot())
        val cropped = Bitmap.createBitmap(frame, 0, top, frame.width, frame.height - top)
        File(targetContext.filesDir, name).outputStream().use { check(cropped.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        if (cropped !== frame) cropped.recycle()
        frame.recycle()
    }

    override fun onStart() {
        val result = runCatching {
            val ui = SyntheticUi(this, disposable)
            val ctx = targetContext
            check(!SharedPrefsRelayConfigStore(ctx).loadConfig().isConfigured)
            val store = ModelStore(ctx.filesDir)
            check(store.available().isEmpty())
            var activity = startActivitySync(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                val choose = ctx.getString(R.string.top_bar_choose_model)
                ui.click(choose)
                ui.waitFor(ctx.getString(R.string.switcher_title))
                capture(activity, "offline-picker-before.png")
                check(uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
                ui.waitFor(choose)
                val file = File.createTempFile("first-answer-", ".gguf", ctx.cacheDir)
                val label = "tiny-first-answer.gguf"
                TinyPhoneWeights.writeFirstAnswer(file)
                val hash = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
                val dir = File(ctx.filesDir, ModelStore.FOLDER).also { check(it.isDirectory || it.mkdir()) }
                val installed = file.copyTo(File(dir, "$hash.gguf"))
                check(file.delete())
                store.put(InstalledModel("", label, hash, installed.length(), "Test fixture", "F32", 5_000))
                ui.click(choose)
                val ratings = PhonePickerRatingJourney(ui, ctx.resources, label)
                ratings.beforeFirstAnswer(leaveSettings = {
                    check(uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
                    ui.waitFor(choose)
                    check(!SharedPrefsRelayConfigStore(ctx).loadConfig().isConfigured)
                }, captureSettings = { capture(activity, "offline-picker-settings.png") })
                var row: AccessibilityNodeInfo? = ui.waitFor(label, scroll = true) {
                    it.text?.toString()?.lineSequence()?.any { part -> part == label } == true
                }
                capture(activity, "offline-picker-after.png")
                while (row != null && !row.isClickable) row = row.parent
                check(row?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
                val question = "Say a."
                ui.text(question)
                ui.click(ctx.getString(R.string.ui_send_message))
                var progress = "no persisted turns"
                val persisted = runBlocking {
                    kotlinx.coroutines.withTimeoutOrNull(60_000) {
                        val history = FileConversationStore(File(ctx.filesDir, "hydrogen_chats"))
                        suspend fun completed() = history.loadConversations().firstNotNullOfOrNull { chat ->
                            val last = chat.messages.lastOrNull()
                            progress = "turns=${chat.messages.size}, role=${last?.role}, status=${last?.status}, chars=${last?.content?.length ?: 0}"
                            if (last?.role != MessageRole.ASSISTANT) return@firstNotNullOfOrNull null
                            check(last.status != MessageStatus.FAILED && last.status != MessageStatus.CANCELLED) {
                                "Offline reply stopped: ${last.status}/${last.error?.category}; no prompt or reply logged"
                            }
                            chat.takeIf { last.status == MessageStatus.COMPLETED }
                        }
                        var found = completed()
                        while (found == null) { delay(150); found = completed() }
                        checkNotNull(found)
                    } ?: error("No completed offline answer within 60 seconds: $progress")
                }
                check(persisted.route == ProviderRoute.LOCAL_OFFLINE && persisted.modelId == "gguf:$hash")
                check(persisted.messages.map { it.role } == listOf(MessageRole.USER, MessageRole.ASSISTANT))
                check(persisted.messages.first().content == question)
                val answer = persisted.messages.last()
                check(answer.modelId == "gguf:$hash" && answer.content.trim().matches(Regex("a+")))
                check(answer.content == "a") { "The finite model must finish after its first token" }
                check(answer.error == null && answer.spend.single().service == "Offline" &&
                    answer.spend.single().estimatedNanoUsd == 0L)
                // Check the finite fixture's real greedy transitions after (never before) the cold UI answer.
                runBlocking {
                    withTimeout(15_000) {
                        PhoneEngineConnection(ctx.applicationContext).use { engine ->
                            engine.connect()
                            engine.load(installed.absolutePath, 512)
                            suspend fun next(prompt: String): String {
                                val emitted = StringBuilder()
                                engine.generate(prompt, 8) { emitted.append(it) }
                                return emitted.toString()
                            }
                            check(next("hello") == "a") { "Expected a followed by end of text" }
                            check(next("a").isEmpty()) { "Expected immediate end of text after a" }
                        }
                    }
                }
                // Reopen the real activity, then remove this file using its confirmed picker action.
                runOnMainSync { activity.finish() }
                waitForIdleSync()
                val reopeningAt = System.currentTimeMillis()
                activity = startActivitySync(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                // TalkBack exposes the full spoken bubble on a semantics node, not necessarily the action node.
                val words = SpokenMessageWords(activity.resources)
                val restoredUser = persisted.messages.first()
                try {
                    ui.waitFor("restored user message") { node ->
                        listOf(reopeningAt, System.currentTimeMillis()).any { at ->
                            node.contentDescription?.toString() == MessageA11y.label(
                                MessageRole.USER, question, restoredUser.createdAtEpochMs, at,
                                restoredUser.attachments.size, maxBodyChars = Int.MAX_VALUE, words = words,
                            )
                        }
                    }
                } catch (missing: IllegalStateException) {
                    // Disposable fixtures only: expose known UI resource names and shape, never arbitrary UI text.
                    val snapshot = runCatching {
                        val resources = activity.resources
                        val names = R.string::class.java.fields.filter { it.type == Integer.TYPE }.associate { field ->
                            resources.getString(field.getInt(null)) to field.name
                        }
                        fun word(value: CharSequence?): String {
                            val raw = value?.toString().orEmpty()
                            return when {
                                raw.isEmpty() -> "-"
                                raw == question -> "exact-question"
                                question in raw -> "with-question(len=${raw.length})"
                                raw == label -> "exact-fixture-name"
                                label in raw -> "with-fixture-name(len=${raw.length})"
                                else -> names[raw] ?: "other(len=${raw.length})"
                            }
                        }
                        val all = ui.nodes()
                        val visible = all.filter { it.isVisibleToUser }.mapNotNull { node ->
                            val body = word(node.text); val description = word(node.contentDescription)
                            if (body == "-" && description == "-") null else
                                "${node.className?.toString()?.substringAfterLast('.')}/click=${node.isClickable}/t=$body/d=$description"
                        }.take(45)
                        val history = runBlocking {
                            FileConversationStore(File(ctx.filesDir, "hydrogen_chats")).loadConversations()
                        }
                        val same = history.firstOrNull { it.id == persisted.id }
                        "window=${uiAutomation.rootInActiveWindow?.packageName} focus=${activity.hasWindowFocus()} " +
                            "chats=${history.size} matchingHistory=${same?.messages == persisted.messages} " +
                            "fixturePresent=${store.resolve(hash)?.isFile == true} nodes=${all.size} visible=$visible"
                    }.getOrElse { "diagnostic unavailable: ${it.javaClass.simpleName}" }
                    throw IllegalStateException("Restored question not found: $snapshot", missing)
                }
                ui.click(label)
                check(ModelStore(ctx.filesDir).list().single { it.sha256 == hash }.measuredWordsPerSecond?.let {
                    it.isFinite() && it > 0
                } == true) { "The completed native answer did not save a measured word rate" }
                val conversations = FileConversationStore(File(ctx.filesDir, "hydrogen_chats"))
                val beforeBenchmark = runBlocking { conversations.loadConversations().associate { it.id to it.messages } }
                ratings.afterReopening(
                    readRate = { store.list().single { it.sha256 == hash }.measuredWordsPerSecond },
                    seedAndReopen = { sentinel ->
                        check(store.recordWordsPerSecond(hash, sentinel))
                        check(uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
                        // Observe the restored chat before reopening, not a stale model row in the closing sheet.
                        ui.waitFor("restored message after closing the picker") { node ->
                            listOf(reopeningAt, System.currentTimeMillis()).any { at ->
                                node.contentDescription?.toString() == MessageA11y.label(
                                    MessageRole.USER, question, restoredUser.createdAtEpochMs, at,
                                    restoredUser.attachments.size, maxBodyChars = Int.MAX_VALUE, words = words,
                                )
                            }
                        }
                        ui.click(label)
                    },
                    onMeasured = { capture(activity, "offline-picker-measured.png") },
                    onRecommended = { capture(activity, "offline-picker-recommended.png") },
                )
                check(runBlocking { conversations.loadConversations().associate { it.id to it.messages } } == beforeBenchmark) {
                    "Testing speed must not create a chat or change its messages"
                }
                val remove = ctx.getString(R.string.offline_remove_title, label)
                ui.click(remove, scroll = true)
                val receipts = ctx.getSharedPreferences("orbit_phone_load", android.content.Context.MODE_PRIVATE)
                val otherDigest = "b7".repeat(32)
                check(receipts.edit().putInt(hash, 2048).putInt(otherDigest, 1024).commit())
                ui.click(ctx.getString(R.string.saved_prompts_cancel))
                check(ModelStore(ctx.filesDir).resolve(hash)?.isFile == true)
                check(receipts.getInt(hash, 0) == 2048)
                ui.click(remove, scroll = true)
                ui.click(ctx.getString(R.string.offline_remove_confirm))
                runBlocking {
                    withTimeout(10_000) {
                        while (ModelStore(ctx.filesDir).list().any { it.sha256 == hash }) delay(50)
                    }
                }
                check(ModelStore(ctx.filesDir).resolve(hash) == null && !installed.exists())
                check(!receipts.contains(hash) && receipts.getInt(otherDigest, 0) == 1024)
                val retained = runBlocking { FileConversationStore(File(ctx.filesDir, "hydrogen_chats")).loadConversations() }.single { it.id == persisted.id }
                check(retained.messages == persisted.messages && retained.preferredConnection == persisted.preferredConnection)
                check(SharedPrefsRelayConfigStore(ctx).loadConfig().route == ProviderRoute.LOCAL_OFFLINE)
            } finally { runOnMainSync { activity.finish() } }
        }
        finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply { putString("result", result.exceptionOrNull()?.stackTraceToString() ?: "offline-first-answer-passed") })
    }
}
