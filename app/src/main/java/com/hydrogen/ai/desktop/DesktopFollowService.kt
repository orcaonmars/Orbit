package com.hydrogen.ai.desktop

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.hydrogen.ai.R
import com.hydrogen.ai.inOpenProfile
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal const val DESKTOP_RUNNING_CHANNEL = "running"
internal const val DESKTOP_RUNNING_ID = 4105
private const val START = "com.hydrogen.ai.action.FOLLOW_TASK"
private const val STOP = "com.hydrogen.ai.action.STOP_FOLLOWING"

/** One affirmative tap. No intent, preference or process restart can recreate it. */
internal class DesktopFollow(val key: DesktopTaskKey, val generation: Long) {
    val token = UUID.randomUUID().toString()
    val uri = "orbit-follow://session/$token".toUri()
    private val started = SystemClock.elapsedRealtime()
    var target: DesktopAlertTarget? = null

    fun intent(context: Context, action: String) =
        Intent(context, DesktopFollowService::class.java).setAction(action).setData(uri)

    fun notification(
        context: Context,
        row: DesktopAlertRow?,
        promote: Boolean = NotificationManagerCompat.from(context).canPostPromotedNotifications()
    ): Notification {
        val stop = PendingIntent.getService(context, 0, intent(context, STOP), PendingIntent.FLAG_IMMUTABLE)
        val title = context.getString(if (row == null) R.string.ui_connecting_to_your_paired_pc else R.string.ui_running_on_your_pc)
        fun base() = NotificationCompat.Builder(context, DESKTOP_RUNNING_CHANNEL)
            .setSmallIcon(R.drawable.ic_orbit_glyph)
            .setContentTitle(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        val notice = base()
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(base().build())
            .setDeleteIntent(stop)
            .addAction(0, context.getString(R.string.desktop_stop_following), stop)
        if (row != null) {
            val text = row.turns?.let { context.resources.getQuantityString(R.plurals.desktop_turn_count, it.toInt(), it) }
                ?: context.getString(R.string.ui_return_to_task)
            val elapsed = SystemClock.elapsedRealtime() - started
            notice.setContentText(text)
                .setContentIntent(DesktopAlertNotifications(context).openTask(token))
                .setWhen(System.currentTimeMillis() - elapsed).setUsesChronometer(true)
                .setRequestPromotedOngoing(promote)
        }
        val standard = notice.build()
        // The first Android 16 builds required colorization. Later builds reject it for Live Updates.
        if (Build.VERSION.SDK_INT == 36 && promote && row != null && !standard.hasPromotableCharacteristics()) {
            val original = notice.setColorized(true).build()
            if (original.hasPromotableCharacteristics()) return original
        }
        return standard
    }
}

/** A single-task watch, independent of the opt-in alerts for questions and completions. */
class DesktopFollowService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var active: DesktopFollow? = null
    private var watch: Job? = null

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(newBase.inOpenProfile())
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val follow = selected.value
        if (follow == null || intent == null || intent.data != follow.uri) {
            if (active == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent.action == STOP) {
            finish(follow)
            return START_NOT_STICKY
        }
        if (intent.action != START || active != null) return START_NOT_STICKY
        active = follow
        val alerts = DesktopAlertNotifications(this)
        val vault = DeskVault(this)
        fun show(row: DesktopAlertRow?) {
            val notice = follow.notification(this, row)
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(DESKTOP_RUNNING_ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(DESKTOP_RUNNING_ID, notice)
            }
        }
        try {
            requireNotNull(getSystemService(NotificationManager::class.java)).createNotificationChannel(NotificationChannel(
                DESKTOP_RUNNING_CHANNEL, getString(R.string.desktop_running_channel), NotificationManager.IMPORTANCE_LOW
            ))
            // Android requires foreground entry before the first network read. Only that read can request promotion.
            show(null)
        } catch (_: RuntimeException) {
            finish(follow)
            return START_NOT_STICKY
        }

        watch = scope.launch {
            fun allowed() {
                if (selected.value !== follow || vault.generation != follow.generation || !vault.hasPairing()) {
                    throw StopDesktopAlerts(DesktopAlertStatus.PAIR_CHANGED)
                }
                if (!alerts.canFollow()) throw StopDesktopAlerts(DesktopAlertStatus.NO_PERMISSION)
            }
            var previous: DesktopAlertRow? = null
            try {
                watchDesktopSnapshots(
                    read = { emit ->
                        allowed()
                        readDesktopAlertSnapshots(vault, ::allowed, emit, follow = follow.key)
                    },
                    status = { status ->
                        if (status == DesktopAlertStatus.RECONNECTING && previous != null) {
                            previous = null
                            follow.target = null
                            if (!alerts.canFollow() || runCatching { show(null) }.isFailure) finish(follow)
                        }
                    }
                ) { pair, rows, _ ->
                    val row = rows.single()
                    if (row != previous) {
                        follow.target = DesktopAlertTarget(follow.key.area, follow.key.id, pair)
                        show(row)
                        previous = row
                    }
                }
            } finally {
                if (active === follow) finish(follow)
            }
        }
        return START_NOT_STICKY
    }

    private fun finish(follow: DesktopFollow) {
        active = null
        selected.compareAndSet(follow, null)
        watch?.cancel()
        watch = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        active?.let { selected.compareAndSet(it, null) }
        active = null
        scope.cancel()
        super.onDestroy()
    }

    internal companion object {
        private val selected = MutableStateFlow<DesktopFollow?>(null)
        val current = selected.asStateFlow()

        fun target(token: String) = selected.value?.takeIf { it.token == token }?.target

        fun start(context: Context, key: DesktopTaskKey, generation: Long): Boolean {
            val vault = DeskVault(context)
            if (vault.generation != generation || !vault.hasPairing() || !DesktopAlertNotifications(context).canFollow()) return false
            val follow = DesktopFollow(key, generation)
            if (!selected.compareAndSet(null, follow)) return false
            return try {
                checkNotNull(ContextCompat.startForegroundService(context, follow.intent(context, START)))
                true
            } catch (_: RuntimeException) {
                selected.compareAndSet(follow, null)
                false
            }
        }

        fun stop(context: Context) {
            val follow = selected.value ?: return
            // Queue Stop behind a pending foreground start.
            try {
                context.startService(follow.intent(context, STOP))
            } catch (_: RuntimeException) {
                selected.compareAndSet(follow, null)
                context.stopService(follow.intent(context, STOP))
            }
        }
    }
}
