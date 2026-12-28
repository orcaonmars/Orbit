package com.hydrogen.ai.model

/**
 * Short, human-friendly model label for the top bar: drops publisher/folder prefixes
 * ("local-private/gemma-3" -> "gemma-3", "models/gemini-2.5-flash" -> "gemini-2.5-flash")
 * and Ollama's default ":latest" tag. Never throws; blank ids read as "Choose a model".
 */
object ModelDisplayName {
    const val PLACEHOLDER = "Choose a model"
    const val MAX_CHARS = 48

    fun of(modelId: String): String {
        val raw = lastName(modelId) ?: return PLACEHOLDER
        return cap(raw)
    }

    /** The untruncated last path segment without Ollama's ":latest" tag (any case); null for a blank id. */
    private fun lastName(modelId: String): String? {
        val trimmed = modelId.trim { it.isWhitespace() || it == '/' || it == '\\' }
        if (trimmed.isEmpty()) return null
        val lastSegment = trimmed.substringAfterLast('/').substringAfterLast('\\').trim().ifEmpty { trimmed }
        return lastSegment.replace(LATEST_TAG, "").trim().ifEmpty { lastSegment }
    }

    /**
     * Title-style name for labels: "local-private/gemma-4-26b-a4b-it" -> "Gemma 4 26B A4B",
     * "gemini-2.5-flash" -> "Gemini 2.5 Flash", "qwen2.5:7b-instruct-q4_K_M" -> "Qwen2.5 7B",
     * "claude-3-5-sonnet-20241022" -> "Claude 3.5 Sonnet", "gpt-4o-mini" -> "GPT-4o Mini".
     * Drops build noise (instruct/it/chat, quantization, file formats, dates). Pickers keep showing the full id.
     */
    fun friendly(modelId: String): String {
        val raw = friendlyRaw(modelId) ?: return PLACEHOLDER
        return cap(raw)
    }

    /**
     * The [friendly] name for answers shown one under the other, unless a different model among [others] would get the
     * same one ("qwen2.5:7b-q4_0" and "qwen2.5:7b-q8_0"). Then it is the longer [of] name, which tells them apart.
     */
    fun friendlyAmong(modelId: String, others: Collection<String>): String {
        val name = friendly(modelId)
        return if (others.any { it != modelId && friendly(it) == name }) of(modelId) else name
    }

    /** Friendly name computed from the untruncated id; [cap] is applied only by the callers. */
    private fun friendlyRaw(modelId: String): String? {
        val base = lastName(modelId) ?: return null
        // Quantization tags contain underscores ("q4_K_M"), so drop noise before splitting on "_".
        // A trailing Google revision ("-001", "-002") is noise too, but only as the very last token.
        // A model file extension (".gguf") goes first so the end-anchored patterns can still match.
        val tokens = base.replace(FILE_EXTENSION, "").replace(DATE_SUFFIX, "").replace(MONTH_DAY_END, "").replace(REVISION_END, "")
            .split('-', ':', ' ')
            .filter { !NOISE.matches(it.lowercase()) }
            .flatMap { it.split('_') }
            .filter { it.isNotEmpty() && !NOISE.matches(it.lowercase()) }
            .toMutableList()
        if (tokens.isEmpty()) return base
        // "3-5" in "claude-3-5-sonnet" is version 3.5.
        var i = 0
        while (i < tokens.size - 1) {
            if (SINGLE_DIGIT.matches(tokens[i]) && SINGLE_DIGIT.matches(tokens[i + 1])) {
                tokens[i] = tokens[i] + "." + tokens.removeAt(i + 1)
            }
            i++
        }
        val words = tokens.map(::formatToken).toMutableList()
        // OpenAI style keeps the hyphen: "GPT-4o", "GPT-OSS", "ChatGPT-4o".
        if (words.size >= 2 && (words[0] == "GPT" || words[0] == "ChatGPT")) {
            val head = words[0] + "-" + words[1]
            words.subList(0, 2).clear()
            words.add(0, head)
        }
        return words.joinToString(" ")
    }

