package com.hydrogen.ai

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.hydrogen.ai.data.SharedPrefsAppVersionStore
import com.hydrogen.ai.desktop.DeskEndpoint
import com.hydrogen.ai.desktop.DeskTestPeer
import com.hydrogen.ai.desktop.DeskVault
import com.hydrogen.ai.desktop.DesktopEntry
import com.hydrogen.ai.desktop.TEST_STEP
import com.hydrogen.ai.desktop.TEST_SUMMARY
import com.hydrogen.ai.desktop.TEST_TASK
import com.hydrogen.ai.desktop.flag
import com.hydrogen.ai.desktop.readDeskQr
import com.hydrogen.ai.desktop.string
import java.io.File
import java.security.KeyStore
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Real Compose, TCP, IK and Android Keystore. The desktop and every task are synthetic, on loopback only. */
class DesktopInstrumentation : Instrumentation() {
    private var disposable = false
    private var capture = false
    private var busy = false
    @Volatile private var sample = false
    @Volatile private var complete = false
    private fun captureDraws(): Thread? {
        if (!capture || !disposable || android.os.Build.VERSION.SDK_INT < 29) return null
        val dir = File(targetContext.cacheDir, "desktop-scenario").apply { mkdirs() }
        return kotlin.concurrent.thread(name="synthetic-draws") {
            val began = android.os.SystemClock.elapsedRealtime()
            java.io.DataOutputStream(File(dir, "motion.bin").outputStream().buffered()).use { output ->
                while (!complete) {
                    if (!sample) { Thread.sleep(20); continue }
                    var image: Bitmap? = null
                    runOnMainSync {
                        if (!sample) return@runOnMainSync
                        val root = android.view.inspector.WindowInspector.getGlobalWindowViews()
                            .lastOrNull { it.isShown && it.hasWindowFocus() && it.width > 0 && it.height > 0 }
                            ?: return@runOnMainSync
                        val scale = 0.5f
                        image = Bitmap.createBitmap((root.width * scale).toInt(), (root.height * scale).toInt(), Bitmap.Config.ARGB_8888).also {
                            root.draw(android.graphics.Canvas(it).apply { scale(scale, scale) })
                        }
                    }
                    image?.let {
                        val bytes = java.io.ByteArrayOutputStream()
                        it.compress(Bitmap.CompressFormat.JPEG, 84, bytes)
                        it.recycle()
                        output.writeInt((android.os.SystemClock.elapsedRealtime()-began).toInt())
                        output.writeInt(bytes.size())
                        bytes.writeTo(output)
                    }
                    Thread.sleep(46)
                }
            }
        }
    }

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        disposable = arguments?.getString("disposableSynthetic") == "true"
        capture = arguments?.getString("screens") == "true"
        busy = arguments?.getString("busy") == "true"
        start()
    }

    // Only the isolated emulator scenario can capture its own synthetic views. The actual dialog stays secure.
    private fun screen(name: String) {
        if (!capture || !disposable || android.os.Build.VERSION.SDK_INT < 29) return
        waitForIdleSync()
        Thread.sleep(350)
        var bitmap: Bitmap? = null
        runOnMainSync {
            val root = android.view.inspector.WindowInspector.getGlobalWindowViews()
                .lastOrNull { it.isShown && it.hasWindowFocus() && it.width > 0 && it.height > 0 }
                ?: return@runOnMainSync
            bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also {
                root.draw(android.graphics.Canvas(it))
            }
        }
        bitmap?.let {
            val dir = File(targetContext.cacheDir, "desktop-scenario").apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { output -> it.compress(Bitmap.CompressFormat.PNG, 100, output) }
            it.recycle()
        }
    }

    private fun checkQr(input: String) {
        val matrix = QRCodeWriter().encode(input, BarcodeFormat.QR_CODE, 720, 720)
        val bitmap = Bitmap.createBitmap(720, 720, Bitmap.Config.ARGB_8888)
        try {
            val pixels = IntArray(720 * 720) { if (matrix[it % 720, it / 720]) Color.BLACK else Color.WHITE }
            bitmap.setPixels(pixels, 0, 720, 0, 0, 720, 720)
            check(readDeskQr(bitmap) == input)
        } finally { bitmap.recycle() }
    }

    private fun DeskEndpoint.snapshot(status: String, seq: Int) {
        read("task.get")
        val step = when (status) {
            "review" -> TEST_STEP
            "reject" -> TEST_STEP.replace("s1", "s2").replace("guide.md", "notes.md")
            "risk" -> """{"id":"s3","kind":"run_command","status":"pending","title":"Example only","command":"display example","risks":["Simulated risk for this test"]}"""
            else -> ""
        }
        val state = if (step.isNotEmpty()) "waiting" else status
        val summary = TEST_SUMMARY.replace("\"plan\"", "\"act\"").replace("\"idle\"", "\"$state\"")
            .replace("\"pending\":0", "\"pending\":" + if (step.isEmpty()) "0" else "1")
        reply("""{"task":{$summary,"messages":[],"steps":[$step],"planReady":false},"seq":$seq}""")
    }

    private fun DeskTestPeer.scenario() {
        accept {
            answerHeartbeats = true
            read("tasks.list")
            reply("[]")
            fun fleet(status: String) {
                read("fleet.list")
                val other = if (busy) (1..49).joinToString("") { i ->
                    """,{"id":"job$i","title":"Guide section $i","status":"done","turns":2,"maxTurns":12,"healthNote":"Ready"}"""
                } else ""
                idleFleet = """[{"id":"job","title":"Check the viewing guide","status":"$status","turns":2,"maxTurns":12,"healthNote":"On track"}$other]"""
                reply(checkNotNull(idleFleet))
            }
            fleet("running")
            for ((action, status) in listOf("pause" to "paused", "resume" to "running", "stop" to "stopped")) {
                val control = read("fleet.control")
                check(control.string("task") == "job" && control.string("action") == action)
                reply()
                fleet(status)
            }
            read("tasks.list")
            idleFleet = null
            reply("[]")
            val start = read("task.start")
            check(start.string("prompt") == "Plan a viewing guide" && start.string("folder") == "f1")
            reply("""{"task":{$TEST_SUMMARY},"seq":0}""")
            read("task.get")
            reply(TEST_TASK)
            send("""{"type":"event","task":"t1","seq":6,"event":"text","message":"m2","delta":"Plan ready for review."}""")
            read("task.act")
            reply()
            snapshot("review", 7)
            snapshot("review", 7)
            val approved = read("step.decide")
            check(approved.string("step") == "s1" && approved.flag("approve") && "confirmRisk" !in approved)
            reply()
            snapshot("reject", 8)
            snapshot("reject", 8)
            val rejected = read("step.decide")
            check(rejected.string("step") == "s2" && !rejected.flag("approve") && rejected.string("note") == "Keep this file")
            reply()
            snapshot("risk", 9)
            snapshot("risk", 9)
            val risk = read("step.decide")
            check(risk.string("step") == "s3" && risk.flag("approve") && risk.flag("confirmRisk"))
            reply()
            snapshot("working", 10)
            check(read("task.stop").string("task") == "t1")
            reply()
            snapshot("finished", 11)
            read("task.unsubscribe")
            reply()
            read("tasks.list")
            reply("[{$TEST_SUMMARY}]")
            expectClose()
        }
        accept(pairing = false) {
            read("tasks.list")
            reply("[{$TEST_SUMMARY}]")
            expectClose()
        }
    }

    override fun onStart() {
        super.onStart()
        val ui = SyntheticUi(this, disposable)
        val recorder = captureDraws()
        val result = Bundle()
        val pool = Executors.newSingleThreadExecutor()
        var activity: Activity? = null
        var stage = "QR reader"
        try {
            SharedPrefsAppVersionStore(targetContext).recordSeen(BuildConfig.VERSION_CODE)
            val vault = DeskVault(targetContext)
            check(vault.load() == null)
            DeskTestPeer().use { peer ->
                checkQr(peer.input)
                stage = "open desktop"
                declineUpdateChecks(targetContext)
                activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                waitForIdleSync()
                sample = true
                val menu = targetContext.getString(R.string.ui_open_conversations)
                val profile = targetContext.getString(R.string.studio_profile_and_settings)
                val entry = ui.waitFor("chat list") {
                    it.contentDescription?.toString() == menu || it.text?.toString() == profile
                }
                val compact = entry.contentDescription?.toString() == menu
                if (compact) ui.click(menu)
                ui.click(profile)
                ui.click("Pagoda Desktop")
                stage = "pair and verify"
                ui.waitFor("On your computer")
                screen("pair")
                sample = false
                ui.text(peer.input, secret = true)
                ui.click("Review code", true)
                ui.waitFor("PC fingerprint")
                sample = true
                screen("verify-pc")
                val last = peer.target.fingerprint.takeLast(4)
                ui.text(if (last == "0000") "FFFF" else "0000")
                ui.waitFor(targetContext.getString(R.string.ui_those_characters_don_t_match_check_the_code_on), true)
                screen("mismatch")
                ui.text(last)
                // Start the peer's accept timeout only once the UI is ready to connect.
                val server = pool.submit { peer.scenario() }
                val expectPrompt = android.os.Build.VERSION.SDK_INT >= 33 &&
                    targetContext.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                if (expectPrompt) {
                    uiAutomation.serviceInfo = uiAutomation.serviceInfo.apply {
                        flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                    }
                }
                ui.click("Pair this phone", true)
                if (expectPrompt) {
                    // The task list can draw before the system dialog. Decline on this fresh install.
                    val consent = ui.waitFor("notification choice") {
                        it.viewIdResourceName?.endsWith(":id/permission_deny_button") == true
                    }
                    check(consent.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
                }
                ui.waitFor("Start a plan")
                val prefs = targetContext.getSharedPreferences("orbit_desktop_link", Context.MODE_PRIVATE)
                val ciphertext = requireNotNull(prefs.getString("paired", null))
                check(!ciphertext.contains("Studio PC") && !ciphertext.contains("127.0.0.1") && !ciphertext.contains(peer.input))
                val generation = vault.generation
                requireNotNull(vault.load()).use { check(it.target.fingerprint == peer.target.fingerprint) }
                stage = "fleet"
                screen("projects")
                ui.click("Fleet")
                fun control(label: String) = targetContext.getString(R.string.ui__13326ca, label, "Check the viewing guide")
                ui.waitFor(control("Pause"), true)
                ui.waitFor("New task", scrollBack = true)
                screen("fleet")
                if (busy) {
                    repeat(7) { i ->
                        uiAutomation.executeShellCommand(if (i < 3) "input swipe 360 1180 360 480 450" else "input swipe 360 500 360 1210 295").close()
                        Thread.sleep(650)
                    }
                    ui.waitFor("New task", scrollBack = true)
                    ui.waitFor(control("Pause"), true)
                }
                ui.click("New task", scrollBack = true)
                ui.waitFor("Cancel")
                screen("new-task")
                ui.click("Cancel")
                ui.click(control("Pause"), true)
                ui.waitFor(control("Resume"), true)
                screen("paused")
                ui.click(control("Resume"))
                ui.waitFor(control("Pause"), true)
                ui.click(control("Stop"))
                ui.waitFor("stopped") { it.text?.contains("Stopped") == true }
                screen("stopped")
                ui.click("Projects", scrollBack = true)
                ui.waitFor("Start a plan")
                stage = "start and stream"
                ui.waitFor(targetContext.getString(R.string.ui_tasks_in_shared_folders_will_appear_here_after_you), true)
                ui.text("Plan a viewing guide")
                screen("plan-input")
                ui.click("Create plan", true)
                ui.waitFor("Plan ready for review.", true)
                screen("plan")
                ui.click("Review plan", scrollBack = true)
                screen("plan-review")
                ui.click("Switch to Act")
                stage = "approve diff"
                ui.waitFor("guide.md")
                screen("edit-ready")
                ui.click("Review step", true)
                ui.waitFor("diff") { it.text?.contains("+Visit on Friday evening") == true }
                screen("diff")
                ui.click("Edit once", true)
                stage = "reject with note"
                ui.waitFor("notes.md")
                ui.click("Review step", true)
                ui.click("Don't edit", true)
                ui.text("Keep this file")
                screen("reject")
                ui.click("Don't edit", true)
                stage = "explicit risk confirmation"
                ui.waitFor("Run this command?")
                ui.click("Review step", true)
                ui.waitFor("display example")
                screen("risk-review")
                ui.click("Run once", true)
                ui.waitFor("Cancel")
                screen("risk")
                ui.click("Run once")
                stage = "stop"
                ui.waitFor("working state") {
                    it.contentDescription?.toString()?.endsWith(targetContext.getString(R.string.ui_running_on_your_pc_865c00f)) == true
                }
                ui.waitFor("Running on your PC")
                screen("working")
                ui.click("Stop task", scrollBack = true)
                ui.waitFor("finished state") {
                    it.contentDescription?.toString()?.endsWith(targetContext.getString(R.string.ui_finished)) == true
                }
                ui.waitFor("The task finished without a message. Check the shared folder on your PC or send a follow-up.")
                screen("finished")
                if (compact) ui.click("All desktop tasks")
                else ui.click("Start a plan")
                ui.click("Disconnect from PC", true)
                stage = "reconnect"
                screen("reconnect")
                ui.click("Connect to PC", true)
                ui.waitFor("Add a viewing guide", true)
                ui.click("Disconnect from PC", true)
                server.get(4, TimeUnit.SECONDS)
                stage = "forget"
                ui.click("Forget this PC", true)
                screen("forget")
                ui.click("Forget PC")
                ui.waitFor("On your computer")
                check(vault.generation != generation && vault.load() == null && !prefs.contains("paired"))
                check(!KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.containsAlias("orbit.desktop.ik.v1"))
                stage = "privacy cleanup"
                val stale = vault.generation
                com.hydrogen.ai.desktop.DeskPair(peer.target, com.hydrogen.ai.desktop.DeskIdentity.create()).use {
                    vault.save(it, stale)
                    DesktopEntry.forget(targetContext)
                    check(runCatching { vault.save(it, stale) }.isFailure)
                    check(vault.load() == null)
                }
                complete = true
                recorder?.join(3500)
                val marker = "ORBIT_DESKTOP_PASS"
                File(targetContext.filesDir, "desktop-receipt.json").writeText(
                    """{"result":"$marker","peer":"synthetic-loopback","qr":"generated","ik":"paired","fleet":true,"fingerprint":true,"plan":true,"stream":true,"diff":"approved","rejection":"with-note","risk":"confirmed","stop":true,"reconnect":true,"forgotten":true,"staleSave":"blocked"}"""
                )
                result.putString("stream", marker)
            }
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            val detail = if (error is IllegalStateException && error.message?.startsWith("Could not") == true) error.message else ""
            result.putString("stream", "ORBIT_DESKTOP_FAIL $stage ${error.javaClass.simpleName} $detail")
            finish(Activity.RESULT_CANCELED, result)
        } finally {
            complete = true
            pool.shutdownNow()
            activity?.let { runOnMainSync { it.finish() } }
        }
    }
}
