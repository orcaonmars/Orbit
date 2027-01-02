package com.hydrogen.ai

import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.hydrogen.ai.model.QuickAction

/**
 * "Ask Pagoda" Quick Settings tile: one swipe and tap from anywhere opens a fresh chat with the
 * keyboard up. On a locked phone it asks for unlock first, so chats are never shown over the keyguard.
 */
class QuickChatTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { openNewChat() } else openNewChat()
    }

    private fun openNewChat() {
        val intent = QuickActionIntents.entry(this, QuickAction.NEW_CHAT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
        } else {
            @Suppress("DEPRECATION")
            @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated") // gated to API < 34 above
            startActivityAndCollapse(intent)
        }
    }
}
