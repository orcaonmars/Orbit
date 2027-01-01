package com.hydrogen.ai.network

import android.app.Application
import android.content.Context
import com.hydrogen.ai.data.LocalDataCleanup
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NanoSpeedPrivacyTest {
    @Test fun deleteLocalDataRemovesTheSavedRateWithoutChangingConsentOrCrashGuards() {
        val context = RuntimeEnvironment.getApplication()
        val preferences = context.getSharedPreferences("orbit_phone_load", Context.MODE_PRIVATE)
        val digest = "ab".repeat(32)
        assertTrue(preferences.edit().putBoolean("nano_diagnostics_consent_v1", true)
            .putInt(digest, 4096).commit())
        assertTrue(PhoneModelSpeedTest.recordNano(context, 4.5))
        assertEquals(4.5, PhoneModelSpeedTest.measuredNano(context)!!, 0.0)

        // The same deletion entry point used from the privacy sheet.
        LocalDataCleanup.deleteScreenFiles(context.filesDir, context.cacheDir)

        assertNull(PhoneModelSpeedTest.measuredNano(context))
        assertTrue(preferences.getBoolean("nano_diagnostics_consent_v1", false))
        assertEquals(4096, preferences.getInt(digest, 0))
    }

    @Test fun oldPreferenceIsDiscardedWithoutResurrectingAStaleRate() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("orbit_phone_load", Context.MODE_PRIVATE)
        assertTrue(prefs.edit().putBoolean("nano_diagnostics_consent_v1", true)
            .putLong("nano_words_per_second_v1", 99.0.toBits()).commit())
        assertNull(PhoneModelSpeedTest.measuredNano(context))
        assertFalse(prefs.contains("nano_words_per_second_v1"))
        assertTrue(prefs.getBoolean("nano_diagnostics_consent_v1", false))

        assertTrue(PhoneModelSpeedTest.recordNano(context, 6.5))
        assertEquals(6.5, com.hydrogen.ai.model.offline.ModelStore(context.filesDir).nanoWordsPerSecond()!!, 0.0)
        assertEquals(6.5, PhoneModelSpeedTest.measuredNano(context)!!, 0.0)
        // A stale preference cannot override a newer sample. The privacy action also removes this legacy entry.
        assertTrue(prefs.edit().putLong("nano_words_per_second_v1", 101.0.toBits()).commit())
        PhoneModelSpeedTest.discardLegacyNanoRate(context)
        LocalDataCleanup.deleteScreenFiles(context.filesDir, context.cacheDir)
        assertNull(com.hydrogen.ai.model.offline.ModelStore(context.filesDir).nanoWordsPerSecond())
        assertFalse(prefs.contains("nano_words_per_second_v1"))
        assertTrue(prefs.getBoolean("nano_diagnostics_consent_v1", false))
    }
}
