package com.hydrogen.ai.data

import android.content.Context
import com.hydrogen.ai.model.AccentId
import com.hydrogen.ai.model.AppearancePrefs
import com.hydrogen.ai.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The default accent moved from Sun to Tide. Nobody who chose an accent may lose it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppearanceStoreTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val saved = context.getSharedPreferences("hydrogen_appearance", Context.MODE_PRIVATE)
    private val store = AppearanceStore(context)

    @Test fun aPhoneThatNeverSavedAnAccentGetsTide() {
        assertEquals(AppearancePrefs(accent = AccentId.TIDE), store.load())
        saved.edit().putString("theme_mode", "DARK").apply()
        assertEquals(AppearancePrefs(ThemeMode.DARK, AccentId.TIDE), store.load())
    }

    @Test fun everySavedAccentStays() {
        for (accent in AccentId.values()) {
            saved.edit().putString("accent", accent.name).apply()
            assertEquals(accent, store.load().accent)
            store.save(store.load().copy(pureBlack = true))
            assertEquals(accent, store.load().accent)
        }
        saved.edit().putString("accent", "HYDROGEN").apply()
        assertEquals("The first default, saved by an old version, is still Sun", AccentId.SUN, store.load().accent)
    }

    @Test fun onlyChangingTheAccentSavesOne() {
        store.save(AppearancePrefs(themeMode = ThemeMode.DARK))
        assertFalse(saved.contains("accent"))
        store.save(store.load().copy(accent = AccentId.SUN))
        assertEquals("SUN", saved.getString("accent", null))
        store.save(store.load().copy(accent = AccentId.TIDE))
        assertEquals("TIDE", saved.getString("accent", null))
    }
}
