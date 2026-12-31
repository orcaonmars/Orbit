package com.hydrogen.ai.network

import android.app.ActivityManager
import android.content.Context
import com.hydrogen.ai.R
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RelayConfig
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

internal interface LoadMarker {
    fun blocked(id: String, context: Int): Boolean
    /** Record the new load and return the previous crash threshold, if any. */
    fun begin(id: String, context: Int): Int?
    fun clear(id: String)
}
internal fun interface PhoneFit {
    fun accepts(file: File, context: Int): Boolean
}
internal class OnDeviceBackend(
    private val nano: ChatBackend?,
    private val resolve: (String) -> File?,
    private val ids: () -> List<String>,
    private val fit: PhoneFit,
    private val contextLimit: () -> Int,
    private val marker: LoadMarker,
    private val open: suspend () -> EngineSession,
    private val explain: (PhoneIssue) -> String
) : ChatBackend {
    private val lock = Mutex()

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
        val context = minOf(contextLimit(), config.maxContextTokensBudget).coerceIn(512, 4096)
        if (marker.blocked(digest, context)) throw PhoneFailure(PhoneIssue.RESTART)
        if (!fit.accepts(file, context)) throw PhoneFailure(PhoneIssue.NO_MEMORY)
        return GgufLoad(digest, file, context)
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
        ModelListResult.Success((if (nano != null) listOf("nano") else emptyList()) + ids().filter(ID::matches).map { "gguf:$it" })
    }

    override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
        onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult = withContext(Dispatchers.IO) {
        val id = config.modelId
        if (request.attachments.isNotEmpty() || request.messages.any { it.attachments.isNotEmpty() } ||
            request.tools.isNotEmpty() || request.toolRounds.isNotEmpty() || request.hostedSearch != null)
            return@withContext ChatDispatchResult.Failure(error(PhoneIssue.TEXT_ONLY))
        if (id == "nano") return@withContext nano?.sendChat(request, config, null, onStreamDelta)
            ?: ChatDispatchResult.Failure(error(PhoneIssue.NOT_INSTALLED))
        if (!lock.tryLock()) return@withContext ChatDispatchResult.Failure(error(PhoneIssue.BUSY))
        var emitted = false
        try {
            val (digest, file, context) = checkGguf(config)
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
                engine.generate(prompt, limit) { part ->
                    if (full.length.toLong() + part.length > 1_000_000L) throw PhoneFailure(PhoneIssue.TOO_LONG)
                    if (part.isNotEmpty()) {
                        full.append(part)
                        emitted = true
                        onStreamDelta(StreamDelta(textDelta = part))
                    }
                }
                if (full.isEmpty()) throw PhoneFailure(PhoneIssue.FORMAT)
                ChatDispatchResult.Success(full.toString(), id, wasStreamed = true)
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
        } finally { lock.unlock() }
    }

    companion object {
        private val ID = Regex("[0-9a-f]{64}")
        fun create(application: Context, nano: ChatBackend? = null): OnDeviceBackend {
            val ctx = application.applicationContext
            val root = File(ctx.filesDir.canonicalFile, "orbit_models")
            fun resolve(id: String): File? {
                if (!id.matches(ID)) return null
                val file = File(root, "$id.gguf")
                // Android may alias filesDir itself; never follow a link below that verified root.
                return file.takeIf { it.isFile && it.canonicalFile == it.absoluteFile && it.length() > 0 }
            }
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
            return OnDeviceBackend(nano, ::resolve, {
                root.list().orEmpty().asSequence().filter { it.endsWith(".gguf") }.map { it.removeSuffix(".gguf") }
                    .filter { resolve(it) != null }.sorted().toList()
            }, PhoneFit { file, _ ->
                val mem = memory()
                !mem.lowMemory && file.length() < mem.availMem - (300L shl 20)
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
            }) })
        }
    }
}
