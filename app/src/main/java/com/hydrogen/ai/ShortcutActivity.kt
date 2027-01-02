package com.hydrogen.ai

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.core.net.toUri
import com.hydrogen.ai.model.QuickAction
import java.util.UUID

/**
 * Launchers apply CLEAR_TASK to static shortcuts. Keep that in an empty-affinity activity so
 * sending, editing and the back stack in Pagoda's own task are untouched.
 */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            val action = intent?.action
            QuickAction.fromIntentAction(action)?.takeIf { it.intentAction == action }?.let {
                startActivity(QuickActionIntents.forward(this, it))
            }
        }
        finish()
    }
}

/** Widget, tile and launcher actions enter through the same private trampoline. */
internal object QuickActionIntents {
    private const val HANDOFF_URI = "orbit-shortcut://open/"
    private const val MAX_AGE_MS = 15_000L
    private const val CAPACITY = 8
    private const val REUSE_TASK = Intent.FLAG_ACTIVITY_NEW_TASK or
        Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP

    private data class Handoff(val action: QuickAction, val issuedAt: Long)
    private val handoffs = LinkedHashMap<String, Handoff>()

    fun entry(context: Context, action: QuickAction): Intent =
        Intent(context, ShortcutActivity::class.java).setAction(action.intentAction)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    @Synchronized fun forward(context: Context, action: QuickAction): Intent {
        val token = UUID.randomUUID().toString()
        handoffs[token] = Handoff(action, SystemClock.elapsedRealtime())
        while (handoffs.size > CAPACITY) handoffs.remove(handoffs.keys.first())
        return Intent(context, MainActivity::class.java).setAction(action.intentAction)
            .setData((HANDOFF_URI + token).toUri()).addFlags(REUSE_TASK)
    }

    /** A forged or replayed intent to the exported activity cannot open the mic or the camera. */
    @Synchronized fun take(intent: Intent?): QuickAction? {
        if (intent?.action == QuickAction.SYSTEM_ASSIST) return QuickAction.NEW_CHAT
        val raw = intent?.dataString ?: return null
        if (!raw.startsWith(HANDOFF_URI) || raw.length != HANDOFF_URI.length + 36) return null
        val token = raw.removePrefix(HANDOFF_URI)
        val handoff = handoffs[token] ?: return null
        if (handoff.action.intentAction != intent.action || SystemClock.elapsedRealtime() - handoff.issuedAt >= MAX_AGE_MS) {
            return null
        }
        handoffs.remove(token)
        return handoff.action
    }
}
