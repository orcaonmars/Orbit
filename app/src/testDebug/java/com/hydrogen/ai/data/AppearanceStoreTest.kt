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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The default accent moved from Sun to Signal. Nobody who chose an accent, or was used to one, may lose it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppearanceStoreTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val saved = context.getSharedPreferences("hydrogen_appearance", Context.MODE_PRIVATE)
    private val store = AppearanceStore(context)

    @Test fun aNewInstallGetsSignalAndKeepsItAfterItsFirstUpdate() {
        installed(first = 1_000, updated = 1_000)
        assertEquals(AppearancePrefs(accent = AccentId.SIGNAL), store.load())
        installed(first = 1_000, updated = 9_000)
        assertEquals(AppearancePrefs(ThemeMode.DARK, AccentId.SIGNAL), AppearanceStore(context).load())
    }

    @Test fun aPhoneUpdatedFromAnOlderVersionKeepsTheAccentItShowed() {
        installed(first = 1_000, updated = 9_000)
        assertEquals("Nobody chose an accent, and 1.1 showed Sun", AccentId.SUN, store.load().accent)
        store.save(store.load().copy(haptics = false))
        assertFalse(saved.contains("accent"))
        assertEquals(AccentId.SUN, store.load().accent)
    }

    @Test fun aNewInstallIsNightAndStaysNightAfterItsFirstUpdate() {
        installed(first = 1_000, updated = 1_000)
        assertEquals(ThemeMode.DARK, store.load().themeMode)
        installed(first = 1_000, updated = 9_000)
        assertEquals(ThemeMode.DARK, AppearanceStore(context).load().themeMode)
    }

    @Test fun aPhoneUpdatedFromAnOlderVersionKeepsItsTheme() {
        installed(first = 1_000, updated = 9_000)
        assertEquals("Nobody chose a theme, so Pagoda goes on following the phone", ThemeMode.SYSTEM, store.load().themeMode)
        store.save(store.load().copy(haptics = false))
        assertEquals(ThemeMode.SYSTEM, store.load().themeMode)
    }

    @Test fun aSavedThemeIsNeverReplaced() {
        for (first in listOf(1_000L, 9_000L)) for (mode in ThemeMode.entries) {
            installed(first, updated = 9_000)
            saved.edit().clear().putString("theme_mode", mode.name).apply()
            assertEquals(mode, store.load().themeMode)
        }
    }

    private fun installed(first: Long, updated: Long) {
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).apply {
            firstInstallTime = first
            lastUpdateTime = updated
        }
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
