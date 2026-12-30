package com.hydrogen.ai.offline

import android.app.Activity
import android.app.ActivityManager
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.os.Process
import com.hydrogen.ai.MainActivity
import com.hydrogen.ai.R
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.ContinuePolicy
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.ModelListResult
import com.hydrogen.ai.network.OnDeviceBackend
import com.hydrogen.ai.network.PhoneEngineConnection
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.ReplyContinuation
import com.hydrogen.ai.network.RoutingChatBackend
import com.hydrogen.ai.network.StreamDelta
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Exercise real local routing, cancellation, process death and a surviving Activity on a disposable emulator only.
 * The receipt/Continue contracts use the production history store and continuation policy; the UI is not driven here.
 */
class PhoneEngineInstrumentation : Instrumentation() {
    private var disposable = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        disposable = arguments?.getString("disposableSynthetic") == "true"
        start()
    }

    private fun enginePid(context: Context): Int? =
        context.getSystemService(ActivityManager::class.java).runningAppProcesses?.singleOrNull {
            it.uid == Process.myUid() && it.processName == context.packageName + ":engine" && it.pid != Process.myPid()
        }?.pid

    private suspend fun waitForDeath(ctx: Context, pid: Int) = withTimeout(10_000) {
        while (enginePid(ctx) == pid) delay(20)
        // Let the main-looper binder notification arrive while the first streamed callback is still suspended.
        delay(250)
        runOnMainSync {}
    }

    private fun localRoute(context: Context): ChatBackend {
        val offline = OnDeviceBackend.create(context)
        val noNetwork = object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult =
                error("Unexpected hosted health check")
            override suspend fun listModels(config: RelayConfig, bearerToken: String?): ModelListResult =
                error("Unexpected hosted model list")
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult =
                error("Unexpected hosted reply")
        }
        return RoutingChatBackend(noNetwork, noNetwork, noNetwork, localBackend = offline)
    }

    /** Retry only a fresh request explicitly refused as busy while the last binding releases its native work. */
    private suspend fun complete(ctx: Context, backend: ChatBackend, config: RelayConfig,
        request: ChatDispatchRequest, expected: String): ChatDispatchResult.Success = withTimeout(30_000) {
        while (true) {
            val chunks = StringBuilder()
            when (val answer = backend.sendChat(request, config, null) { chunks.append(it.textDelta) }) {
                is ChatDispatchResult.Success -> {
                    check(chunks.toString().trim() == expected && answer.assistantText == chunks.toString())
                    return@withTimeout answer
                }
                is ChatDispatchResult.Failure -> {
                    check(chunks.isEmpty() && !answer.unsafeToRepeat &&
                        answer.error.userMessage == ctx.getString(R.string.offline_busy)) { answer.error.userMessage }
                    delay(30)
                }
            }
        }
        @Suppress("UNREACHABLE_CODE") error("No result")
    }

    private suspend fun verifyRawEngine(ctx: Context, file: File) {
        PhoneEngineConnection(ctx).use { session ->
            session.connect()
            session.load(file.absolutePath, 512)
            check(session.metadata().first.contains("Orbit"))
            check(session.count("hello") > 0)
            val six = StringBuilder()
            session.generate("hello", 6) { six.append(it) }
            check(six.toString().trim() == "aaaaaa")
            var cancelled = false
            var sawChunk = false
            try {
                session.generate("hello", 128) {
                    sawChunk = true
                    throw CancellationException("Stop local reply")
                }
            } catch (_: CancellationException) { cancelled = true }
            check(cancelled && sawChunk)
        }
    }

    private suspend fun prove(ctx: Context, file: File, history: File, activity: Activity, chatPid: Int) {
        val hash = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        val models = File(ctx.filesDir, "orbit_models").also { it.mkdirs() }
        val installed = File(models, "$hash.gguf")
        check(installed.createNewFile())
        try {
            file.copyTo(installed, overwrite = true)
            com.hydrogen.ai.model.offline.ModelStore(ctx.filesDir).put(
                com.hydrogen.ai.model.offline.InstalledModel("", "tiny-engine.gguf", hash,
                    installed.length(), "Test fixture", "F32", 5_000)
            )
            val config = RelayConfig(route = ProviderRoute.LOCAL_OFFLINE, modelId = "gguf:$hash")
            val question = ChatMessage("q", "c", MessageRole.USER, "Hello", 1)
            val request = ChatDispatchRequest("c", config.modelId, listOf(question), emptyList(), completionTokenBudget = 4)
            verifyRawEngine(ctx, file)
            val backend = localRoute(ctx)
            check(backend.checkHealth(config, null) is RelayHealthResult.Reachable)
            complete(ctx, backend, config, request, "aaaa")

            // Cancel during a real reply. Do not kill the child or sleep before starting the next binding.
            var cancelled = false
            var first = ""
            try {
                backend.sendChat(request.copy(correlationId = "cancel", completionTokenBudget = 128), config, null) {
                    check(it.textDelta.isNotEmpty() && first.isEmpty())
                    first = it.textDelta
                    throw CancellationException("Stop local reply")
                }
            } catch (_: CancellationException) { cancelled = true }
            check(cancelled && first.isNotBlank())
            // Immediate rebind with fresh request ID and the real native engine: no old cancel may stop this reply.
            complete(ctx, backend, config, request.copy(correlationId = "after-cancel"), "aaaa")

            // Kill the exact isolated process while the first callback is in flight, not an idle engine.
            var killed = false
            var died = false
            val partial = StringBuilder()
            val notices = mutableListOf<String>()
            try {
                backend.sendChat(request.copy(correlationId = "interrupted", completionTokenBudget = 128), config, null) { delta ->
                    if (delta.textDelta.isNotEmpty()) {
                        check(!killed) { "Buffered output arrived after child death" }
                        partial.append(delta.textDelta)
                        val childPid = checkNotNull(enginePid(ctx))
                        check(childPid != chatPid && childPid == enginePid(ctx))
                        killed = true
                        Process.killProcess(childPid)
                        waitForDeath(ctx, childPid)
                    }
                    delta.notice?.let { notices += it }
                }
            } catch (_: CancellationException) { died = true }
            check(killed && died && partial.isNotBlank() && partial.length < 128)
            check(notices == listOf(ctx.getString(R.string.offline_reply_stopped)))
            val written = partial.toString()
            delay(250)
            check(partial.toString() == written)
            check(chatPid == Process.myPid())
            runOnMainSync { check(!activity.isDestroyed && !activity.isFinishing) }

            // Existing stopped-reply flow writes partial text as CANCELLED and offers Continue.
            // Reopen from disk instead of keeping a copy in the test, and send the existing continuation turns.
            val stopped = ChatMessage("a", "c", MessageRole.ASSISTANT, written, 2,
                modelId = config.modelId, status = MessageStatus.CANCELLED)
            val store = FileConversationStore(history)
            store.saveConversations(listOf(Conversation("c", "fixture", 1, 2, config.modelId,
                config.route, listOf(question, stopped))))
            val recovered = FileConversationStore(history).loadConversations().single()
            check(recovered.messages.last().content == written && recovered.messages.last().status == MessageStatus.CANCELLED)
            check(ContinuePolicy.canContinue(recovered.messages, stopped.id, photoLimit = 0))
            val continuation = request.copy(correlationId = "continue",
                messages = recovered.messages.dropLast(1) + ReplyContinuation.turns(recovered.messages.last()))
            val answer = complete(ctx, backend, config, continuation, "aaaa")
            val joined = ReplyContinuation.join(recovered.messages.last(), answer) as ChatDispatchResult.Success
            val finished = recovered.messages.last().copy(content = joined.assistantText, status = MessageStatus.COMPLETED)
            check(finished.id == stopped.id && finished.content.startsWith(written) && finished.content.length > written.length)
            store.saveConversations(listOf(recovered.copy(messages = recovered.messages.dropLast(1) + finished)))
            val completed = FileConversationStore(history).loadConversations().single()
            check(completed.messages.size == 2 && completed.messages.last() == finished)
            check(!ContinuePolicy.canContinue(completed.messages, stopped.id, photoLimit = 0))
            runOnMainSync { check(!activity.isDestroyed && !activity.isFinishing) }
        } finally {
            installed.delete()
        }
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
            val history = Files.createTempDirectory(ctx.filesDir.toPath(), "engine-test-history-").toFile()
            try {
                TinyPhoneWeights.write(file)
                runBlocking { withTimeout(90_000) { prove(ctx, file, history, activity, pid) } }
            } finally {
                runOnMainSync { activity.finish() }
                file.delete()
                history.deleteRecursively()
            }
        }
        finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply { putString("result", result.exceptionOrNull()?.stackTraceToString() ?: "phone-engine-smoke-passed") })
    }
}
