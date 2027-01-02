package com.hydrogen.ai.desktop

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.hydrogen.ai.MainActivity
import com.hydrogen.ai.R
import com.hydrogen.ai.inOpenProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Starts only on a foreground user tap. It never accepts a host or a task command. */
class DesktopAlertService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var active: Job? = null

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(newBase.inOpenProfile())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            finish(DesktopAlertStatus.IDLE)
            return START_NOT_STICKY
        }
        if (intent?.action != START) {
            if (active == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (active != null) return START_NOT_STICKY

        val alerts = DesktopAlertNotifications(this)
        val vault = DeskVault(this)
        // Started with startForegroundService: Android ends the app if this service stops before
        // calling startForeground, so go to the foreground before any check that can stop it.
        try {
            alerts.ensureChannels()
            val notification = foregroundNotice()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(DESKTOP_WATCH_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(DESKTOP_WATCH_ID, notification)
            }
        } catch (_: RuntimeException) {
            finish(DesktopAlertStatus.NOT_AVAILABLE)
            return START_NOT_STICKY
        }
        if (!alerts.canNotify() || !vault.hasPairing()) {
            finish(if (alerts.canNotify()) DesktopAlertStatus.PAIR_CHANGED else DesktopAlertStatus.NO_PERMISSION)
            return START_NOT_STICKY
        }
        // A new explicit watch starts with a fresh roster; don't carry old pending alerts into it.
        alerts.forgetAll()
        watch.value = DesktopAlertStatus.STARTING
        val expected = vault.generation
        active = scope.launch {
            fun allowed() {
                if (!watch.value.active) throw StopDesktopAlerts(DesktopAlertStatus.IDLE)
                if (vault.generation != expected) throw StopDesktopAlerts(DesktopAlertStatus.PAIR_CHANGED)
                if (!alerts.canNotify()) throw StopDesktopAlerts(DesktopAlertStatus.NO_PERMISSION)
            }
            val result = watchDesktopAlerts(
                read = { emit ->
                    allowed()
                    readDesktopAlertSnapshots(vault, ::allowed, emit)
                },
                status = { watch.value = it },
                changes = { pairing, updates -> allowed(); alerts.apply(pairing, updates.without(onScreen)) }
            )
            if (result == DesktopAlertStatus.PAIR_CHANGED || result == DesktopAlertStatus.NO_PERMISSION ||
                result == DesktopAlertStatus.NOT_AVAILABLE) alerts.forgetAll()
            finish(result)
        }
        return START_NOT_STICKY
    }

    private fun finish(result: DesktopAlertStatus) {
        active?.cancel()
        active = null
        watch.value = result
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        if (watch.value.active) watch.value = DesktopAlertStatus.IDLE
        super.onDestroy()
    }

    private fun foregroundNotice(): Notification {
        val stop = PendingIntent.getService(this, 0, Intent(this, DesktopAlertService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE)
        val launch = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val open = PendingIntent.getActivity(this, DESKTOP_WATCH_ID, launch, PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, DESKTOP_WATCH_CHANNEL)
            .setSmallIcon(R.drawable.ic_orbit_glyph)
            .setContentTitle(getString(R.string.ui_watching_your_desktop_tasks))
            .setContentText(getString(R.string.ui_orbit_checks_your_paired_pc_for_up_to_an))
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.ui_stop_watching), stop).build())
            .build()
    }

    internal companion object {
        const val START = "com.hydrogen.ai.action.WATCH_DESKTOP_TASKS"
        const val STOP = "com.hydrogen.ai.action.STOP_WATCHING_DESKTOP_TASKS"
        private val watch = MutableStateFlow(DesktopAlertStatus.IDLE)
        val status = watch.asStateFlow()

        /** What the open PC screen shows right now. Nothing while Pagoda is in the background. */
        @Volatile var onScreen: (DesktopTaskKey) -> Boolean = { false }

        fun start(context: Context) {
            if (watch.value.active) return
            if (!DesktopAlertNotifications(context).canNotify()) {
                watch.value = DesktopAlertStatus.NO_PERMISSION
                return
            }
            if (!DeskVault(context).hasPairing()) {
                watch.value = DesktopAlertStatus.PAIR_CHANGED
                return
            }
            watch.value = DesktopAlertStatus.STARTING
            try {
                ContextCompat.startForegroundService(context, Intent(context, DesktopAlertService::class.java).setAction(START))
            } catch (_: RuntimeException) {
                watch.value = DesktopAlertStatus.NOT_AVAILABLE
            }
        }

        fun stop(context: Context, clearNotices: Boolean = false) {
            val service = Intent(context, DesktopAlertService::class.java)
            val pending = watch.value.active
            watch.value = DesktopAlertStatus.IDLE
            if (pending) {
                // A start may still be on its way. Queue STOP behind it, so the service reaches
                // startForeground first and then stops itself.
                try {
                    context.startService(service.setAction(STOP))
                } catch (_: RuntimeException) {
                    context.stopService(service)
                }
            } else {
                context.stopService(service)
            }
            if (clearNotices) {
                DesktopFollowService.stop(context)
                DesktopAlertNotifications(context).forgetAll()
            }
        }
    }
}
