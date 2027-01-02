package com.hydrogen.ai.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Bundle
import androidx.core.net.toUri
import com.hydrogen.ai.model.ProviderPresets

/**
 * Opens [url] in a Custom Tab, so closing the page comes straight back to Pagoda. A browser without Custom Tabs ignores
 * the extra and opens the page as usual. False when nothing on the phone can open it.
 */
internal fun openWebPage(context: Context, url: String): Boolean {
    val intent = Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
        // This one extra, even empty, is what asks for a Custom Tab, so Pagoda needs no library for it.
        .putExtras(Bundle().apply { putBinder(CUSTOM_TAB_SESSION, null) })
    if (generateSequence(context) { (it as? ContextWrapper)?.baseContext }.none { it is Activity }) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    // No browser, or one that a work profile or parental control blocks.
    return try { context.startActivity(intent); true } catch (_: RuntimeException) { false }
}

internal const val CUSTOM_TAB_SESSION = "android.support.customtabs.extra.SESSION"

/** The key or keys in copied text, one per line, or null when it reads like something else, such as a message or a link. */
internal fun copiedKeys(text: String): String? = ProviderPresets.splitPastedKeys(text)
    .takeIf { keys -> keys.isNotEmpty() && keys.all { it.length >= SHORTEST_KEY && "://" !in it } }
    ?.joinToString("\n")

/** Every service in the list hands out longer keys than this. Anything shorter can still be typed in. */
private const val SHORTEST_KEY = 16
