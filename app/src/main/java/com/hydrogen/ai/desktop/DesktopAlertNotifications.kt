package com.hydrogen.ai.desktop

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import com.hydrogen.ai.MainActivity
import com.hydrogen.ai.R
import java.util.UUID

internal const val NEEDS_YOU_CHANNEL = "needs_you"
internal const val FINISHED_CHANNEL = "finished"
/** One channel for everything, in versions before 1.2. */
internal const val OLD_ALERT_CHANNEL = "orbit_desktop_task_updates"
internal const val DESKTOP_WATCH_CHANNEL = "orbit_desktop_watching"
internal const val DESKTOP_WATCH_ID = 4102
internal const val DESKTOP_ALERT_ID = 4103
internal const val DESKTOP_GROUP_ID = 4104

private const val OPEN_REVIEW = "com.hydrogen.ai.action.REVIEW_DESKTOP_TASK"
private const val REVIEW_URI = "orbit-alert://task/"
private const val RECEIPT_MS = 24 * 60 * 60 * 1000L

private val receiptToken = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
private val pairTag = Regex("[A-Za-z0-9_-]{22}")
private val launchFlags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP

private data class DesktopAlertReceipt(val token: String, val target: DesktopAlertTarget, val expires: Long) {
    fun encode() = listOf(token, target.area.name, target.id, target.pairing, expires).joinToString("|")
}

private fun decodeReceipt(value: Any?, now: Long): DesktopAlertReceipt? {
    val fields = (value as? String)?.takeIf { it.length <= 220 }?.split('|') ?: return null
    if (fields.size != 5 || !receiptToken.matches(fields[0]) || !pairTag.matches(fields[3])) return null
    val expiry = fields[4].toLongOrNull()?.takeIf { it > now && it - now <= RECEIPT_MS } ?: return null
    val area = AlertArea.entries.firstOrNull { it.name == fields[1] } ?: return null
    val id = runCatching { fields[2].checkedId() }.getOrNull() ?: return null
    return DesktopAlertReceipt(fields[0], DesktopAlertTarget(area, id, fields[3]), expiry)
}

