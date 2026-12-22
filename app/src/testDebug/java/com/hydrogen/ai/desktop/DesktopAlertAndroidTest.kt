package com.hydrogen.ai.desktop

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.MainActivity
import com.hydrogen.ai.ui.assertTextFits
import com.hydrogen.ai.ui.atLargeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class DesktopAlertAndroidTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()
    private val notifications get() = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val task = DesktopTaskKey(AlertArea.FLEET, "draft-task")
    private val pair = alertDigest("paired-desktop")
    private var clock = 1_800_000_000_000L

    private fun setupAlerts(grant: Boolean = true): DesktopAlertNotifications {
        if (grant) shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        else shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        return DesktopAlertNotifications(app) { clock }.also { it.ensureChannels() }
    }

    private fun post(store: DesktopAlertNotifications, kind: AlertKind = AlertKind.QUESTION) =
        store.apply(pair, DesktopAlertChanges(listOf(DesktopAlert(task, kind)), emptySet()))

    private fun posted(): Notification = notifications.activeNotifications.single().notification

    @Test fun permissionIsRequiredBeforeBothAPostAndAWatch() {
        val store = setupAlerts(grant = false)
        assertFalse(store.canNotify())
        post(store)
        assertTrue(notifications.activeNotifications.isEmpty())
        DesktopAlertService.start(app)
        assertEquals(DesktopAlertStatus.NO_PERMISSION, DesktopAlertService.status.value)
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test fun alertIsGenericAndItsImmutableTapResolvesThroughAnExpiringPrivateReceipt() {
        val store = setupAlerts()
        assertTrue(store.canNotify())
        post(store)
        val notice = posted()
        assertEquals(Notification.VISIBILITY_PRIVATE, notice.visibility)
        assertEquals("A desktop task has a question", notice.extras.getCharSequence(Notification.EXTRA_TITLE))
        assertEquals("Open Orbit to review on your phone.", notice.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertEquals(0, notice.actions.orEmpty().size)
        assertTrue(notice.contentIntent.isImmutable)
        notice.contentIntent.send()
        val redirect = shadowOf(app).nextStartedActivity
        assertEquals(MainActivity::class.java.name, redirect.component?.className)
        assertNull(redirect.extras)
        assertFalse(redirect.dataString!!.contains(task.id))
        val token = requireNotNull(store.knownToken(redirect))
        assertEquals(DesktopAlertTarget(AlertArea.FLEET, task.id, pair), store.lookup(token))
        assertEquals(DesktopAlertTarget(AlertArea.FLEET, task.id, pair),
            DesktopAlertNotifications(app) { clock }.lookup(token))
        assertNull(store.knownToken(Intent(redirect).setData(Uri.parse("orbit-alert://task/draft-task"))))
        assertNull(store.knownToken(Intent(redirect).setData(redirect.data!!.buildUpon().appendQueryParameter("extra", "x").build())))
        assertNull(store.knownToken(Intent(redirect).setAction(Intent.ACTION_VIEW)))
        clock += 24 * 60 * 60 * 1000L
        assertNull(store.knownToken(redirect))
    }

    private fun assertProjectReviewNotification(title: String, text: String, channelDescription: String) {
        val store = setupAlerts()
        val project = DesktopTaskKey(AlertArea.PROJECT, "private-project-task")
        store.apply(pair, DesktopAlertChanges(listOf(DesktopAlert(project, AlertKind.REVIEW)), emptySet()))
        val notice = posted()
        assertEquals(title, notice.extras.getCharSequence(Notification.EXTRA_TITLE))
        assertEquals(text, notice.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertEquals(channelDescription, notifications.getNotificationChannel(DESKTOP_ALERT_CHANNEL).description)
        assertEquals(Notification.VISIBILITY_PRIVATE, notice.visibility)
        assertEquals(0, notice.actions.orEmpty().size)
        assertTrue(notice.contentIntent.isImmutable)

        notice.contentIntent.send()
        val intent = shadowOf(app).nextStartedActivity
        assertNull(intent.extras)
        assertFalse(intent.dataString!!.contains(project.id))
        val token = requireNotNull(store.knownToken(intent))
        assertEquals(DesktopAlertTarget(AlertArea.PROJECT, project.id, pair), store.lookup(token))
        store.apply(pair, DesktopAlertChanges(emptyList(), setOf(project)))
        assertNull(store.lookup(token))
        assertTrue(notifications.activeNotifications.isEmpty())
    }

    @Test fun anEnglishProjectReviewNotificationOnlyOpensTheCurrentTask() = assertProjectReviewNotification(
        "A desktop task needs review",
        "Open Orbit to review on your phone.",
        "Plans, questions, reviews, problems and completed tasks from the PC you paired."
    )

    @Config(qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
    @Test fun aChineseProjectReviewNotificationOnlyOpensTheCurrentTask() = assertProjectReviewNotification(
        "有一项电脑任务待审核",
        "打开手机上的 Orbit 查看详情。",
        "已配对电脑上的计划、提问、审核、异常和完成提醒。"
    )

    @Config(qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
    @Test fun notificationAndChannelNamesFollowThePhoneLanguageWithoutExposingTaskDetails() {
        val store = setupAlerts()
        post(store)
        val notice = posted()
        assertEquals("桌面任务需要你的回答", notice.extras.getCharSequence(Notification.EXTRA_TITLE))
        assertEquals("打开手机上的 Orbit 查看详情。", notice.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertEquals("桌面任务动态", notifications.getNotificationChannel(DESKTOP_ALERT_CHANNEL).name)
        assertEquals("正在跟踪桌面任务", notifications.getNotificationChannel(DESKTOP_WATCH_CHANNEL).name)
        assertEquals(Notification.VISIBILITY_PRIVATE, notice.visibility)
        assertTrue(notice.contentIntent.isImmutable)
    }

    @Test fun completionReplacesTheSameTaskAndForgetInvalidatesTheOldLink() {
        val store = setupAlerts()
        post(store)
        posted().contentIntent.send()
        val old = shadowOf(app).nextStartedActivity
        assertNotNull(store.knownToken(old))
        post(store, AlertKind.FINISHED)
        assertEquals("A desktop task finished", posted().extras.getCharSequence(Notification.EXTRA_TITLE))
        assertNull(store.knownToken(old))
        posted().contentIntent.send()
        val finished = shadowOf(app).nextStartedActivity
        assertNotNull(store.knownToken(finished))
        store.forgetAll()
        assertNull(store.knownToken(finished))
        assertTrue(notifications.activeNotifications.isEmpty())
    }

    @Test fun aNewDecisionIsHeardEvenWhileTheOldNoticeIsStillShown() {
        val store = setupAlerts()
        val run = DesktopTaskKey(AlertArea.LEAD, "run-1")
        val changes = DesktopAlertTransitions()
        fun see(revision: String) = store.apply(pair, changes.update(listOf(DesktopAlertRow(run, "plan-review", decisionMarks = setOf(revision)))))
        changes.update(emptyList())
        see("plan-1")
        val first = posted()
        see("plan-1")
        assertSame("The same plan must not be posted again", first, posted())
        see("plan-2")
        assertNotSame(first, posted())
        assertEquals("A silent update would hide the new plan", 0, posted().flags and Notification.FLAG_ONLY_ALERT_ONCE)
    }

    @Test fun destroyedAndUnpairedServicesAreNotRestarted() {
        setupAlerts()
        val controller = Robolectric.buildService(DesktopAlertService::class.java).create()
        val service = controller.get()
        assertEquals(android.app.Service.START_NOT_STICKY, service.onStartCommand(null, 0, 1))
        val start = Intent(app, DesktopAlertService::class.java).setAction(DesktopAlertService.START)
        assertEquals(android.app.Service.START_NOT_STICKY, service.onStartCommand(start, 0, 2))
        assertEquals(DesktopAlertStatus.PAIR_CHANGED, DesktopAlertService.status.value)
        // Even a start that ends at once must reach the foreground first, or Android ends the app.
        assertEquals(DESKTOP_WATCH_ID, shadowOf(service).lastForegroundNotificationId)
        assertTrue(shadowOf(service).isForegroundStopped)
        assertTrue(notifications.activeNotifications.isEmpty())
        controller.destroy()
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test fun permissionRecoveryFitsLargeTypeAndNeverStartsWatchingByItself() {
        var opened = 0
        var started = 0
        compose.atLargeType {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                DesktopAlertCard(DesktopAlertStatus.NO_PERMISSION, false, false,
                    onStart = { started++ }, onStop = {}, onAllow = {}, onSettings = { opened++ })
            }
        }
        compose.onNodeWithText("Allow Orbit notifications to get desktop task alerts.", useUnmergedTree = true)
            .performScrollTo().assertIsDisplayed().assertTextFits()
        compose.onNodeWithText("Open notification settings").performScrollTo()
            .assertHeightIsAtLeast(48.dp).assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(1, opened); assertEquals(0, started) }
    }

    @Test fun stoppingAReconnectingWatchRemainsAnExplicitAccessibleAction() {
        var stopped = 0
        compose.atLargeType {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                DesktopAlertCard(DesktopAlertStatus.RECONNECTING, true, false,
                    onStart = { error("Not starting") }, onStop = { stopped++ }, onAllow = {}, onSettings = {})
            }
        }
        compose.onNodeWithText("The PC went offline. Orbit will try to reconnect.", useUnmergedTree = true)
            .performScrollTo().assertIsDisplayed().assertTextFits()
        compose.onNodeWithText("Stop watching").performScrollTo().assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(1, stopped) }
    }
}
