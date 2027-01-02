package com.hydrogen.ai.network

import android.content.Context
import com.hydrogen.ai.R
import com.hydrogen.ai.desktop.DeskVault
import com.hydrogen.ai.desktop.PcModelEvent
import com.hydrogen.ai.desktop.PcModelFailure
import com.hydrogen.ai.desktop.PcModelIssue
import com.hydrogen.ai.desktop.PcModelLink
import com.hydrogen.ai.desktop.PcModelReason
import com.hydrogen.ai.desktop.PcModelShowProblem
import com.hydrogen.ai.desktop.deskProblemCopy
import com.hydrogen.ai.desktop.pcModelEvent
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.PcServer
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RelayConfig
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Chats with a model in LM Studio or Ollama on the paired PC, over the encrypted link and never by dialling the model
 * server. Each reply has its own connection, so Stop, a closed app or a lost network ends the model's work too.
 */
internal class PcModelBackend(
    private val link: PcModelLink,
    /** A model can load for minutes before its first word. Once it writes, a long silence means the link is gone. */
    private val firstWordMs: Long = 5 * 60_000L,
    private val silenceMs: Long = 120_000L,
    private val explain: (PcModelFailure) -> String
) : ChatBackend {
    private fun error(failure: PcModelFailure) = ProviderError(
        category = when (failure.issue) {
            PcModelIssue.NOT_PAIRED -> ProviderErrorCategory.UNCONFIGURED
            PcModelIssue.UNREACHABLE -> ProviderErrorCategory.NETWORK_TIMEOUT
            PcModelIssue.TURNED_OFF, PcModelIssue.UPDATE_PC, PcModelIssue.LINK -> ProviderErrorCategory.FORBIDDEN_403
            PcModelIssue.MODEL_GONE -> ProviderErrorCategory.MODEL_NOT_FOUND
            PcModelIssue.BUSY, PcModelIssue.FAILED -> ProviderErrorCategory.OVERLOADED
            PcModelIssue.TEXT_ONLY -> ProviderErrorCategory.UNSUPPORTED_CAPABILITY
            PcModelIssue.TOO_LONG -> ProviderErrorCategory.CONTEXT_TOO_LONG
            PcModelIssue.EMPTY -> ProviderErrorCategory.UNKNOWN_PROTOCOL
            PcModelIssue.LOST -> ProviderErrorCategory.INTERRUPTED
        },
        userMessage = explain(failure),
        sourceLayer = when (failure.issue) {
            PcModelIssue.NOT_PAIRED, PcModelIssue.UNREACHABLE, PcModelIssue.TURNED_OFF, PcModelIssue.UPDATE_PC,
            PcModelIssue.LINK, PcModelIssue.MODEL_GONE -> ProviderError.PC_LINK
            else -> "pc_model"
        }
    )

    override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult = try {
        val list = link.use { _, client -> client.pcModels() }
        if (list.models.none { it.server == PcServer.ofUrl(config.baseUrl) && it.model == config.modelId }) {
            RelayHealthResult.Failure(error(PcModelFailure(PcModelIssue.MODEL_GONE)))
        } else RelayHealthResult.Reachable(authenticated = true, detail = config.modelId)
    } catch (failure: PcModelFailure) {
        RelayHealthResult.Failure(error(failure))
    }

    override suspend fun listModels(config: RelayConfig, bearerToken: String?): ModelListResult = try {
        val list = link.use { _, client -> client.pcModels() }
        ModelListResult.Success(list.models.filter { it.server == PcServer.ofUrl(config.baseUrl) }.map { it.model })
    } catch (failure: PcModelFailure) {
        ModelListResult.Failure(explain(failure))
    }

    override suspend fun sendChat(
        request: ChatDispatchRequest,
        config: RelayConfig,
        bearerToken: String?,
        onStreamDelta: suspend (StreamDelta) -> Unit
    ): ChatDispatchResult {
        val written = StringBuilder()
        val thoughts = StringBuilder()
        try {
            val server = PcServer.ofUrl(config.baseUrl) ?: throw PcModelFailure(PcModelIssue.MODEL_GONE)
            if (request.tools.isNotEmpty() || request.toolRounds.isNotEmpty() || request.hostedSearch != null) {
                throw PcModelFailure(PcModelIssue.TEXT_ONLY)
            }
            val history = textOnlyHistory(request.messages.filterNot { it.comparison }) ?: throw PcModelFailure(PcModelIssue.TEXT_ONLY)
            val (rules, said) = history.filter { it.content.isNotBlank() }.partition { it.role == MessageRole.SYSTEM }
            val system = rules.joinToString("\n\n") { it.content }
            if (said.lastOrNull()?.role != MessageRole.USER) throw PcModelFailure(PcModelIssue.EMPTY)
            val turns = buildJsonArray {
                said.forEach { message ->
                    add(buildJsonObject {
                        put("role", if (message.role == MessageRole.USER) "user" else "assistant")
                        put("text", message.content)
                    })
                }
            }
            if (said.size > MAX_TURNS || system.length > MAX_SYSTEM || said.any { it.content.length > MAX_TEXT } ||
                turns.toString().encodeToByteArray().size > MAX_BYTES) throw PcModelFailure(PcModelIssue.TOO_LONG)
            val run = UUID.randomUUID().toString()
            // The channel only wakes the reader. A channel can lose an item that it hands over just as the link drops.
            val events = ConcurrentLinkedQueue<PcModelEvent>()
            val arrived = Channel<Unit>(Channel.CONFLATED)
            suspend fun show(delta: StreamDelta) {
                if (!request.stream) return
                try {
                    onStreamDelta(delta)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (problem: Exception) {
                    throw PcModelShowProblem(problem)
                }
            }
            /** Null until the reply is over. */
            suspend fun take(event: PcModelEvent): PcModelEvent.Done? {
                when (event) {
                    is PcModelEvent.Words -> {
                        written.append(event.text)
                        if (written.length > MAX_REPLY) throw PcModelFailure(PcModelIssue.TOO_LONG)
                        show(StreamDelta(textDelta = event.text))
                    }
                    is PcModelEvent.Thought -> {
                        thoughts.append(event.text)
                        if (thoughts.length > MAX_REPLY) throw PcModelFailure(PcModelIssue.TOO_LONG)
                        show(StreamDelta(thinkingDelta = event.text))
                    }
                    is PcModelEvent.Failed -> throw PcModelFailure(PcModelIssue.EMPTY, event.text, event.reason)
                    is PcModelEvent.Done -> return event
                }
                return null
            }
            val done = try {
                link.use({ event -> event.pcModelEvent(run)?.let { events.add(it); arrived.trySend(Unit) } }) { _, client ->
                    client.startPcModel(run, server, config.modelId, system, turns)
                    var last: PcModelEvent.Done? = null
                    var heard = false
                    while (last == null) {
                        val event = events.poll()
                        if (event != null) {
                            heard = true
                            last = take(event)
                        } else withTimeoutOrNull(if (heard) silenceMs else firstWordMs) { arrived.receive() }
                            ?: throw PcModelFailure(PcModelIssue.LOST)
                    }
                    last
                }
            } catch (lost: PcModelFailure) {
                if (lost.issue != PcModelIssue.LOST) throw lost
                // A dropped link ends the wait at once. Words that had already arrived still count.
                var last: PcModelEvent.Done? = null
                while (last == null) last = take(events.poll() ?: throw lost)
                last
            }
            if (written.isBlank()) {
                return ChatDispatchResult.Failure(error(PcModelFailure(PcModelIssue.EMPTY)), unsafeToRepeat = false,
                    started = true, cutShort = done.cutOff)
            }
            val metadata = if (thoughts.isEmpty() && !done.cutOff) null else GeminiTurnMetadata(
                thinkingSummary = thoughts.toString().ifBlank { null },
                finishReason = if (done.cutOff) "length" else null,
                isTruncated = done.cutOff
            )
            return ChatDispatchResult.Success(written.toString(), config.modelId, metadata, wasStreamed = request.stream)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (own: PcModelShowProblem) {
            throw own.problem
        } catch (failure: PcModelFailure) {
            return ChatDispatchResult.Failure(error(failure),
                // The PC may have started writing even when none of it arrived.
                unsafeToRepeat = failure.issue == PcModelIssue.LOST || written.isNotEmpty() || thoughts.isNotEmpty())
        }
    }

    companion object {
        // The PC's own limits, see "Chatting with the PC's models" in Pagoda Desktop's docs/PROTOCOL.md.
        private const val MAX_TURNS = 1_000
        private const val MAX_TEXT = 1_000_000
        private const val MAX_SYSTEM = 100_000
        private const val MAX_BYTES = 3_000_000
        private const val MAX_REPLY = 2_000_000

        fun create(context: Context): PcModelBackend {
            val app = context.applicationContext
            return PcModelBackend(PcModelLink(DeskVault(app))) { pcModelProblem(app.resources, it) }
        }
    }
}

internal fun pcModelProblem(resources: android.content.res.Resources, failure: PcModelFailure): String =
    failure.reason?.let { reason ->
        resources.getString(when (reason) {
            PcModelReason.NOT_RUNNING -> R.string.pc_models_gone
            PcModelReason.NOT_LOADED -> R.string.pc_models_not_loaded
            PcModelReason.SLOW -> R.string.pc_models_slow
            PcModelReason.CUT_OFF -> R.string.pc_models_cut_off
            PcModelReason.REJECTED -> R.string.pc_models_rejected
            PcModelReason.TURNED_OFF -> R.string.pc_models_turned_off
            PcModelReason.FAILED -> R.string.pc_models_stopped
        })
    } ?: failure.detail?.let { deskProblemCopy(resources, it) } ?: resources.getString(when (failure.issue) {
        PcModelIssue.NOT_PAIRED -> R.string.pc_models_not_paired
        PcModelIssue.UNREACHABLE -> R.string.pc_models_unreachable
        PcModelIssue.TURNED_OFF -> R.string.pc_models_turned_off
        PcModelIssue.UPDATE_PC -> R.string.pc_models_update
        PcModelIssue.MODEL_GONE -> R.string.pc_models_gone
        PcModelIssue.BUSY -> R.string.pc_models_busy
        PcModelIssue.TEXT_ONLY -> R.string.pc_models_text_only
        PcModelIssue.TOO_LONG -> R.string.pc_models_too_long
        PcModelIssue.EMPTY -> R.string.pc_models_empty
        PcModelIssue.LOST -> R.string.pc_models_lost
        PcModelIssue.FAILED -> R.string.pc_models_failed
        PcModelIssue.LINK -> R.string.pc_models_link
    })
