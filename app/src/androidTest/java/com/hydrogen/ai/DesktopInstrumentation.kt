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

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        disposable = arguments?.getString("disposableSynthetic") == "true"
        start()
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
            read("tasks.list")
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
                val server = pool.submit { peer.scenario() }
                stage = "open desktop"
                activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                waitForIdleSync()
                ui.click("Open conversations")
                ui.click("Settings")
                ui.click("Orbit Desktop")
                stage = "pair and verify"
                ui.waitFor("On your computer")
                ui.text(peer.input, secret = true)
                ui.click("Review code", true)
                ui.waitFor("PC fingerprint")
                ui.click("Pair this phone", true)
                ui.waitFor("Start a plan")
                val prefs = targetContext.getSharedPreferences("orbit_desktop_link", Context.MODE_PRIVATE)
                val ciphertext = requireNotNull(prefs.getString("paired", null))
                check(!ciphertext.contains("Studio PC") && !ciphertext.contains("127.0.0.1") && !ciphertext.contains(peer.input))
                val generation = vault.generation
                requireNotNull(vault.load()).use { check(it.target.fingerprint == peer.target.fingerprint) }
                stage = "start and stream"
                ui.waitFor("Tasks in your shared folders will appear here.")
                ui.text("Plan a viewing guide")
                ui.click("Create plan", true)
                ui.waitFor("Plan ready for review.", true)
                ui.click("Start Act")
                ui.click("Switch to Act")
                stage = "approve diff"
                ui.waitFor("guide.md")
                ui.click("Review step")
                ui.waitFor("diff") { it.text?.contains("+Visit on Friday evening") == true }
                ui.click("Approve step", true)
                stage = "reject with note"
                ui.waitFor("notes.md")
                ui.click("Review step")
                ui.click("Reject", true)
                ui.text("Keep this file")
                ui.click("Send rejection", true)
                stage = "explicit risk confirmation"
                ui.waitFor("Risky step")
                ui.click("Review step")
                ui.waitFor("display example")
                ui.click("Review risks", true)
                ui.waitFor("Approve this risky step?")
                ui.click("Approve risky step")
                stage = "stop"
                ui.waitFor("working state") { it.text?.contains("Working") == true }
                ui.click("Stop task")
                ui.waitFor("finished state") { it.text?.contains("Finished") == true }
                ui.click("All desktop tasks")
                ui.click("Disconnect from PC", true)
                stage = "reconnect"
                ui.click("Connect to PC", true)
                ui.waitFor("Add a viewing guide", true)
                ui.click("Disconnect from PC", true)
                server.get(4, TimeUnit.SECONDS)
                stage = "forget"
                ui.click("Forget this PC", true)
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
                val marker = "ORBIT_DESKTOP_PASS"
                File(targetContext.filesDir, "desktop-receipt.json").writeText(
                    """{"result":"$marker","peer":"synthetic-loopback","qr":"generated","ik":"paired","plan":true,"stream":true,"diff":"approved","rejection":"with-note","risk":"confirmed","stop":true,"reconnect":true,"forgotten":true,"staleSave":"blocked"}"""
                )
                result.putString("stream", marker)
            }
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            val detail = if (error is IllegalStateException && error.message?.startsWith("Could not") == true) error.message else ""
            result.putString("stream", "ORBIT_DESKTOP_FAIL $stage ${error.javaClass.simpleName} $detail")
            finish(Activity.RESULT_CANCELED, result)
        } finally {
            pool.shutdownNow()
            activity?.let { runOnMainSync { it.finish() } }
        }
    }
}
