package com.hydrogen.ai.network

import android.app.ActivityManager
import android.content.Context
import com.hydrogen.ai.R
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.offline.PhoneModelFileUse
import com.hydrogen.ai.model.RelayConfig
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal interface LoadMarker {
    fun blocked(id: String, context: Int): Boolean
    /** Record the new load and return the previous crash threshold, if any. */
    fun begin(id: String, context: Int): Int?
    fun clear(id: String)
}
internal data class FittedContext(val tokens: Int, val accepted: Boolean)
internal fun interface PhoneFit {
    fun inspect(file: File, requested: Int): FittedContext
}
internal fun fitContext(requested: Int, trained: Long?): Int {
    if (trained != null && trained < 512L) throw PhoneFailure(PhoneIssue.FORMAT)
    return minOf(requested.toLong(), trained ?: requested.toLong()).toInt()
}
internal class OnDeviceBackend(
    private val nano: ChatBackend?,
    private val resolve: (String) -> File?,
    private val ids: () -> List<String>,
    private val fit: PhoneFit,
    private val contextLimit: () -> Int,
    private val marker: LoadMarker,
    private val open: suspend () -> EngineSession,
    private val explain: (PhoneIssue) -> String,
    private val now: () -> Long = System::nanoTime,
    private val recordSpeed: (String, Double) -> Boolean = { _, _ -> false },
    private val lock: Mutex = Mutex(),
) : ChatBackend {

    private fun error(issue: PhoneIssue) = ProviderError(
        category = when (issue) {
            PhoneIssue.DIED -> ProviderErrorCategory.INTERRUPTED
            PhoneIssue.TOO_LONG -> ProviderErrorCategory.CONTEXT_TOO_LONG
            PhoneIssue.IO -> ProviderErrorCategory.UNKNOWN_PROTOCOL
            else -> ProviderErrorCategory.UNSUPPORTED_CAPABILITY
        }, userMessage = explain(issue), sourceLayer = "phone_model"
    )

    private data class GgufLoad(val digest: String, val file: File, val context: Int)

    // Shared by health and send; checking a model must never start the service or write its load marker.
    private fun checkGguf(config: RelayConfig): GgufLoad {
        val digest = config.modelId.removePrefix("gguf:")
        if (!config.modelId.startsWith("gguf:") || !digest.matches(ID)) throw PhoneFailure(PhoneIssue.NOT_INSTALLED)
        val file = resolve(digest) ?: throw PhoneFailure(PhoneIssue.NOT_INSTALLED)
        val requested = minOf(contextLimit(), config.maxContextTokensBudget).coerceIn(512, 4096)
        val fitted = fit.inspect(file, requested)
        if (marker.blocked(digest, fitted.tokens)) throw PhoneFailure(PhoneIssue.RESTART)
        if (!fitted.accepted) throw PhoneFailure(PhoneIssue.NO_MEMORY)
        return GgufLoad(digest, file, fitted.tokens)
    }

    override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult = withContext(Dispatchers.IO) {
        if (config.modelId == "nano" && nano != null) return@withContext nano.checkHealth(config, null)
        if (!lock.tryLock()) return@withContext RelayHealthResult.Failure(error(PhoneIssue.BUSY))
        try {
            checkGguf(config)
            RelayHealthResult.Reachable(false, config.modelId)
        } catch (failure: PhoneFailure) {
            RelayHealthResult.Failure(error(failure.issue))
        } catch (_: IOException) {
            RelayHealthResult.Failure(error(PhoneIssue.IO))
        } finally { lock.unlock() }
    }
    override suspend fun listModels(config: RelayConfig, bearerToken: String?) = withContext(Dispatchers.IO) {
        try {
            ModelListResult.Success((if (nano != null) listOf("nano") else emptyList()) + ids().filter(ID::matches).map { "gguf:$it" })
        } catch (_: IOException) {
            ModelListResult.Failure(explain(PhoneIssue.IO))
        }
    }

    override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
        onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult =
        sendLocal(request, config, onStreamDelta) {}

    internal suspend fun testSpeed(id: String): Double? {
        val request = PhoneModelSpeedTest.request(id) ?: return null
        val config = RelayConfig(route = com.hydrogen.ai.model.ProviderRoute.LOCAL_OFFLINE, modelId = id)
        var saved: Double? = null
        sendLocal(request, config, {}) { saved = it }
        return saved
    }

    private suspend fun sendLocal(whole: ChatDispatchRequest, config: RelayConfig,
        onStreamDelta: suspend (StreamDelta) -> Unit, onSaved: (Double) -> Unit): ChatDispatchResult = withContext(Dispatchers.IO) {
        val id = config.modelId
        val history = textOnlyHistory(whole.messages.filterNot { it.comparison })
        if (history == null || whole.tools.isNotEmpty() || whole.toolRounds.isNotEmpty() || whole.hostedSearch != null)
            return@withContext ChatDispatchResult.Failure(error(PhoneIssue.TEXT_ONLY))
        val request = whole.copy(messages = history, attachments = emptyList())
        if (!lock.tryLock()) return@withContext ChatDispatchResult.Failure(error(PhoneIssue.BUSY))
        var emitted = false
        var fileUse: java.io.Closeable? = null
        try {
            if (id == "nano") {
                // The system model times its actual generation, just as the first-run answer does.
                var elapsed: Long? = null
                val result = if (nano is NanoChatBackend) nano.sendMeasuredChat(request) { elapsed = it }
                    else nano?.sendChat(request, config, null, onStreamDelta)
                        ?: ChatDispatchResult.Failure(error(PhoneIssue.NOT_INSTALLED))
                if (result is ChatDispatchResult.Success) elapsed?.let {
                    saveSpeed(id, result.assistantText, it, onSaved)
                }
                return@withContext result
            }
            val (digest, file, context) = checkGguf(config)
            fileUse = PhoneModelFileUse.claim(digest) ?: throw PhoneFailure(PhoneIssue.BUSY)
            val limit = (request.completionTokenBudget ?: (context / 4)).coerceIn(1, context / 2)
            open().use { engine ->
                // Synchronous before crossing process boundaries. Uncertain load results keep the marker.
                val previousContext = marker.begin(digest, context)
                try {
                    engine.load(file.absolutePath, context)
                } catch (stopped: CancellationException) {
                    // A real disconnect can race Stop. Keep the crash guard if the binding is already lost.
                    if (!engine.bindingAlive) throw stopped
                    // Undo this attempt only, not a crash previously seen with a larger context.
                    try {
                        if (previousContext == null) marker.clear(digest) else marker.begin(digest, previousContext)
                    } catch (storage: IOException) {
                        stopped.addSuppressed(storage)
                    }
                    throw stopped
                } catch (failure: PhoneFailure) {
                    if (failure.issue != PhoneIssue.DIED) marker.clear(digest)
                    throw failure
                }
                marker.clear(digest)
                val prompt = OfflinePrompt.prepare(engine, request.messages, context, limit)
                val full = StringBuilder()
                val elapsed = engine.generateWithTiming(prompt, limit) { part ->
                    if (full.length.toLong() + part.length > 1_000_000L) throw PhoneFailure(PhoneIssue.TOO_LONG)
                    if (part.isNotEmpty()) {
                        full.append(part)
                        emitted = true
                        onStreamDelta(StreamDelta(textDelta = part))
                    }
                }
                if (full.isEmpty()) throw PhoneFailure(PhoneIssue.FORMAT)
                val text = full.toString()
                elapsed?.let { saveSpeed(id, text, it, onSaved) }
                ChatDispatchResult.Success(text, id, wasStreamed = true)
            }
        } catch (stopped: CancellationException) {
            throw stopped
        } catch (failure: PhoneFailure) {
            if (failure.issue == PhoneIssue.DIED && emitted) {
                // Existing stopped-stream handling flushes and saves the partial reply, then offers Continue.
                onStreamDelta(StreamDelta(notice = explain(PhoneIssue.DIED)))
                throw CancellationException("Phone model disconnected")
            }
            ChatDispatchResult.Failure(error(failure.issue), unsafeToRepeat = emitted)
        } catch (_: IOException) {
            ChatDispatchResult.Failure(error(PhoneIssue.IO), unsafeToRepeat = emitted)
        } finally { fileUse?.close(); lock.unlock() }
    }

    private suspend fun saveSpeed(id: String, text: String, elapsed: Long, onSaved: (Double) -> Unit) {
        currentCoroutineContext().ensureActive()
        val rate = PhoneWordSpeed.rate(text, elapsed) ?: return
        // A missed optional sample must never turn a completed reply into a failure.
        try {
            if (recordSpeed(id, rate)) onSaved(rate)
        } catch (_: IOException) {
            // Storage can be full or the file already removed.
        } catch (_: SecurityException) {
            // Storage access was revoked.
        }
    }

    companion object {
        // A screen benchmark and a conversation must not use two clients to load the same engine at once.
        private val productionLock = Mutex()
        private val ID = Regex("[0-9a-f]{64}")
        fun create(application: Context, nano: ChatBackend? = null): OnDeviceBackend {
            val ctx = application.applicationContext
            val store = com.hydrogen.ai.model.offline.ModelStore(ctx.filesDir)
            val prefs = ctx.getSharedPreferences("orbit_phone_load", Context.MODE_PRIVATE)
            val marker = object : LoadMarker {
                override fun blocked(id: String, context: Int) = prefs.contains(id) && context >= prefs.getInt(id, 0)
                override fun begin(id: String, context: Int): Int? {
                    val previous = if (prefs.contains(id)) prefs.getInt(id, 0) else null
                    if (!prefs.edit().putInt(id, context).commit()) throw IOException()
                    return previous
                }
                override fun clear(id: String) {
                    if (!prefs.edit().remove(id).commit()) throw IOException()
                }
            }
            fun memory() = ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
            return OnDeviceBackend(nano, store::resolve, { store.available().map { it.sha256 } }, PhoneFit { file, requested ->
                val header = try { com.hydrogen.ai.model.offline.GgufHeader.read(file) }
                    catch (_: IOException) { throw PhoneFailure(PhoneIssue.FORMAT) }
                val context = fitContext(requested, header.trainingContext)
                val mem = memory()
                FittedContext(context, !mem.lowMemory && com.hydrogen.ai.model.offline.FitCheck.assess(
                    header, file.length(), context, mem.totalMem, mem.availMem
                ).verdict != com.hydrogen.ai.model.offline.FitVerdict.WONT_FIT)
            }, { OfflinePrompt.context(memory().totalMem) }, marker, {
                val session = PhoneEngineConnection(ctx)
                try { session.connect(); session } catch (e: Throwable) { session.close(); throw e }
            }, { issue -> ctx.getString(when (issue) {
                PhoneIssue.NOT_INSTALLED -> R.string.offline_missing
                PhoneIssue.RESTART -> R.string.offline_load_stopped
                PhoneIssue.DIED -> R.string.offline_reply_stopped
                PhoneIssue.FORMAT -> R.string.offline_format
                PhoneIssue.TOO_LONG -> R.string.offline_too_long
                PhoneIssue.TEXT_ONLY -> R.string.offline_text_only
                PhoneIssue.NO_MEMORY -> R.string.offline_no_memory
                PhoneIssue.BUSY -> R.string.offline_busy
                PhoneIssue.IO -> R.string.offline_storage
            }) }, recordSpeed = { id, rate ->
                if (id == "nano") PhoneModelSpeedTest.recordNano(ctx, rate)
                else store.recordWordsPerSecond(id.removePrefix("gguf:"), rate)
            }, lock = productionLock)
        }
    }
}