    /**
     * Compact label for places that already show the service, such as the composer's model chip: the friendly name
     * without its leading family word when what is left still names the model ("Gemini 2.5 Flash" -> "2.5 Flash",
     * "Claude Sonnet 4.5" -> "Sonnet 4.5"). Numbered or sized ids keep their family ("Gemma 4 26B A4B",
     * "Qwen2.5 7B", "Llama 3.1 8B") because a leftover size alone would not say which model it is.
     */
    fun short(modelId: String): String {
        val full = friendlyRaw(modelId) ?: return PLACEHOLDER
        val words = full.split(' ')
        if (words.size < 3) return cap(full)
        val head = words.first()
        // "GPT-4o", "Qwen2.5" and "o3" carry the model's name in the first word itself, so it stays.
        if (head.isEmpty() || !head.all(Char::isLetter)) return cap(full)
        val rest = words.drop(1)
        // The shorthand has to keep naming the model: a version, or a variant word such as "Flash" or "Sonnet".
        val versionLeads = rest.first().let { word -> word.any(Char::isLetter) || word.contains('.') }
        val variantWord = rest.any { word -> word.none(Char::isDigit) && word.any(Char::isLetter) }
        if (!versionLeads || !variantWord) return cap(full)
        return cap(rest.joinToString(" "))
    }

    private fun formatToken(token: String): String {
        val lower = token.lowercase()
        BRANDS[lower]?.let { return it }
        return when {
            // Mixture-of-experts sizes: "8x7b" -> "8x7B" (the multiplier stays lowercase).
            MOE_SIZE.matches(lower) -> lower.substringBefore('x') + "x" + lower.substringAfter('x').uppercase()
            SIZE.matches(lower) || ACTIVE_SIZE.matches(lower) -> token.uppercase()
            OPENAI_REASONING.matches(lower) -> lower
            SHORT_CODE.matches(lower) -> token.uppercase()
            token.first().isLetter() -> token.first().uppercase() + token.drop(1)
            else -> token
        }
    }

    /** At most [MAX_CHARS] chars; never ends on a lone high surrogate before the ellipsis. */
    private fun cap(text: String): String {
        if (text.length <= MAX_CHARS) return text
        var cut = MAX_CHARS - 1
        if (text[cut - 1].isHighSurrogate()) cut--
        return text.take(cut) + "…"
    }

    private val LATEST_TAG = Regex(""":latest$""", RegexOption.IGNORE_CASE)
    private val FILE_EXTENSION = Regex("""\.(gguf|ggml)$""", RegexOption.IGNORE_CASE)
    private val REVISION_END = Regex("""-00\d$""")
    private val MOE_SIZE = Regex("""\d+x\d+(\.\d+)?b""")
    private val DATE_SUFFIX = Regex("""[-_: ](20\d\d-?\d\d-?\d\d)(?=$|[-_:])""")
    private val NOISE = Regex(
        """it|instruct|chat|hf|gguf|ggml|mlx|awq|gptq|exl2|latest|preview|(i?q\d(_[a-z0-9]+)*)|((fp|bf)16)|fp8|\d+bit"""
    )
    private val MONTH_DAY_END = Regex("""-\d\d-\d\d$""")
    private val SINGLE_DIGIT = Regex("""\d""")
    private val SIZE = Regex("""\d+(\.\d+)?[bmk]""")
    private val ACTIVE_SIZE = Regex("""[ae]\d+(\.\d+)?b""")
    private val OPENAI_REASONING = Regex("""o\d""")
    private val SHORT_CODE = Regex("""[a-z]\d""")
    private val BRANDS = mapOf(
        "gpt" to "GPT", "chatgpt" to "ChatGPT", "oss" to "OSS", "deepseek" to "DeepSeek", "olmo" to "OLMo", "smollm" to "SmolLM",
        "internlm" to "InternLM", "glm" to "GLM", "lfm" to "LFM", "vl" to "VL", "moe" to "MoE",
        // Plain acronyms that otherwise come out as "Qa" or "Ai".
        "qa" to "QA", "ai" to "AI", "llm" to "LLM", "api" to "API", "ocr" to "OCR", "tts" to "TTS"
    )
}
