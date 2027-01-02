package com.hydrogen.ai.model

/** The words Pagoda adds around a chat or answer that is shared or saved. The defaults are the English copy. */
data class ShareWords(
    val question: String = "Q: ",
    val answer: String = "A: ",
    val shortened: String = "… (shortened)",
    val untitled: String = "Pagoda chat",
    val exported: String = "Exported from Pagoda, model: ",
    val you: String = "You",
    val assistant: String = "Assistant",
    val attachments: String = "Attachments: ",
    val attachment: String = "attachment",
    val separator: String = ", ",
    val failed: String = "(request failed)",
    val cancelled: String = "(cancelled; partial output)",
    val inProgress: String = "(reply still in progress)",
    val sources: String = "Sources"
)
