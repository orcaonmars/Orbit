package com.hydrogen.ai.data

import android.content.Context
import androidx.core.content.edit
import com.hydrogen.ai.model.AccentId
import com.hydrogen.ai.model.AppearancePrefs
import com.hydrogen.ai.model.ThemeMode

/** Theme choices live in their own small file, apart from provider settings and secrets. */
class AppearanceStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("hydrogen_appearance", Context.MODE_PRIVATE)

    fun load(): AppearancePrefs {
        val values = prefs.all
        return AppearancePrefs.parseStoredValues(
            themeMode = values[KEY_MODE] ?: values[KEY_FIRST_MODE] ?: firstMode(),
            accent = values[KEY_ACCENT] ?: values[KEY_FIRST_ACCENT] ?: firstAccent(),
            pureBlack = values[KEY_PURE_BLACK],
            haptics = values[KEY_HAPTICS],
            followUpQuestions = values[KEY_FOLLOW_UPS],
            voiceFullScreen = values[KEY_VOICE_FULL_SCREEN]
        )
    }

    /**
     * The theme of a phone where nobody chose one: Night when Pagoda is new here, and the phone's own theme when an
     * older version already ran, because that is what its owner has been seeing. Kept, so a later update changes nothing.
     */
    private fun firstMode(): String {
        val mode = (if (updated()) ThemeMode.SYSTEM else AppearancePrefs().themeMode).name
        prefs.edit { putString(KEY_FIRST_MODE, mode) }
        return mode
    }

    /** The same for the accent. */
    private fun firstAccent(): String {
        val accent = (if (updated()) AccentId.BEFORE else AccentId.DEFAULT).name
        prefs.edit { putString(KEY_FIRST_ACCENT, accent) }
        return accent
    }

    private fun updated(): Boolean {
        val installed = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        return installed != null && installed.lastUpdateTime > installed.firstInstallTime
    }

    fun save(value: AppearancePrefs) {
        // Only a changed accent is a choice. Saving it with every other setting would pin the default for good.
        val accentChosen = value.accent != load().accent
        prefs.edit {
            putString(KEY_MODE, value.themeMode.name)
            if (accentChosen) putString(KEY_ACCENT, value.accent.name)
            putBoolean(KEY_PURE_BLACK, value.pureBlack)
            putBoolean(KEY_HAPTICS, value.haptics)
            putBoolean(KEY_FOLLOW_UPS, value.followUpQuestions)
            putBoolean(KEY_VOICE_FULL_SCREEN, value.voiceFullScreen)
        }
    }

    private companion object {
        const val KEY_MODE = "theme_mode"
        const val KEY_FIRST_MODE = "first_theme_mode"
        const val KEY_ACCENT = "accent"
        const val KEY_FIRST_ACCENT = "first_accent"
        const val KEY_PURE_BLACK = "pure_black"
        const val KEY_HAPTICS = "haptics"
        const val KEY_FOLLOW_UPS = "follow_up_questions"
        const val KEY_VOICE_FULL_SCREEN = "voice_full_screen"
    }
}
