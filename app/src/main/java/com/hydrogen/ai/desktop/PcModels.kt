package com.hydrogen.ai.desktop

import com.hydrogen.ai.model.PcServer
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A model that runs on the paired PC. */
internal data class PcModel(val server: PcServer, val model: String)

/** [running] are the programs that answered, so an empty list can say whether to open one or to add a model. */
internal data class PcModelList(val running: List<PcServer>, val models: List<PcModel>)

internal enum class PcModelIssue {
    NOT_PAIRED, UNREACHABLE, TURNED_OFF, UPDATE_PC, MODEL_GONE, BUSY, TEXT_ONLY, TOO_LONG, EMPTY, LOST, FAILED, LINK
}

/** Why the PC ended a reply. An older PC sends only an English sentence, and a newer one may send a reason not listed here. */
internal enum class PcModelReason(val id: String) {
    NOT_RUNNING("not-running"), NOT_LOADED("not-loaded"), SLOW("slow"), CUT_OFF("cut-off"), REJECTED("rejected"),
    TURNED_OFF("turned-off"), FAILED("failed")
}

/**
 * [detail] is the PC's or the link's own explanation. It is shown instead of the general text when there is one, unless
 * [reason] says the same in the language of this phone.
 */
internal class PcModelFailure(val issue: PcModelIssue, val detail: String? = null, val reason: PcModelReason? = null) : IOException(detail ?: issue.name)

/** Programs this version doesn't know are left out, so a newer PC can add one. */
internal fun JsonElement.pcModels(): PcModelList {
    val running = jsonObject.getValue("running").jsonArray.mapNotNull { PcServer.ofId(it.jsonPrimitive.content) }
    val rows = jsonObject.getValue("models").jsonArray
    require(rows.size <= 5_000)
    return PcModelList(running.distinct(), rows.mapNotNull { row ->
        val server = PcServer.ofId(row.jsonObject.string("server")) ?: return@mapNotNull null
        val model = row.jsonObject.string("model")
        PcModel(server, model).takeIf { model.isNotBlank() && model.length <= PC_MODEL_NAME_LIMIT && model.none(Char::isISOControl) }
    }.distinct())
}

internal const val PC_MODEL_NAME_LIMIT = 256

/** A problem in the app's own code while it shows a reply. It must not look like a problem with the PC. */
internal class PcModelShowProblem(val problem: Exception) : RuntimeException(problem)

/** One part of a reply. Everything but [Words] and [Thought] is the last event of its run. */
internal sealed interface PcModelEvent {
    data class Words(val text: String) : PcModelEvent
    data class Thought(val text: String) : PcModelEvent
    data class Done(val cutOff: Boolean) : PcModelEvent
    data class Failed(val text: String, val reason: PcModelReason? = null) : PcModelEvent
}

/** Null for events about anything else, including another run. */
internal fun JsonObject.pcModelEvent(run: String): PcModelEvent? {
    fun words(key: String) = get(key)?.jsonPrimitive?.contentOrNull
    if (words("event") != "model" || words("run") != run) return null
    return words("delta")?.let(PcModelEvent::Words) ?: words("thinking")?.let(PcModelEvent::Thought)
        ?: words("error")?.let { text -> PcModelEvent.Failed(text.take(300), PcModelReason.entries.find { it.id == words("reason") }) }
        ?: if (words("done") == "true") PcModelEvent.Done(words("cutOff") == "true") else null
}

/**
 * Opens the saved pairing for one question about the PC's models and closes it afterwards. Closing it also stops a
 * model that is still writing. Every problem leaves as a [PcModelFailure].
 */
internal class PcModelLink(private val vault: DeskStorage) {
    private class Finished : Exception()

    suspend fun <T : Any> use(onEvent: (JsonObject) -> Unit = {}, block: suspend (DeskInfo, DeskClient) -> T): T {
        val expected = vault.generation
        val pair = try {
            withContext(Dispatchers.IO) { vault.load() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            throw PcModelFailure(PcModelIssue.LINK, "Couldn't open the saved pairing. Forget it and pair again.")
        } ?: throw PcModelFailure(PcModelIssue.NOT_PAIRED)
        var answer: T? = null
        var connected = false
        try {
            DeskClient().use { client ->
                client.run(pair.target, pair.identity, offer = null, onEvent = onEvent) { info ->
                    pair.close()
                    connected = true
                    // The owner can forget the PC while the link opens.
                    if (vault.generation != expected) throw PcModelFailure(PcModelIssue.NOT_PAIRED)
                    if (!info.pcModels) throw PcModelFailure(PcModelIssue.UPDATE_PC)
                    answer = block(info, client)
                    throw Finished()
                }
            }
        } catch (_: Finished) {
            // Leaving run() closed the connection.
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: PcModelFailure) {
            throw failure
        } catch (own: PcModelShowProblem) {
            throw own
        } catch (refusal: DeskRefusal) {
            throw PcModelFailure(when (refusal.code) {
                "denied" -> PcModelIssue.TURNED_OFF
                "unsupported" -> PcModelIssue.UPDATE_PC
                "not-found" -> PcModelIssue.MODEL_GONE
                "busy" -> PcModelIssue.BUSY
                // The pairing works: the PC answered, just not with what was asked for.
                else -> PcModelIssue.FAILED
            })
        } catch (failure: DeskFailure) {
            throw when {
                !failure.network -> PcModelFailure(PcModelIssue.LINK, failure.description)
                connected -> PcModelFailure(PcModelIssue.LOST)
                else -> PcModelFailure(PcModelIssue.UNREACHABLE)
            }
        } catch (_: IOException) {
            throw PcModelFailure(if (connected) PcModelIssue.LOST else PcModelIssue.UNREACHABLE)
        } catch (_: Exception) {
            // A frame that doesn't decrypt or an answer in a shape this version doesn't know.
            throw PcModelFailure(PcModelIssue.LINK)
        } finally {
            pair.close()
        }
        return checkNotNull(answer)
    }
}
