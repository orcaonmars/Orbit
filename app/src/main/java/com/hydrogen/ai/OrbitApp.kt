package com.hydrogen.ai

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.work.Configuration
import com.hydrogen.ai.backup.OnlineBackup
import com.hydrogen.ai.data.ProfileContext
import com.hydrogen.ai.data.Profiles
import com.hydrogen.ai.data.profile
import com.hydrogen.ai.mcp.McpServers
import com.hydrogen.ai.schedule.ScheduledPrompts
import com.hydrogen.ai.schedule.openSchedule

/** Opens the chosen profile before any store reads a file. Activities and services take theirs from here. */
class OrbitApp : Application(), Configuration.Provider {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(
        // An isolated service only receives its model descriptor; never initialize app profile storage there.
        if (base.applicationInfo.uid == android.os.Process.myUid()) Profiles.open(base) else base,
    )

    /** One for the whole run: a sign-in can come back while no screen is open. */
    val toolServers: McpServers by lazy { McpServers.open(this) }
    internal val onlineBackup: OnlineBackup by lazy { OnlineBackup.open(this) }
    /** Shared by the settings page and the background run, so both see the same list. */
    internal val scheduledPrompts: ScheduledPrompts by lazy { openSchedule(this) }
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()

    internal val chatVisible = kotlinx.coroutines.flow.MutableStateFlow(false)
    private var chatWindows = 0
    internal fun chatWindow(started: Boolean) {
        chatWindows = (chatWindows + if (started) 1 else -1).coerceAtLeast(0)
        chatVisible.value = chatWindows > 0
    }
}

/** For an activity or service: the same profile as the running application, even if another one was chosen since. */
internal fun Context.inOpenProfile(): Context = ProfileContext(this, applicationContext?.profile ?: Profiles.MAIN)

/** Ends this run and starts Pagoda again. A new process is the only way to leave nothing of the old profile in memory. */
internal fun restartOrbit(context: Context) {
    context.startActivity(Intent.makeRestartActivityTask(ComponentName(context, MainActivity::class.java)))
    Runtime.getRuntime().exit(0)
}
