package com.hydrogen.ai.schedule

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
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.hydrogen.ai.MainActivity
import com.hydrogen.ai.OrbitApp
import com.hydrogen.ai.R
import com.hydrogen.ai.data.AndroidContentImagePayloadLoader
import com.hydrogen.ai.data.AndroidKeystoreCredentialStore
import com.hydrogen.ai.data.SharedPrefsRelayConfigStore
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.HttpAnthropicMessagesBackend
import com.hydrogen.ai.network.HttpGeminiHydrogenRelayBackend
import com.hydrogen.ai.network.HttpGoogleAiStudioBackend
import com.hydrogen.ai.network.RoutingChatBackend
import java.io.File
import java.util.concurrent.TimeUnit

internal const val SCHEDULE_WORK = "orbit-scheduled-prompts"
private const val CHANNEL = "orbit_scheduled_prompts"
private const val NOTIFICATION_ID = 4105

/** Sends the prompts whose time has come. Android decides the exact moment, to save battery. */
class PromptWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        (applicationContext as? OrbitApp)?.scheduledPrompts?.runDue()
        return Result.success()
    }
}

/** One waiting job for the earliest prompt. It needs a network and a battery that isn't low, and it uses no exact alarm. */
internal class WorkWakeUp(private val context: Context, private val now: () -> Long = System::currentTimeMillis) : WakeUp {
    override fun at(epochMs: Long?, fromRun: Boolean) {
        // Someone without scheduled prompts never needs WorkManager, not even to cancel.
        if (epochMs == null && !File(context.filesDir, ScheduledPrompts.FILE).exists()) return
        val work = WorkManager.getInstance(context)
        if (epochMs == null) {
            // The run that asks is about to end by itself.
            if (!fromRun) work.cancelUniqueWork(SCHEDULE_WORK)
            return
        }
        val request = OneTimeWorkRequest.Builder(PromptWorker::class.java)
            .setInitialDelay((epochMs - now()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
            .build()
        // Replacing would stop the run that asks, so its successor lines up behind it.
        work.enqueueUniqueWork(SCHEDULE_WORK, if (fromRun) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE, request)
    }
}

internal class SavedScheduleConnection(private val context: Context) : ScheduleConnection {
    /** Only a key that is kept on the phone counts. One that lives in memory is gone when Pagoda runs in the background. */
    override fun config(chosen: ChatConnectionPreference): RelayConfig? = chosen.applyTo(SharedPrefsRelayConfigStore(context).loadConfig())
    override fun key(config: RelayConfig): String? =
        if (config.rememberTokenInKeystore) runCatching { AndroidKeystoreCredentialStore(context).getToken(config) }.getOrNull() else null
}

/** Says that an answer is there, never what was asked or answered. */
internal class ScheduleNotifications(private val context: Context) {
    fun show(name: String, answered: Boolean) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.schedule), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(name, NOTIFICATION_ID, Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_orbit_glyph)
            .setContentTitle(name)
            .setContentText(context.getString(if (answered) R.string.schedule_ready else R.string.schedule_not_answered))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build())
    }
}

internal fun openSchedule(app: OrbitApp): ScheduledPrompts {
    val images = AndroidContentImagePayloadLoader(app)
    val backend by lazy {
        RoutingChatBackend(HttpGeminiHydrogenRelayBackend(imageLoader = images), HttpGoogleAiStudioBackend(imageLoader = images),
            HttpAnthropicMessagesBackend(imageLoader = images), pcBackend = com.hydrogen.ai.network.PcModelBackend.create(app))
    }
    val notifications = ScheduleNotifications(app)
    return ScheduledPrompts(File(app.filesDir, ScheduledPrompts.FILE), SavedScheduleConnection(app), { backend }, WorkWakeUp(app), notifications::show)
}
