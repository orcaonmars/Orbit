package com.hydrogen.ai.desktop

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
    DeskCard {
        DeskHeading("Desktop task alerts")
        Text(
            when {
                settingsFailed -> "Open Android Settings and allow Orbit notifications, then come back here."
                !allowed -> "Allow Orbit notifications to get desktop task alerts."
                status == DesktopAlertStatus.STARTING -> "Connecting to your paired PC…"
                status == DesktopAlertStatus.WATCHING -> "Watching for questions and finished tasks."
                status == DesktopAlertStatus.RECONNECTING -> "The PC went offline. Orbit will try to reconnect."
                status == DesktopAlertStatus.ENDED -> "The watch ended. Start another when you need it."
                status == DesktopAlertStatus.PAIR_CHANGED -> "Pair your PC again before starting a watch."
                status == DesktopAlertStatus.OFFLINE -> "The PC didn’t come back online. Check the connection and try again."
                status == DesktopAlertStatus.NOT_AVAILABLE -> "Couldn’t watch the PC. Check that Fleet access is enabled on your desktop."
                else -> "Watch this PC for an hour, even while you use other apps. Task details stay inside Orbit."
            },
            style = OrbitTheme.type.bodyMedium,
            color = OrbitTheme.colors.muted,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
        when {
            status.active -> OrbitButton("Stop watching", onClick = onStop, style = OrbitButtonStyle.Secondary)
            allowed -> OrbitButton("Watch for an hour", onClick = onStart, style = OrbitButtonStyle.Secondary)
            mayAsk -> OrbitButton("Allow notifications", onClick = onAllow, style = OrbitButtonStyle.Secondary)
            else -> OrbitButton("Open notification settings", onClick = onSettings, style = OrbitButtonStyle.Secondary)
        }
    }
}
