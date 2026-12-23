package com.hydrogen.ai.data

import android.content.Context
import androidx.core.content.edit
import com.hydrogen.ai.model.AppearancePrefs

/** Theme choices live in their own small file, apart from provider settings and secrets. */
class AppearanceStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("hydrogen_appearance", Context.MODE_PRIVATE)

    fun load(): AppearancePrefs {
        val values = prefs.all
        return AppearancePrefs.parseStoredValues(
            themeMode = values[KEY_MODE],
            accent = values[KEY_ACCENT],
            pureBlack = values[KEY_PURE_BLACK],
            haptics = values[KEY_HAPTICS],
            followUpQuestions = values[KEY_FOLLOW_UPS]
        )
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
        }
    }

    private companion object {
        const val KEY_MODE = "theme_mode"
        const val KEY_ACCENT = "accent"
        const val KEY_PURE_BLACK = "pure_black"
        const val KEY_HAPTICS = "haptics"
        const val KEY_FOLLOW_UPS = "follow_up_questions"
    }
}
