package com.hydrogen.ai.update

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.hydrogen.ai.R

/** The address is fixed here. Nothing in GitHub's reply can change what a tap opens. */
internal fun releasePageIntent(): Intent =
    Intent(Intent.ACTION_VIEW, UpdateCheck.RELEASE_PAGE.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)

internal class UpdateNotification(private val context: Context) {
    private val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))

    @SuppressLint("MissingPermission") // Checked first, including on Android 13 and later.
    fun show(version: String): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) return false
        if (!manager.areNotificationsEnabled()) return false
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.update_channel), NotificationManager.IMPORTANCE_LOW).apply {
                description = context.getString(R.string.update_channel_description)
                setSound(null, null)
                enableVibration(false)
            }
        )
        if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val open = PendingIntent.getActivity(
            context, 0, releasePageIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE
        )
        manager.notify(
            CHANNEL, 1,
            NotificationCompat.Builder(context, CHANNEL)
                .setSilent(true) // Older installations may already have a channel with sound.
                .setSmallIcon(R.drawable.ic_orbit_glyph)
                .setContentTitle(context.getString(R.string.update_available, version))
                .setContentText(context.getString(R.string.update_open_page))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        )
        return true
    }

    companion object {
        const val CHANNEL = "orbit_updates"
    }
}
