package com.hydrogen.ai.mcp

import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ToolCallRecord
import com.hydrogen.ai.model.VisualSource
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.ModelTool
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.network.ToolAnswer
import com.hydrogen.ai.network.ToolRound
import java.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** The person's answer to one [ToolAsk]. */
enum class ToolPermit { ONCE, ALWAYS, NO }

/**
 * One tool a model wants to use, waiting for the person. [mayRepeat] says an earlier attempt at this reply already used
 * tools, so this could do the same thing a second time.
 */
data class ToolAsk(val server: String, val tool: String, val title: String?, val arguments: JsonObject, val mayRepeat: Boolean = false)

/**
 * Lets a model use tools while it writes one reply: offers them, asks the person, runs them, and sends the answers back
 * until the model is done. A tool request is never repeated by itself. After a tool ran, a failure is reported as
 * unsafe to repeat, so no other service or key takes over.
 */
internal class ToolLoop(
    private val servers: McpServers,
    private val ask: suspend (ToolAsk) -> ToolPermit,
    /** Saves the chat before a tool runs. False when it couldn't be saved. */
    private val keep: suspend () -> Boolean,
    /** Every finished step but the last, which the caller gets back. */
    private val paid: suspend (ChatDispatchResult.Success) -> Unit,
    /** False when the chat's spending cap leaves no room for another step. */
    private val mayGoOn: () -> Boolean = { true },
    /** An earlier attempt at this reply ran a tool: ask about every one, even those always allowed. */
    private val askAll: Boolean = false,
    /** Models that turned tools down since Pagoda started, so they aren't asked twice. */
    private val without: MutableSet<String> = mutableSetOf(),
    private val turnedDown: () -> Unit = {}
) {
    private class Offer(val model: ModelTool, val server: String, val tool: String)

    private val records = mutableListOf<ToolCallRecord>()
    private val text = StringBuilder()
    private val thinking = StringBuilder()

    /** [target] names the service and model. */
    suspend fun run(
        request: ChatDispatchRequest,
        target: String,
        onDelta: suspend (StreamDelta) -> Unit,
        send: suspend (ChatDispatchRequest, suspend (StreamDelta) -> Unit) -> ChatDispatchResult
    ): ChatDispatchResult {
        servers.load()
        val offers = if (target in without) emptyList() else offers(servers.state.value.servers)
        if (offers.isEmpty()) return send(request, onDelta)
        val rounds = mutableListOf<ToolRound>()
        while (true) {
            val closing = rounds.size == MAX_ROUNDS
            var said = false
            var thought = false
            val result = send(request.copy(tools = offers.map { it.model }, toolRounds = rounds.toList(), toolsClosed = closing)) { delta ->
                val words = if (delta.textDelta.isNotEmpty() && !said) { said = true; gap(text) + delta.textDelta } else delta.textDelta
                val thoughts = if (delta.thinkingDelta.isNotEmpty() && !thought) { thought = true; gap(thinking) + delta.thinkingDelta }
                    else delta.thinkingDelta
                // Requests for tools are shown once Pagoda has decided on them. Services reuse their IDs, and the chat merges by ID.
                onDelta(delta.copy(textDelta = words, thinkingDelta = thoughts, toolCalls = emptyList()))
            }
            if (result is ChatDispatchResult.Failure) {
                if (rounds.isNotEmpty()) return result.copy(unsafeToRepeat = true)
                if (said || thought || result.unsafeToRepeat || !turnsToolsDown(result.error)) return result
                without += target
                turnedDown()
                return send(request, onDelta)
            }
            result as ChatDispatchResult.Success
            val calls = result.turnMetadata?.toolCalls.orEmpty()
            // A reply that was cut short may have cut a request short too, so none of it is used.
            if (calls.isEmpty() || closing || result.turnMetadata?.isTruncated == true) return finished(result, calls.isNotEmpty() && closing)

            paid(result.copy(turnMetadata = result.turnMetadata?.copy(toolCalls = emptyList())))
            if (!said && result.assistantText.isNotEmpty()) onDelta(StreamDelta(textDelta = gap(text) + result.assistantText))
            text.append(gap(text)).append(result.assistantText)
            result.turnMetadata?.thinkingSummary?.let { thinking.append(gap(thinking)).append(it) }
            if (!mayGoOn()) return stopped(ProviderErrorCategory.PREFLIGHT_BLOCKED, CAP_REACHED)
            val answers = calls.mapIndexed { index, call ->
                val id = "${rounds.size + 1}.${index + 1}"
                if (index < MAX_CALLS) answer(offers, call, id, onDelta)
                else ToolAnswer("Too many tools at once. This one was not used.", failed = true)
            }
            rounds += ToolRound(result.assistantText, calls, result.toolReply, answers)
        }
    }

    private fun gap(before: CharSequence) = if (before.isEmpty() || before.endsWith("\n\n")) "" else "\n\n"

    private fun stopped(category: ProviderErrorCategory, message: String) =
        ChatDispatchResult.Failure(ProviderError(category, userMessage = message, sourceLayer = "client"), unsafeToRepeat = true)

    /** The last step's reply, with what came before it. */
    private fun finished(result: ChatDispatchResult.Success, unanswered: Boolean): ChatDispatchResult {
        if (unanswered && result.assistantText.isBlank()) return stopped(ProviderErrorCategory.UNKNOWN_PROTOCOL, NEVER_ANSWERED)
        val meta = result.turnMetadata
        val thoughts = listOf(thinking.toString(), meta?.thinkingSummary.orEmpty()).filter { it.isNotBlank() }.joinToString("\n\n")
        val nothing = meta == null && records.isEmpty() && thoughts.isEmpty()
        return result.copy(
            assistantText = text.toString() + (if (result.assistantText.isEmpty()) "" else gap(text)) + result.assistantText,
            turnMetadata = if (nothing) null else (meta ?: GeminiTurnMetadata()).copy(
                thinkingSummary = thoughts.ifBlank { null }, toolCalls = records.toList()),
            toolReply = null
        )
    }

    private fun current(offer: Offer): Pair<McpServer, SavedTool>? {
        val server = servers.state.value.servers.firstOrNull { it.id == offer.server && it.enabled } ?: return null
        return server.tools.firstOrNull { it.name == offer.tool }?.let { server to it }
    }

    private suspend fun answer(offers: List<Offer>, call: ToolCallRecord, id: String, onDelta: suspend (StreamDelta) -> Unit): ToolAnswer {
        val offer = offers.firstOrNull { it.model.name == call.name }
        val found = offer?.let(::current)
        suspend fun note(executed: Boolean) {
            val record = ToolCallRecord(id, found?.second?.name ?: call.name.take(MAX_NAME), call.argumentsJson,
                executed = executed, answered = true, server = found?.first?.name)
            records.removeAll { it.id == id }
            records += record
            onDelta(StreamDelta(toolCalls = listOf(record)))
        }
        suspend fun refuse(why: String): ToolAnswer { note(executed = false); return ToolAnswer("$why The tool was not used.", failed = true) }

        if (offer?.server == OWN) {
            // It only shows a page that can't reach anything, so nobody is asked.
            val problem = visualProblem(call.argumentsJson)
            note(executed = problem == null)
            return if (problem == null) ToolAnswer("The visual is on show in the chat.") else ToolAnswer("$problem Nothing was shown.", failed = true)
        }
        if (offer == null || found == null) return refuse("There is no tool with this name.")
        val (server, tool) = found
        val arguments = runCatching { Json.parseToJsonElement(call.argumentsJson.ifBlank { "{}" }) }.getOrNull() as? JsonObject
            ?: return refuse("The arguments were not a JSON object.")
        if (tool.choice == ToolChoice.DENY) return refuse("The person has turned this tool off.")
        if (tool.choice == ToolChoice.ASK || askAll) {
            when (ask(ToolAsk(server.name, tool.name, tool.title, arguments, mayRepeat = askAll))) {
                ToolPermit.NO -> return refuse("The person said no.")
                ToolPermit.ALWAYS -> servers.setChoice(server.id, tool.name, ToolChoice.ALLOW)
                ToolPermit.ONCE -> Unit
            }
            // The answer was about the tool as it was shown.
            val now = current(offer)
            if (now == null || now.first.url != server.url || now.second.choice == ToolChoice.DENY ||
                now.second.copy(choice = tool.choice) != tool) return refuse("This tool changed while the person was asked.")
        }
        // Saved as used before it is: if Pagoda closes halfway, the next attempt knows to ask.
        note(executed = true)
        if (!keep()) return refuse("Pagoda couldn't save the chat.")
        onDelta(StreamDelta(notice = "Running the tool ${tool.name}"))
        return try {
            val result = servers.call(server.id, tool.name, arguments)
            ToolAnswer(shortened(result.text.ifBlank { "(The tool sent nothing back.)" }), result.failed)
        } catch (problem: McpProblem) {
            ToolAnswer(explained(problem), failed = true)
        } catch (_: IOException) {
            ToolAnswer("The tool could not be reached. $MAY_HAVE_RUN", failed = true)
        }
    }

    private fun explained(problem: McpProblem): String {
        val detail = problem.detail?.takeIf { it.isNotBlank() }?.let { " The server said: ${it.take(500)}" }.orEmpty()
        return when (problem.trouble) {
            McpTrouble.ADDRESS, McpTrouble.NOT_FOUND, McpTrouble.MOVED -> "The tool server could not be found."
            McpTrouble.SIGN_IN -> "The tool server needs the person to sign in under Settings, Tools."
            McpTrouble.REFUSED, McpTrouble.DECLINED -> "The tool server turned the request down."
            McpTrouble.TIMEOUT -> "The tool took too long to answer. $MAY_HAVE_RUN"
            McpTrouble.UNREACHABLE -> "The tool server stopped answering. $MAY_HAVE_RUN"
            McpTrouble.SERVER, McpTrouble.UNREADABLE, McpTrouble.TOO_MUCH -> "The tool's answer could not be used. $MAY_HAVE_RUN"
        } + detail
    }

    companion object {
        const val MAX_ROUNDS = 8
        const val MAX_CALLS = 16
        const val MAX_ANSWER = 40_000
        /** The most tools a request may offer. OpenAI accepts no more. */
        const val MAX_OFFERS = 128
        private const val MAX_NAME = 64
        private const val MAX_DESCRIPTION = 1_000
        private const val MAY_HAVE_RUN = "It may have run anyway. Don't use it again for the same thing without asking the person."
        internal const val CAP_REACHED = "This chat reached its spending cap, so Pagoda stopped before the next step."
        internal const val NEVER_ANSWERED = "The model kept asking for tools and never answered. Tap Try again, or ask for something smaller."

        /** Stands for a server's ID in Pagoda's own tool. */
        private const val OWN = ""

        private fun visualProblem(argumentsJson: String): String? = try {
            VisualSource.read(Json.parseToJsonElement(argumentsJson) as? JsonObject ?: throw VisualSource.Problem("The arguments were not a JSON object."))
            null
        } catch (problem: VisualSource.Problem) {
            problem.message
        } catch (_: SerializationException) {
            "The arguments were not a JSON object."
        }

        /** Services accept only short plain names, so tools go by one of those. Two servers can have a tool with the same name. */
        private fun offers(servers: List<McpServer>): List<Offer> {
            val used = mutableSetOf(VisualSource.TOOL)
            val offers = servers.filter { it.enabled }.flatMap { server -> server.tools.filter { it.choice != ToolChoice.DENY }.map { server to it } }
                .take(MAX_OFFERS - 1).map { (server, tool) ->
                    val plain = tool.name.replace(Regex("[^a-zA-Z0-9_-]"), "_").let { if (it.firstOrNull()?.isLetter() == true) it else "t_$it" }.take(MAX_NAME)
                    val name = generateSequence(1) { it + 1 }.map { if (it == 1) plain else plain.take(MAX_NAME - 5) + "_$it" }
                        .first { used.add(it.lowercase()) }
                    val about = "From ${server.name}. " + tool.description.ifBlank { tool.title.orEmpty() }
                    Offer(ModelTool(name, whole(about.trim(), MAX_DESCRIPTION), tool.inputSchema), server.id, tool.name)
                }
            // A chat without tools keeps its plain requests. Its model can still write a visual as a code block.
            return if (offers.isEmpty()) offers
                else offers + Offer(ModelTool(VisualSource.TOOL, VisualSource.TOOL_DESCRIPTION, VisualSource.TOOL_PARAMETERS), OWN, VisualSource.TOOL)
        }

        private val noTools = Regex("""(?:not|n't) support.{0,60}\b(?:tool|function)|\b(?:tool|function).{0,60}(?:not|n't) (?:supported|enabled|available)|no endpoints found that support tool""",
            RegexOption.IGNORE_CASE)

        internal fun turnsToolsDown(error: ProviderError) =
            (error.httpStatus == null || error.httpStatus in 400..499) && noTools.containsMatchIn(error.technicalDetail + "\n" + error.userMessage)

        internal fun shortened(text: String): String = whole(text, MAX_ANSWER).let {
            if (it.length == text.length) it else "$it\n\n(Pagoda left out the rest: ${text.length - it.length} more characters.)"
        }

        /** Never ends on half an emoji. */
        private fun whole(text: String, max: Int) =
            text.take(max).let { if (it.length < text.length && it.last().isHighSurrogate()) it.dropLast(1) else it }
    }
}
