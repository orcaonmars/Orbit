package com.hydrogen.ai.model

/** What stands in for the model name in chats imported from another app. Orbit never sent those requests. */
internal object ImportedChats {
    const val CHATGPT = "ChatGPT"
    const val DESKTOP = "Orbit Desktop"
    val SOURCES = setOf(CHATGPT, DESKTOP)
}
