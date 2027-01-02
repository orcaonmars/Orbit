package com.hydrogen.ai.model

/** What stands in for the model name in chats imported from another app. Pagoda never sent those requests. */
internal object ImportedChats {
    const val CHATGPT = "ChatGPT"
    const val CLAUDE = "Claude"
    const val DESKTOP = "Pagoda Desktop"
    /** The name it had when older chats were imported. */
    const val OLD_DESKTOP = "Orbit Desktop"
    const val RIKKAHUB = "RikkaHub"
    const val KELIVO = "Kelivo"
    const val CHATBOX = "Chatbox"
    const val CHERRY = "Cherry Studio"
    val SOURCES = setOf(CHATGPT, CLAUDE, DESKTOP, OLD_DESKTOP, RIKKAHUB, KELIVO, CHATBOX, CHERRY)
}
