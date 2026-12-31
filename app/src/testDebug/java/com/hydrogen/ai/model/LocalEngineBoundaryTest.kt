package com.hydrogen.ai.model

import android.content.pm.ServiceInfo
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
        assertTrue("The engine must not inherit app permissions", entry.flags and ServiceInfo.FLAG_ISOLATED_PROCESS != 0)
        assertEquals(app.packageName + ":engine", entry.processName)
        assertTrue(app.assets.open("licenses/llama-cpp.txt").bufferedReader().use { it.readText() }
            .contains("Permission is hereby granted"))
    }
}
