package com.hydrogen.ai.offline

import android.app.Activity
import android.app.ActivityManager
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.SystemClock
import android.text.format.Formatter
import android.view.WindowInsets
import com.hydrogen.ai.MainActivity
import com.hydrogen.ai.R
import com.hydrogen.ai.SyntheticUi
import com.hydrogen.ai.data.AppearanceStore
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.model.ThemeMode
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.offline.ModelStore
import com.hydrogen.ai.network.OfflinePrompt
import com.hydrogen.ai.network.catalog.hubServices
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Run on an empty disposable emulator. Each phase starts in a new process, with radios off after install. */
class HubInstallInstrumentation : Instrumentation() {
    private lateinit var ui: SyntheticUi
    private lateinit var activity: Activity
    private lateinit var args: Bundle
    private val ctx get() = targetContext
    private val store get() = ModelStore(ctx.filesDir)
    private val history get() = FileConversationStore(File(ctx.filesDir, "hydrogen_chats"))
    private var step = "start"

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        args = arguments ?: Bundle()
        start()
    }

    override fun onStart() {
        val phase = args.getString("phase")
        val continuous = args.getString("continuous") == "true"
        val result = runCatching {
            ui = SyntheticUi(this, args.getString("disposableSynthetic") == "true")
            setInTouchMode(true)
            val appearance = AppearanceStore(ctx)
            appearance.save(appearance.load().copy(themeMode = ThemeMode.SYSTEM))
            val previous = hubServices
            LoopbackModelHub(ctx.cacheDir, continuous).use { server ->
                hubServices = server.services
                try {
                    val intent = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (phase == "share") intent.setAction(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, "https://hf.co/${server.repo}/blob/${server.revision}/${server.filename}")
                    if (phase == "answer" || phase == "remove") checkOffline()
                    activity = startActivitySync(intent)
                    when (phase) {
                        "share" -> share(server)
                        "paste" -> paste(server)
                        "install" -> install(server)
                        "answer" -> answer(server, continuous)
                        "remove" -> remove(server)
                        else -> error("Select an explicit phase")
                    }
                    if (phase == "answer" || phase == "remove") {
                        checkOffline()
                        check(server.requests.isEmpty())
                    }
                } finally {
                    if (::activity.isInitialized) {
                        if (step != "start") runCatching { capture("last") }
                        runOnMainSync { activity.finish() }
                    }
                    hubServices = previous
                }
            }
        }
        finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply {
            putString("result", result.exceptionOrNull()?.let { "$step: ${it.stackTraceToString()}" }
                ?: "model-$phase-passed")
        })
    }

    private fun checkOffline() {
        check(ctx.getSystemService(ConnectivityManager::class.java).activeNetwork == null) { "Disable Wi-Fi and mobile data" }
    }

    private fun tap(id: Int, scroll: Boolean = false) = ui.click(ctx.getString(id), scroll)

    private fun capture(name: String) {
        waitForIdleSync()
        // Let the system keyboard and transient handle tooltip settle before saving visual evidence.
        SystemClock.sleep(1_900)
        var top = 0
        runOnMainSync { top = activity.window.decorView.rootWindowInsets.getInsets(WindowInsets.Type.statusBars()).top }
        val frame = checkNotNull(uiAutomation.takeScreenshot())
        check(top in 1 until frame.height)
        val crop = Bitmap.createBitmap(frame, 0, top, frame.width, frame.height - top)
        File(ctx.filesDir, "hub-$name.png").outputStream().use { check(crop.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        crop.recycle()
        frame.recycle()
    }

    private fun share(server: LoopbackModelHub) {
        step = "shared link"
        ui.waitFor(ctx.getString(R.string.hub_browser_review))
        check(server.requests.isEmpty())
        capture("share")
        tap(R.string.hub_browser_review)
        ui.waitFor("F32", scroll = true)
        check(server.requests.single().startsWith("/api/models/${server.repo}/revision/${server.revision}?"))
        check(store.list().isEmpty())
    }

    private fun paste(server: LoopbackModelHub) {
        step = "paste link"
        tap(R.string.top_bar_choose_model)
        tap(R.string.hub_browser_browse)
        ui.text("https://huggingface.co/${server.repo}/resolve/${server.revision}/${server.filename}?download=true")
        ui.waitFor(ctx.getString(R.string.hub_browser_review))
        // Opening Browse may request an unfiltered page. The pasted URL must never be a search term.
        check(server.requests.all { it.startsWith("/api/models?") && it.trimEnd().endsWith("&search=") })
        setInTouchMode(true)
        tap(R.string.hub_browser_review)
        ui.waitFor("F32", scroll = true)
        check(server.requests.filterNot { it.startsWith("/api/models?") }.single()
            .startsWith("/api/models/${server.repo}/revision/${server.revision}?"))
        check(store.list().isEmpty())
    }

    private fun install(server: LoopbackModelHub) {
        check(store.available().isEmpty())
        step = "open browser"
        tap(R.string.top_bar_choose_model)
        tap(R.string.hub_browser_browse)
        step = "search"
        ui.text("Alder")
        ui.waitFor(server.repo)
        capture("search")
        // The synthetic editor requests keyboard focus. Return to touch navigation for the file rows.
        setInTouchMode(true)
        ui.click(server.repo)
        step = "choose file"
        ui.click("F32", scroll = true)
        check(server.requests.none { it.contains("/resolve/") })
        tap(R.string.hub_browser_check, scroll = true)
        step = "fit and licence"
        ui.waitFor(ctx.getString(R.string.phone_model_fit_runs_well), scroll = true)
        ui.waitFor(ctx.getString(R.string.hub_browser_licence, "mit"), scroll = true)
        capture("review")
        val size = Formatter.formatFileSize(ctx, server.bytes.size.toLong())
        ui.click(ctx.getString(R.string.hub_browser_download, size), scroll = true)
        step = "pause"
        check(server.paused.await(25, TimeUnit.SECONDS)) { "No transfer" }
        val dir = File(ctx.filesDir, ModelStore.FOLDER)
        val partial = File(dir, "download-${server.digest}/${server.digest}.part")
        runBlocking { withTimeout(8000) { while (partial.length() == 0L) delay(50) } }
        tap(R.string.hub_browser_pause)
        ui.waitFor(ctx.getString(R.string.hub_browser_paused))
        check(store.available().isEmpty() && partial.length() in 1 until server.bytes.size.toLong())
        server.release.countDown()
        capture("paused")
        step = "resume"
        tap(R.string.ui_continue)
        ui.waitFor(ctx.getString(R.string.hub_browser_ready))
        val resumed = server.requests.last().substringAfterLast(' ').substringBefore('-').toLong()
        check(resumed in 1 until server.bytes.size.toLong())
        check(server.requests.any { it.endsWith(" 0-${server.bytes.size / 4 - 1}") })
        check(server.requests.count { it.contains("/resolve/") } == 3)
        val file = checkNotNull(store.resolve(server.digest))
        val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        check(digest == server.digest && file.length() == server.bytes.size.toLong())
        check(store.available().single().let { it.sha256 == digest && it.file == server.filename && it.quant == "F32" })
        capture("verified")
        tap(R.string.ui_close)
        step = "picker refresh"
        ui.waitFor(server.filename, scroll = true)
        capture("installed")
        sendStatus(1, Bundle().apply { putString("verified", "$digest, resumed at $resumed, ${file.length()} bytes") })
    }

    private fun answer(server: LoopbackModelHub, continuous: Boolean) {
        step = "reopen picker"
        check(store.resolve(server.digest)?.isFile == true)
        tap(R.string.top_bar_choose_model)
        ui.click(server.filename, scroll = true)
        step = "offline reply"
        ui.text("Say a.")
        var keyboard = false
        runOnMainSync { keyboard = activity.window.decorView.rootWindowInsets.isVisible(WindowInsets.Type.ime()) }
        if (keyboard) {
            check(uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
            waitForIdleSync()
        }
        tap(R.string.ui_send_message)
        var stopped = ""
        if (continuous) {
            step = "first native tokens"
            runBlocking {
                withTimeout(60_000) {
                    while (ui.nodes().none { it.contentDescription?.contains("aaaa") == true || it.text?.contains("aaaa") == true }) {
                        check(history.loadConversations().none { it.messages.lastOrNull()?.status == MessageStatus.FAILED })
                        delay(60)
                    }
                }
            }
            step = "cancel reply"
            ui.waitFor("partial answer") { node ->
                node.contentDescription?.contains("aaaa") == true || node.text?.contains("aaaa") == true
            }
            tap(R.string.ui_stop_response)
            ui.waitFor(ctx.getString(R.string.ui_continue), scroll = true)
            stopped = runBlocking {
                withTimeout(10_000) {
                    var last = history.loadConversations().single().messages.last()
                    while (last.status != MessageStatus.CANCELLED) {
                        delay(100)
                        last = history.loadConversations().single().messages.last()
                    }
                    last.content
                }
            }
            check(stopped.isNotBlank())
            capture("cancelled")
            step = "continue reply"
            tap(R.string.ui_continue, scroll = true)
            // The interruption fixture emits until its output budget. Check visible progress
            // throughout the CPU run, then require the exact, de-duplicated answer on disk.
            val budget = fixtureBudget()
            check(stopped.length < budget)
            for (target in 128 until budget step 128) {
                if (target <= stopped.length) continue
                step = "continued output at $target"
                val sample = "a".repeat(target)
                runBlocking {
                    withTimeout(60_000) {
                        while (ui.nodes().none { it.text?.contains(sample) == true || it.contentDescription?.contains(sample) == true }) {
                            check(history.loadConversations().single().messages.last().status != MessageStatus.FAILED)
                            delay(200)
                        }
                    }
                }
            }
            step = "save continued reply"
        }
        val conversation = runBlocking {
            withTimeout(60_000) {
                var completed = history.loadConversations().firstOrNull { it.messages.lastOrNull()?.status == MessageStatus.COMPLETED && it.messages.size >= 2 }
                while (completed == null) {
                    delay(100)
                    val last = history.loadConversations().firstOrNull()
                    check(last?.messages?.lastOrNull()?.status != MessageStatus.FAILED) { "Local reply failed" }
                    if (last != null && last.messages.size >= 2 && last.messages.last().status == MessageStatus.COMPLETED) completed = last
                }
                completed
            }
        }
        check(conversation.route == ProviderRoute.LOCAL_OFFLINE && conversation.modelId == "gguf:${server.digest}")
        val reply = conversation.messages.last()
        check(reply.content.trim().matches(Regex("a+")) && reply.error == null)
        check(continuous || reply.content == "a")
        if (continuous) {
            check(reply.content.startsWith(stopped) && reply.content.length > stopped.length)
            check(reply.content == "a".repeat(fixtureBudget()))
            sendStatus(1, Bundle().apply { putString("continued", "${stopped.length} to ${reply.content.length}") })
        }
        check(reply.spend.isNotEmpty() && reply.spend.all { it.service == "Offline" && it.estimatedNanoUsd == 0L })
        capture(if (continuous) "continued" else "answer")
    }

    private fun fixtureBudget(): Int {
        val memory = ActivityManager.MemoryInfo()
        ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        return OfflinePrompt.context(memory.totalMem) / 4
    }

    private fun remove(server: LoopbackModelHub) {
        step = "reopen saved answer"
        val saved = runBlocking { history.loadConversations().single() }
        check(saved.messages.last().status == MessageStatus.COMPLETED)
        val weights = checkNotNull(store.resolve(server.digest))
        ui.waitFor("restored model") { it.text?.toString() == server.filename || it.contentDescription?.toString() == server.filename }
        capture("reopened")
        ui.click(server.filename)
        step = "confirm removal"
        val remove = ctx.getString(R.string.offline_remove_title, server.filename)
        ui.click(remove, scroll = true)
        tap(R.string.saved_prompts_cancel)
        check(weights.isFile && store.available().single().sha256 == server.digest)
        ui.click(remove, scroll = true)
        capture("confirm")
        tap(R.string.offline_remove_confirm)
        runBlocking { withTimeout(10_000) { while (store.list().isNotEmpty()) delay(50) } }
        check(!weights.exists() && store.resolve(server.digest) == null)
        check(runBlocking { history.loadConversations().single().messages } == saved.messages)
        ui.waitFor("updated picker") { it.text?.toString() == ctx.getString(R.string.switcher_title) }
        check(ui.nodes().none { it.contentDescription?.toString() == remove })
        capture("removed")
    }
}
