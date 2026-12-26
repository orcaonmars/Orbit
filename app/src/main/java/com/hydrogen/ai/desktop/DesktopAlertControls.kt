package com.hydrogen.ai.desktop

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.theme.OrbitTheme

@Composable
internal fun DesktopAlertControls() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val notifications = remember(context) { DesktopAlertNotifications(context.applicationContext) }
    val status by DesktopAlertService.status.collectAsStateWithLifecycle()
    var allowed by remember(notifications) { mutableStateOf(notifications.canNotify()) }
    var requested by rememberSaveable { mutableStateOf(false) }
    var settingsFailed by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted && notifications.canNotify()
        // Wait for a fresh tap after permission is granted. Never start a watch from a restored callback.
    }
    DisposableEffect(owner, notifications) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allowed = notifications.canNotify()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val mayAsk = Build.VERSION.SDK_INT >= 33 && !requested &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    DesktopAlertCard(
        status, allowed && notifications.canNotify(), mayAsk, settingsFailed,
        onStart = { DesktopAlertService.start(context) },
        onStop = { DesktopAlertService.stop(context) },
        onAllow = {
            if (Build.VERSION.SDK_INT >= 33) {
                requested = true
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onSettings = {
            settingsFailed = runCatching {
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            }.isFailure
        }
    )
}

/** The first moment notifications make sense: a PC was just paired. Never at launch. */
@Composable
internal fun AskAfterPairing(controller: DeskController) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(controller.justPaired) {
        if (!controller.justPaired) return@LaunchedEffect
        controller.justPaired = false
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

@Composable
internal fun DesktopAlertCard(
    status: DesktopAlertStatus,
    allowed: Boolean,
    mayAsk: Boolean,
    settingsFailed: Boolean = false,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onAllow: () -> Unit,
    onSettings: () -> Unit
) {
    val uiResources = LocalResources.current
    DeskCard {
        DeskHeading(uiResources.getString(R.string.ui_desktop_task_alerts))
        Text(
            when {
                settingsFailed -> uiResources.getString(R.string.ui_open_android_settings_and_allow_orbit_notifications_then_come)
                !allowed -> uiResources.getString(R.string.ui_allow_orbit_notifications_to_get_desktop_task_alerts)
                status == DesktopAlertStatus.STARTING -> uiResources.getString(R.string.ui_connecting_to_your_paired_pc)
                status == DesktopAlertStatus.WATCHING -> uiResources.getString(R.string.ui_watching_for_questions_and_finished_tasks)
                status == DesktopAlertStatus.RECONNECTING -> uiResources.getString(R.string.ui_the_pc_went_offline_orbit_will_try_to_reconnect)
                status == DesktopAlertStatus.ENDED -> uiResources.getString(R.string.ui_the_watch_ended_start_another_when_you_need_it)
                status == DesktopAlertStatus.PAIR_CHANGED -> uiResources.getString(R.string.ui_pair_your_pc_again_before_starting_a_watch)
                status == DesktopAlertStatus.OFFLINE -> uiResources.getString(R.string.ui_the_pc_didn_t_come_back_online_check_the)
                status == DesktopAlertStatus.NOT_AVAILABLE -> uiResources.getString(R.string.ui_couldn_t_watch_the_pc_check_that_fleet_access)
                else -> uiResources.getString(R.string.ui_watch_this_pc_for_an_hour_even_while_you)
            },
            style = OrbitTheme.type.bodyMedium,
            color = OrbitTheme.colors.muted,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
        when {
            status.active -> OrbitButton(uiResources.getString(R.string.ui_stop_watching), onClick = onStop, style = OrbitButtonStyle.Secondary)
            allowed -> OrbitButton(uiResources.getString(R.string.ui_watch_for_an_hour), onClick = onStart, style = OrbitButtonStyle.Secondary)
            mayAsk -> OrbitButton(uiResources.getString(R.string.ui_allow_notifications), onClick = onAllow, style = OrbitButtonStyle.Secondary)
            else -> OrbitButton(uiResources.getString(R.string.ui_open_notification_settings), onClick = onSettings, style = OrbitButtonStyle.Secondary)
        }
    }
}

/** Notification permission alone never starts a follow. Returning from Settings needs another tap. */
@Composable
internal fun DesktopFollowButton(controller: DeskController, key: DesktopTaskKey) {
    val resources = LocalResources.current
    val context = LocalContext.current
    val current by DesktopFollowService.current.collectAsStateWithLifecycle()
    val session = controller.draftSession
    var failure by remember(key, session) { mutableStateOf<Int?>(null) }
    if (current != null) {
        if (current?.key == key) {
            OrbitButton(resources.getString(R.string.desktop_stop_following), {
                DesktopFollowService.stop(context)
            }, style = OrbitButtonStyle.Secondary)
        }
        return
    }
    OrbitButton(resources.getString(R.string.desktop_follow_on_phone), {
        val generation = controller.followGeneration(key)
        failure = when {
            session !== controller.draftSession || generation == null -> R.string.desktop_follow_unavailable
            !DesktopAlertNotifications(context).canFollow() -> R.string.ui_allow_orbit_notifications_to_get_desktop_task_alerts
            !DesktopFollowService.start(context, key, generation) -> R.string.desktop_follow_unavailable
            else -> null
        }
    }, enabled = !controller.busy && controller.problem == null, style = OrbitButtonStyle.Secondary)
    failure?.let { message ->
        DeskHint(resources.getString(message))
        if (message == R.string.ui_allow_orbit_notifications_to_get_desktop_task_alerts) {
            OrbitButton(resources.getString(R.string.ui_open_notification_settings), {
                failure = if (runCatching {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }.isSuccess) null else R.string.ui_open_android_settings_and_allow_orbit_notifications_then_come
            }, style = OrbitButtonStyle.Secondary)
        }
    }
}
