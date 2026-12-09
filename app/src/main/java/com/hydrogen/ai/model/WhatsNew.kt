package com.hydrogen.ai.model

/**
 * The "What's new" sheet shown once after updating from an older Orbit. A fresh install has nothing to compare with,
 * so it never sees the sheet; the version is simply recorded. Copy follows the house rules: plain words, short lines,
 * no exclamation marks, no em dashes. Rewrite [TITLE] and [ITEMS] whenever versionCode goes up, or the next update
 * would show these notes again.
 */
object WhatsNew {
    data class Item(val title: String, val body: String)

    const val TITLE = "What's new in Orbit 1.0"
    const val SUBTITLE = "Your chats, notes and settings came with you."
    const val DONE = "Start chatting"

    val ITEMS: List<Item> = listOf(
        Item("Reply recovery", "Keep partial replies after a connection failure, stop promptly and retry the same turn."),
        Item("Chat history", "Large histories use less memory. Damaged or newer files stay protected from ordinary saves."),
        Item("Context and providers", "The context meter follows the send budget, and Google model discovery follows additional pages."),
        Item("Unsent drafts", "Normal chat drafts and staged files return after a restart. Temporary drafts stay off disk."),
        Item("Clearer reading", "More readable theme colors and full completed replies in accessibility labels.")
    )

    /**
     * True when this phone last ran an older Orbit. [lastSeenVersion] is 0 when no version was ever recorded, which
     * is either a fresh install or Orbit 0.1 (it recorded none); [hadSavedData] tells them apart.
     */
    fun shouldShow(lastSeenVersion: Int, currentVersion: Int, hadSavedData: Boolean): Boolean =
        lastSeenVersion < currentVersion && (lastSeenVersion > 0 || hadSavedData)
}