/** Private, expiring receipts are the only way to look up a task from an exported activity intent. */
internal class DesktopAlertNotifications(
    private val context: Context,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
    private val prefs = context.getSharedPreferences("orbit_desktop_alert_receipts", Context.MODE_PRIVATE)

    private fun enabled(): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED) && manager.areNotificationsEnabled()

    fun canNotify() = enabled() && open(DESKTOP_WATCH_CHANNEL) && (open(NEEDS_YOU_CHANNEL) || open(FINISHED_CHANNEL))

    fun canFollow() = enabled() && open(DESKTOP_RUNNING_CHANNEL)

    private fun open(channel: String) = manager.getNotificationChannel(channel)?.importance != NotificationManager.IMPORTANCE_NONE

    fun ensureChannels() {
        // Whoever had turned the one old channel off keeps both new ones off.
        val off = manager.getNotificationChannel(OLD_ALERT_CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE
        manager.createNotificationChannels(listOf(
            NotificationChannel(NEEDS_YOU_CHANNEL, context.getString(R.string.ui_needs_you),
                if (off) NotificationManager.IMPORTANCE_NONE else NotificationManager.IMPORTANCE_HIGH)
                .apply { description = context.getString(R.string.channel_needs_you) },
            NotificationChannel(FINISHED_CHANNEL, context.getString(R.string.channel_finished_name),
                if (off) NotificationManager.IMPORTANCE_NONE else NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = context.getString(R.string.channel_finished) },
            NotificationChannel(DESKTOP_WATCH_CHANNEL, context.getString(R.string.ui_watching_desktop_tasks), NotificationManager.IMPORTANCE_LOW)
                .apply { description = context.getString(R.string.ui_shown_while_orbit_is_watching_your_paired_pc) }
        ))
        manager.deleteNotificationChannel(OLD_ALERT_CHANNEL)
    }

    fun knownToken(intent: Intent?): String? {
        if (intent?.action != OPEN_REVIEW) return null
        // No extras, action parameters, path traversal, host overrides or untrusted task IDs.
        val raw = intent.dataString ?: return null
        if (!raw.startsWith(REVIEW_URI) || raw.length != REVIEW_URI.length + 36) return null
        val token = raw.removePrefix(REVIEW_URI)
        return token.takeIf { lookup(it) != null }
    }

    fun lookup(token: String): DesktopAlertTarget? {
        if (!receiptToken.matches(token)) return null
        DesktopFollowService.target(token)?.let { return it }
        val now = clock()
        return synchronized(lock) {
            prefs.all.values.firstNotNullOfOrNull { decodeReceipt(it, now)?.takeIf { it.token == token }?.target }
        }
    }

    fun forgetAll() = synchronized(lock) {
        val keys = prefs.all.keys
        prefs.edit { clear() }
        keys.forEach { manager.cancel(it, DESKTOP_ALERT_ID) }
        manager.cancel(DESKTOP_GROUP_ID)
    }

    @android.annotation.SuppressLint("MissingPermission") // Checked again before posting, including on Android 13+.
    fun apply(pairing: String, changes: DesktopAlertChanges) = synchronized(lock) {
        if (!canNotify()) return@synchronized
        val now = clock()
        val forgotten = changes.clear.mapTo(mutableSetOf()) { it.tag }
        val adding = changes.alerts.takeLast(MAX_RECEIPTS).associateBy { it.key.tag }
        val kept = prefs.all.mapNotNull { (key, value) ->
            val receipt = decodeReceipt(value, now)
            when {
                receipt == null || receipt.target.pairing != pairing -> { forgotten += key; null }
                key in forgotten || key in adding -> null
                else -> key to receipt
            }
        }.sortedByDescending { it.second.expires }
        kept.drop(MAX_RECEIPTS - adding.size).forEach { forgotten += it.first }
        if (forgotten.isEmpty() && adding.isEmpty()) return@synchronized

        val edit = prefs.edit()
        for (key in forgotten) {
            edit.remove(key)
            manager.cancel(key, DESKTOP_ALERT_ID)
        }
        val created = adding.map { (tag, alert) ->
            val target = DesktopAlertTarget(alert.key.area, alert.key.id.checkedId(), pairing)
            val receipt = DesktopAlertReceipt(UUID.randomUUID().toString(), target, now + RECEIPT_MS)
            edit.putString(tag, receipt.encode())
            tag to notice(alert, receipt.token, pairing)
        }
        edit.apply()
        created.forEach { (tag, notice) -> manager.notify(tag, DESKTOP_ALERT_ID, notice) }
        group(pairing)
    }

    /** Two or more notices from one PC fold into one line. */
    @android.annotation.SuppressLint("MissingPermission")
    private fun group(pairing: String) {
        if (manager.activeNotifications.count { it.id == DESKTOP_ALERT_ID } < 2) return manager.cancel(DESKTOP_GROUP_ID)
        manager.notify(DESKTOP_GROUP_ID, Notification.Builder(context, NEEDS_YOU_CHANNEL)
            .setSmallIcon(R.drawable.ic_orbit_glyph)
            .setContentTitle(context.getString(R.string.studio_settings_desktop))
            .setGroup(pairing).setGroupSummary(true)
            // The notices inside make the sound, each on its own channel.
            .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setTimeoutAfter(RECEIPT_MS)
            .build())
    }

    fun openTask(token: String): PendingIntent {
        val review = Intent(context, MainActivity::class.java).setAction(OPEN_REVIEW)
            .setData((REVIEW_URI + token).toUri()).addFlags(launchFlags)
        return PendingIntent.getActivity(context, 0, review, PendingIntent.FLAG_IMMUTABLE)
    }

    /** The task's name shows only on an unlocked phone. The lock screen says what kind of news it is. */
    private fun notice(alert: DesktopAlert, token: String, pairing: String): Notification {
        val open = openTask(token)
        val what = context.getString(when (alert.kind) {
            AlertKind.QUESTION -> R.string.ui_a_desktop_task_has_a_question
            AlertKind.REVIEW -> R.string.desktop_task_alert_review_needed
            AlertKind.FINISHED -> R.string.ui_a_desktop_task_finished
            AlertKind.PLAN -> R.string.desktop_task_alert_plan
            AlertKind.ATTENTION, AlertKind.FAILED -> R.string.desktop_task_alert_attention
            AlertKind.RUN_READY -> R.string.desktop_task_alert_run_ready
        })
        val done = alert.kind == AlertKind.FINISHED || alert.kind == AlertKind.RUN_READY
        val name = alert.title.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(80)
        val title = if (name == null) what else context.getString(when {
            done -> R.string.notice_done
            alert.kind == AlertKind.FAILED -> R.string.notice_failed
            else -> R.string.notice_needs_you
        }, name)
        fun build(title: String, text: String) = Notification.Builder(context, if (done) FINISHED_CHANNEL else NEEDS_YOU_CHANNEL)
            .setSmallIcon(R.drawable.ic_orbit_glyph).setContentTitle(title).setContentText(text)
        val hint = context.getString(R.string.ui_open_orbit_to_review_on_your_phone)
        return build(title, if (name == null) hint else what)
            .setPublicVersion(build(what, hint).build())
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setGroup(pairing)
            .setAutoCancel(true)
            .setTimeoutAfter(RECEIPT_MS)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val MAX_RECEIPTS = 16
        private val lock = Any()
    }
}
