package com.hydrogen.ai.model

/**
 * A program on the paired PC that runs models. Pagoda Desktop talks to it, so the phone never learns or dials an
 * address: [url] only names the program inside a saved connection.
 */
enum class PcServer(val id: String, val title: String) {
    LM_STUDIO("lmstudio", "LM Studio"),
    OLLAMA("ollama", "Ollama");

    val url: String get() = "pc://$id"

    companion object {
        fun ofId(id: String): PcServer? = entries.firstOrNull { it.id == id }
        fun ofUrl(url: String): PcServer? = url.trim().trimEnd('/').let { plain -> entries.firstOrNull { it.url == plain } }
    }
}
