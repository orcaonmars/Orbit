package com.hydrogen.ai.model

/** The words Orbit adds around a chat or answer that is shared or saved. The defaults are the English copy. */
data class ShareWords(
    val question: String = "Q: ",
    val answer: String = "A: ",
    val shortened: String = "… (shortened)",
    val untitled: String = "Orbit chat",
    val exported: String = "Exported from Orbit, model: ",
    val you: String = "You",
    val assistant: String = "Assistant",
    val attachments: String = "Attachments: ",
    val attachment: String = "attachment",
    val separator: String = ", ",
    val failed: String = "(request failed)",
    val cancelled: String = "(cancelled; partial output)",
    val inProgress: String = "(response still in progress)",
    val sources: String = "Sources"
)
