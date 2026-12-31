package com.hydrogen.ai.update

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class UpdateCheckTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val prefs get() = app.getSharedPreferences(UpdateCheck.PREFS, Context.MODE_PRIVATE)
    private var now = 1_800_000_000_000L
    private var calls = 0
    private var reply: () -> String? = { "v1.3.0" }
    private val shown = mutableListOf<String>()
    private var canShow = true

    /** A new one each time, as after Orbit was closed. */
    private fun updates() = UpdateCheck(prefs, "1.2.0", { now }, { calls++; reply() }) { if (canShow) shown += it; canShow }

    @Test fun nothingIsAskedOfGitHubBeforeAYesOrAfterANo() = runBlocking {
        val updates = updates()
        assertNull(updates.state.value.allowed)
        updates.checkIfDue()
        updates.allow(false)
        updates.checkIfDue()
        assertEquals(false, updates().state.value.allowed)
        now += 30 * DAY
        updates().checkIfDue()
        assertEquals(0, calls)
        assertTrue(shown.isEmpty())
    }

    @Test fun theQuestionWaitsForThreeRepliesAndASecondOpening() {
        updates().opened()
        assertFalse(updates().mayAsk(3))
        updates().opened()
        assertFalse(updates().mayAsk(2))
        assertTrue(updates().mayAsk(3))
        repeat(9) { updates().opened() }
        // Only what the question needs is kept.
        assertEquals(2, prefs.getInt("opens", 0))
        updates().allow(false)
        assertFalse(updates().mayAsk(3))
    }

    @Test fun androidIsAskedForNotificationsOnceAndOnlyAboutANewVersion() = runBlocking {
        assertFalse(updates().takePermissionRequest())
        updates().allow(true)
        assertFalse(updates().takePermissionRequest())
        updates().checkIfDue()
        assertTrue(updates().takePermissionRequest())
        assertFalse(updates().takePermissionRequest())
    }

    @Test fun turningItOffStopsLaterChecks() = runBlocking {
        updates().apply { allow(true); checkIfDue() }
        now += DAY
        updates().apply { allow(false); checkIfDue() }
        assertEquals(1, calls)
    }

    @Test fun oneRequestADayEvenWhenItFailsOrOrbitRestarts() = runBlocking {
        reply = { throw IOException("offline") }
        updates().apply { allow(true); checkIfDue(); checkIfDue() }
        now += DAY - 1
        updates().checkIfDue()
        assertEquals(1, calls)
        now += 1
        reply = { "v1.3.0" }
        updates().checkIfDue()
        assertEquals(2, calls)
        assertEquals(listOf("1.3.0"), shown)
    }

    @Test fun aClockSetBackDoesNotStopTheChecks() = runBlocking {
        updates().apply { allow(true); checkIfDue() }
        now -= 400 * DAY
        updates().apply { checkIfDue(); checkIfDue() }
        assertEquals(2, calls)
    }

    @Test fun eachNewVersionIsAnnouncedOnce() = runBlocking {
        updates().apply { allow(true); checkIfDue() }
        now += DAY
        updates().checkIfDue()
        assertEquals(listOf("1.3.0"), shown)
        now += DAY
        reply = { "v1.4.0" }
        updates().checkIfDue()
        assertEquals(listOf("1.3.0", "1.4.0"), shown)
    }

    @Test fun aNotificationThatCouldNotBeShownIsShownLaterWithoutAnotherRequest() = runBlocking {
        canShow = false
        val updates = updates()
        updates.allow(true)
        updates.checkIfDue()
        assertEquals("1.3.0", updates.state.value.available)
        canShow = true
        updates.announce()
        assertEquals(listOf("1.3.0"), shown)
        assertEquals(1, calls)
    }

    @Test fun theSameOrAnOlderVersionSaysNothingAndAnUpdateClearsTheRow() = runBlocking {
        for (tag in listOf("v1.2.0", "v1.1.0", "v2.0.0-alpha", "latest", "")) {
            reply = { tag }
            updates().apply { allow(true); checkIfDue(); assertNull(tag, state.value.available) }
            now += DAY
        }
        assertTrue(shown.isEmpty())
        reply = { "v1.3.0" }
        updates().checkIfDue()
        val afterUpdate = UpdateCheck(prefs, "1.3.0", { now }, { null }) { true }
        assertNull(afterUpdate.state.value.available)
    }

    @Test fun versionsCompareAsNumbers() {
        assertTrue(isNewerVersion("1.10.0", "1.9.9"))
        assertTrue(isNewerVersion("2.0", "1.9.9"))
        assertTrue(isNewerVersion("1.2.0.1", "1.2.0"))
        assertFalse(isNewerVersion("1.2", "1.2.0"))
        assertFalse(isNewerVersion("1.2.0", "1.10.0"))
        assertFalse(isNewerVersion("1.3.0", ""))
        assertEquals("1.2.0", releaseVersion("v1.2.0"))
        assertNull(releaseVersion("v1.2.0/../../other"))
        assertNull(releaseVersion("v99999999999.0"))
    }

    @Test fun theRequestSaysOrbitAndNothingAboutThePhone() {
        val (sent, tag) = exchange("200 OK", """{"tag_name":"v1.3.0","draft":false,"prerelease":false}""")
        assertEquals("v1.3.0", tag)
        assertEquals("GET /latest HTTP/1.1", sent.first())
        val headers = sent.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        assertEquals("Orbit", headers["user-agent"])
        assertEquals("application/vnd.github+json", headers["accept"])
        assertEquals(setOf("user-agent", "accept", "host", "connection"), headers.keys)
    }

    @Test fun draftsPreviewsErrorsAndRedirectsAreIgnored() {
        assertNull(exchange("200 OK", """{"tag_name":"v1.3.0","prerelease":true}""").second)
        assertNull(exchange("200 OK", """{"tag_name":"v1.3.0","draft":true}""").second)
        assertNull(exchange("200 OK", "{}").second)
        assertNull(exchange("403 Forbidden", """{"tag_name":"v1.3.0"}""").second)
        assertNull(exchange("302 Found", "", "Location: http://127.0.0.1:9/elsewhere\r\n").second)
    }

    @Test fun newUpdateChannelsAreQuiet() {
        val manager = app.getSystemService(NotificationManager::class.java)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(UpdateNotification(app).show("1.3.0"))
        val channel = manager.getNotificationChannel(UpdateNotification.CHANNEL)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())
    }

    @Test fun existingUpdateChannelsAlsoGetASilentNotice() {
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(UpdateNotification.CHANNEL, "Updates", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { enableVibration(true) }
        )
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(UpdateNotification(app).show("1.3.0"))
        val notice = manager.activeNotifications.single().notification
        // A silent child can never alert on its own, even if an older channel has sound enabled.
        assertTrue(notice.group != null)
        assertEquals(Notification.GROUP_ALERT_SUMMARY, notice.groupAlertBehavior)
        assertEquals(0, notice.flags and Notification.FLAG_GROUP_SUMMARY)
        assertEquals(UpdateNotification.CHANNEL, notice.channelId)
    }

    @Test fun aDisabledUpdateChannelStaysOff() {
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(UpdateNotification.CHANNEL, "Updates", NotificationManager.IMPORTANCE_NONE)
        )
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(UpdateNotification(app).show("1.3.0"))
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun theNotificationOpensOnlyTheReleasePage() {
        val manager = app.getSystemService(NotificationManager::class.java)
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(UpdateNotification(app).show("1.3.0"))
        assertTrue(manager.activeNotifications.isEmpty())
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(UpdateNotification(app).show("1.3.0"))
        val notice = manager.activeNotifications.single().notification
        assertEquals("Orbit 1.3.0 is available", notice.extras.getCharSequence(Notification.EXTRA_TITLE))
        assertTrue(notice.contentIntent.isImmutable)
        notice.contentIntent.send()
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals("https://github.com/orcaonmars/Orbit/releases/latest", opened.dataString)
    }

    /** The manifest as built, with everything the libraries add. A new line here needs a reason. */
    @Test fun theBuiltAppAsksForNoNewPermission() {
        @Suppress("DEPRECATION")
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions
        assertEquals(
            setOf(
                "ACCESS_NETWORK_STATE", "INTERNET", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_DATA_SYNC",
                // Android 14+ requires this normal install-time permission for the user-started, visible lecture recorder.
                "FOREGROUND_SERVICE_MICROPHONE",
                "POST_NOTIFICATIONS", "FOREGROUND_SERVICE_CONNECTED_DEVICE", "CHANGE_NETWORK_STATE", "RECORD_AUDIO",
                // WorkManager, for scheduled prompts: finish a run, and keep the times after a restart.
                "WAKE_LOCK", "RECEIVE_BOOT_COMPLETED",
                // Android 16 can promote the running notification for a task the owner chose to follow.
                "POST_PROMOTED_NOTIFICATIONS"
            ),
            asked.orEmpty().filter { it.startsWith("android.permission.") }.map { it.substringAfterLast('.') }.toSet()
        )
        assertEquals(
            setOf(
                "${app.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
                // com.google.mlkit:genai-prompt:1.0.0 binds to AICore for on-device generation.
                "com.google.android.apps.aicore.service.BIND_SERVICE"
            ),
            asked.orEmpty().filterNot { it.startsWith("android.permission.") }.toSet()
        )
    }

    private fun exchange(status: String, body: String, extra: String = ""): Pair<List<String>, String?> = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 10_000
            val sent = async(Dispatchers.IO) {
                server.accept().use { peer ->
                    val input = peer.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    val lines = generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                    peer.getOutputStream().write(
                        "HTTP/1.1 $status\r\n${extra}Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray()
                    )
                    lines
                }
            }
            val tag = newestReleaseTag("http://127.0.0.1:${server.localPort}/latest")
            sent.await() to tag
        }
    }

    private companion object { const val DAY = 24 * 60 * 60 * 1000L }
}
