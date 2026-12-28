package com.hydrogen.ai.data

import android.content.Context
import androidx.core.content.edit

/** Whether the start screen still offers to pair a PC. Hiding the row or pairing once moves it to the chat list. */
class StartScreenStore(context: Context) {
    private val prefs = context.getSharedPreferences("orbit_start_screen", Context.MODE_PRIVATE)

    fun offersPairing(): Boolean = !prefs.getBoolean(KEY, false)

    fun stopOfferingPairing() = prefs.edit { putBoolean(KEY, true) }

    private companion object {
        const val KEY = "pairing_moved"
    }
}
