package com.hydrogen.ai.model

/**
 * The "What's new" sheet shown once after updating from an older Orbit. A fresh install has nothing to compare with,
 * so it never sees the sheet; the version is simply recorded. Copy follows the house rules: plain words, short lines,
 * no exclamation marks, no em dashes. Rewrite [TITLE] and [ITEMS] whenever versionCode goes up, or the next update
 * would show these notes again.
 */
object WhatsNew {
    data class Item(val title: String, val body: String)

    const val TITLE = "What's new in Orbit 1.1"
    const val SUBTITLE = "Your chats, notes and settings stay as they were."
    const val DONE = "Start chatting"

    val ITEMS: List<Item> = listOf(
        Item("Web search", "OpenAI chats can search the web, with sources under each reply."),
        Item("Many photos", "Send hundreds of photos in one message. Orbit reads them in parts and shows the progress."),
        Item("Adding a service", "Pick a service, paste its key, then choose a model."),
        Item("Reply length", "Services that limit reply length show the limit in plain words."),
        Item("Settings", "Accent color can follow your wallpaper. Haptics can be turned off.")
    )

    /**
     * True when this phone last ran an older Orbit. [lastSeenVersion] is 0 when no version was ever recorded, which
     * is either a fresh install or Orbit 0.1 (it recorded none); [hadSavedData] tells them apart.
     */
    fun shouldShow(lastSeenVersion: Int, currentVersion: Int, hadSavedData: Boolean): Boolean =
        lastSeenVersion < currentVersion && (lastSeenVersion > 0 || hadSavedData)
}
