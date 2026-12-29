package com.hydrogen.ai.model

import android.content.ComponentName
import com.orbit.engine.LocalEngineService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocalEngineBoundaryTest {
    @Test fun theInstalledEngineIsPrivateAndRunsOutsideTheChatProcess() {
        val app = RuntimeEnvironment.getApplication()
        val entry = app.packageManager.getServiceInfo(ComponentName(app, LocalEngineService::class.java), 0)
        assertFalse(entry.exported)
        assertEquals(app.packageName + ":engine", entry.processName)
        assertTrue(app.assets.open("licenses/llama-cpp.txt").bufferedReader().use { it.readText() }
            .contains("Permission is hereby granted"))
    }
}
