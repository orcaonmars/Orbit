package com.hydrogen.ai.model

/** What stands in for the model name in chats imported from another app. Orbit never sent those requests. */
internal object ImportedChats {
    const val CHATGPT = "ChatGPT"
    const val CLAUDE = "Claude"
    const val DESKTOP = "Orbit Desktop"
    const val RIKKAHUB = "RikkaHub"
    const val KELIVO = "Kelivo"
    const val CHATBOX = "Chatbox"
    const val CHERRY = "Cherry Studio"
    val SOURCES = setOf(CHATGPT, CLAUDE, DESKTOP, RIKKAHUB, KELIVO, CHATBOX, CHERRY)
}
