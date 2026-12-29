package com.hydrogen.ai.offline

import android.app.Activity
import android.app.ActivityManager
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.os.Process
import com.hydrogen.ai.MainActivity
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.OnDeviceBackend
import java.security.MessageDigest
import com.hydrogen.ai.network.PhoneEngineConnection
import com.hydrogen.ai.network.PhoneFailure
import com.hydrogen.ai.network.PhoneIssue
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Exercise the real CPU runtime, service death and the surviving Activity on a disposable emulator only. */
class PhoneEngineInstrumentation : Instrumentation() {
    private var disposable = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        disposable = arguments?.getString("disposableSynthetic") == "true"
        start()
    }
    override fun onStart() {
        val result = runCatching {
            val ctx = targetContext
            check(disposable && ctx.packageName == "io.github.orcaonmars.orbit.debug")
            check(ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 &&
                (Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish"))
            val pid = Process.myPid()
            val activity = startActivitySync(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            val file = File.createTempFile("tiny-engine-", ".gguf", ctx.filesDir)
            try {
                TinyPhoneWeights.write(file)
                runBlocking {
                    withTimeout(90_000) {
                        // Start via the same backend selected by the Activity, not just the native interface.
                        val hash = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
                        val models = File(ctx.filesDir, "orbit_models").also { it.mkdirs() }
                        val installed = File(models, "$hash.gguf")
                        check(installed.createNewFile())
                        try {
                            file.copyTo(installed, overwrite = true)
                            val config = RelayConfig(route = ProviderRoute.LOCAL_OFFLINE, modelId = "gguf:$hash")
                            val question = ChatMessage("q", "c", MessageRole.USER, "Hello", 1)
                            val request = ChatDispatchRequest("c", config.modelId, listOf(question), emptyList(),
                                completionTokenBudget = 4)
                            val chunks = StringBuilder()
                            val answer = OnDeviceBackend.create(ctx).sendChat(request, config, null) { chunks.append(it.textDelta) }
                            check(answer is ChatDispatchResult.Success && chunks.toString().trim() == "aaaa")
                        } finally { installed.delete() }
                        PhoneEngineConnection(ctx).use { session ->
                            session.connect()
                            session.load(file.absolutePath, 512)
                            check(session.metadata().first.contains("Orbit"))
                            val prompt = "hello"
                            check(session.count(prompt) > 0)
                            val pieces = StringBuilder()
                            session.generate(prompt, 6) { pieces.append(it) }
                            check(pieces.toString().trim() == "aaaaaa")
                            var sawChunk = false
                            try {
                                session.generate(prompt, 256) {
                                    sawChunk = true
                                    throw CancellationException("Stop from chat")
                                }
                                error("Stream ignored cancellation")
                            } catch (_: CancellationException) { check(sawChunk) }
                            // The target UID must own the exact isolated-process name. Never kill chat or another app.
                            val child = ctx.getSystemService(ActivityManager::class.java).runningAppProcesses.single {
                                it.uid == Process.myUid() && it.processName == ctx.packageName + ":engine" && it.pid != pid
                            }
                            Process.killProcess(child.pid)
                            var disconnected = false
                            for (attempt in 1..100) {
                                try { session.metadata() } catch (e: PhoneFailure) {
                                    if (e.issue == PhoneIssue.DIED) { disconnected = true; break }
                                }
                                kotlinx.coroutines.delay(20)
                            }
                            check(disconnected)
                        }
                        check(pid == Process.myPid())
                        runOnMainSync { check(!activity.isDestroyed && !activity.isFinishing) }
                        PhoneEngineConnection(ctx).use { fresh ->
                            fresh.connect(); fresh.load(file.absolutePath, 512)
                            val reply = StringBuilder()
                            fresh.generate("again", 3) { reply.append(it) }
                            check(reply.toString().trim() == "aaa")
                        }
                    }
                }
            } finally { runOnMainSync { activity.finish() }; file.delete() }
        }
        finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply { putString("result", result.exceptionOrNull()?.stackTraceToString() ?: "phone-engine-smoke-passed") })
    }
}
