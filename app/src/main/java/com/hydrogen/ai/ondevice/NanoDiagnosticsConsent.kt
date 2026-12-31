package com.hydrogen.ai.ondevice

import android.content.Context

/** A check is a user action. Opening a screen or detecting the system package is not consent. */
internal object NanoDiagnosticsConsent {
    private const val KEY = "nano_diagnostics_consent_v1"
    private fun store(context: Context) =
        context.applicationContext.getSharedPreferences("orbit_phone_load", Context.MODE_PRIVATE)

    fun granted(context: Context) = store(context).getBoolean(KEY, false)

    /** Called off the UI thread, after showing the diagnostics notice. */
    fun allow(context: Context): Boolean {
        val prefs = store(context)
        if (prefs.getBoolean(KEY, false)) return true
        val saved = prefs.edit().putBoolean(KEY, true).commit()
        if (!saved) prefs.edit().remove(KEY).apply()
        return saved
    }
}
