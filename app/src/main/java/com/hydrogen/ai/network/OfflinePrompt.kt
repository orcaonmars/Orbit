package com.hydrogen.ai.network

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.OrbitInstructions
import com.hydrogen.ai.model.SystemPromptPolicy

internal data class PhoneTurn(val role: String, val text: String)

internal enum class PhoneIssue { NOT_INSTALLED, RESTART, DIED, FORMAT, TOO_LONG, TEXT_ONLY, NO_MEMORY, BUSY, IO }
internal class PhoneFailure(val issue: PhoneIssue) : Exception(issue.name)

internal interface EngineSession : AutoCloseable {
    val bindingAlive: Boolean
    suspend fun load(path: String, context: Int)
    suspend fun metadata(): Pair<String, String>
    suspend fun render(turns: List<PhoneTurn>): String
    suspend fun count(prompt: String): Int
    suspend fun generate(prompt: String, limit: Int, emit: suspend (String) -> Unit)

    /** Optional monotonic output generation receipt, in nanoseconds; absent if not measured. */
    suspend fun generateWithTiming(prompt: String, limit: Int, emit: suspend (String) -> Unit): Long? {
        generate(prompt, limit, emit)
        return null
    }
}

/** Keep the instructions and latest question. Drop whole older turns, never half a pair. */
internal object OfflinePrompt {
    fun context(total: Long): Int = if (total <= 8L * 1024 * 1024 * 1024) 2048 else 4096

    suspend fun prepare(engine: EngineSession, messages: List<ChatMessage>, context: Int, output: Int): String {
        val (name, template) = engine.metadata()
        val (system, chat) = messages.filterNot { it.comparison }.partition { it.role == MessageRole.SYSTEM }
        fun List<ChatMessage>.turns() = map { PhoneTurn(it.role.name.lowercase(), it.content) }
        val dialogue = chat.turns()
        val start = dialogue.indexOfFirst { it.role == "user" }
        if (start < 0 || dialogue.last().role != "user") throw PhoneFailure(PhoneIssue.FORMAT)
        // Stay well below Binder's shared transaction limit, including both UTF-16 strings and Bundle overhead.
        suspend fun attempt(from: Int, instructions: List<PhoneTurn>): String? {
            val selected = instructions + dialogue.subList(from, dialogue.size)
            if (selected.size > 128 || selected.sumOf { it.text.length.toLong() } > 40_000L) return null
            val prompt = if (template.isNotBlank()) engine.render(selected) else fallback(name, selected)
            if (prompt.length > 64_000) return null
            val used = engine.count(prompt)
            if (used < 1) throw PhoneFailure(PhoneIssue.FORMAT)
            return prompt.takeIf { used <= context - output }
        }
        // Binary search the oldest user turn that fits, counting with this model's actual tokenizer.
        val users = (start until dialogue.size).filter { dialogue[it].role == "user" }
        suspend fun fitting(instructions: List<PhoneTurn>): String? {
            var lo = 0
            var hi = users.lastIndex
            var best: String? = null
            while (lo <= hi) {
                val middle = lo + (hi - lo) / 2
                val prompt = attempt(users[middle], instructions)
                if (prompt == null) lo = middle + 1 else {
                    best = prompt
                    hi = middle - 1
                }
            }
            return best
        }
        fitting(system.turns())?.let { return it }
        // Only if even the latest turn did not fit: shorten Pagoda's own format examples.
        // Never trim the person's instructions, notes, PC-permission hint or latest question.
        val compact = system.map { m ->
            val builtIn = OrbitInstructions.DEFAULT_STYLE
            if (m.id == SystemPromptPolicy.MESSAGE_ID && m.correlationId == SystemPromptPolicy.MESSAGE_ID &&
                (m.content == builtIn || m.content.startsWith(builtIn + "\n\n")))
                m.copy(content = SHORT_FORMAT + m.content.substring(builtIn.length)) else m
        }
        if (compact != system) fitting(compact.turns())?.let { return it }
        throw PhoneFailure(PhoneIssue.TOO_LONG)
    }

    private const val SHORT_FORMAT = "Answer directly and state uncertainty. For requested exports use Markdown in <pdf> or JSON in <slides>/<sheets>. " +
        "Use offline visuals only (inline data, never a URL). No web addresses, storage or eval in visuals; no web, macros or array formulas in sheets. " +
        "Offer a follow-up with orbit.ask; never send it yourself."

    /** Missing metadata only. Never replace a supplied template with a guess. */
    fun fallback(name: String, turns: List<PhoneTurn>): String = when {
        name.contains("qwen", true) || name.contains("chatml", true) -> buildString {
            turns.forEach { append("<|im_start|>").append(it.role).append('\n').append(it.text).append("<|im_end|>\n") }
            append("<|im_start|>assistant\n")
        }
        Regex("llama[ ._-]*3", RegexOption.IGNORE_CASE).containsMatchIn(name) -> buildString {
            turns.forEach { append("<|start_header_id|>").append(it.role).append("<|end_header_id|>\n\n")
                .append(it.text).append("<|eot_id|>") }
            append("<|start_header_id|>assistant<|end_header_id|>\n\n")
        }
        name.contains("gemma", true) -> buildString {
            val system = turns.filter { it.role == "system" }.joinToString("\n\n") { it.text }
            turns.filterNot { it.role == "system" }.forEachIndexed { i, t ->
                append("<start_of_turn>").append(if (t.role == "assistant") "model" else "user").append('\n')
                if (i == 0 && system.isNotEmpty()) append(system).append("\n\n")
                append(t.text).append("<end_of_turn>\n")
            }
            append("<start_of_turn>model\n")
        }
        else -> throw PhoneFailure(PhoneIssue.FORMAT)
    }
}
