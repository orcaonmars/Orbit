package com.hydrogen.ai

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.hydrogen.ai.model.ShareIntentParser

/**
 * "Ask Pagoda" in the menu of selected text. It hands the words to the chat the way a share does, so they only land in the
 * message box. The selection itself is never changed.
 */
class ProcessTextActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) selectedText(intent)?.let { words ->
            startActivity(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, words)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        finish()
    }

    private companion object {
        /** One character over the limit, so the chat can still tell that the selection was cut. */
        const val LIMIT = ShareIntentParser.MAX_SHARED_TEXT_CHARS + 1

        /** The extras come from another app: a malformed parcel must not crash Pagoda. */
        fun selectedText(intent: Intent?): String? = runCatching {
            intent?.takeIf { it.action == Intent.ACTION_PROCESS_TEXT }
                ?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.take(LIMIT)?.toString()?.takeIf(String::isNotBlank)
        }.getOrNull()
    }
}
