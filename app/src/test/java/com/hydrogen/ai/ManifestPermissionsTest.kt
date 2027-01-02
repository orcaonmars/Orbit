package com.hydrogen.ai

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Pagoda never reads messages or other apps. A library can add to the manifest too, so this looks at the merged one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ManifestPermissionsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val app = context.packageManager.getPackageInfo(
        context.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS
    )
    private val requested = app.requestedPermissions.orEmpty().toSet()
    private val guards = app.services.orEmpty().mapNotNull { it.permission } + app.receivers.orEmpty().mapNotNull { it.permission }

    @Test fun theMergedManifestIsTheOneRead() {
        assertTrue("android.permission.INTERNET" in requested)
        assertTrue("android.permission.BIND_QUICK_SETTINGS_TILE" in guards)
        assertTrue(app.services.orEmpty().any { it.name.startsWith("androidx.work.") })
    }

    @Test fun orbitAsksForNothingThatReadsMessagesOrOtherApps() {
        val never = listOf(
            "RECEIVE_SMS", "READ_SMS", "SEND_SMS", "RECEIVE_MMS", "RECEIVE_WAP_PUSH", "READ_CALL_LOG", "READ_CONTACTS",
            "SYSTEM_ALERT_WINDOW", "PACKAGE_USAGE_STATS", "QUERY_ALL_PACKAGES", "MANAGE_EXTERNAL_STORAGE",
            "REQUEST_INSTALL_PACKAGES", "INSTALL_PACKAGES"
        ).map { "android.permission.$it" }
        assertEquals(emptySet<String>(), requested intersect never.toSet())
    }

    @Test fun orbitHasNoNotificationListenerAccessibilityServiceOrDeviceAdmin() {
        val never = setOf(
            "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", "android.permission.BIND_ACCESSIBILITY_SERVICE",
            "android.permission.BIND_DEVICE_ADMIN", "android.permission.BIND_VPN_SERVICE", "android.permission.BIND_INPUT_METHOD"
        )
        assertEquals(emptyList<String>(), guards.filter { it in never })
    }
}
