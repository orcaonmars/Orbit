package com.hydrogen.ai

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.hydrogen.ai.backup.OnlineBackup
import com.hydrogen.ai.data.ProfileContext
import com.hydrogen.ai.data.Profiles
import com.hydrogen.ai.data.profile
import com.hydrogen.ai.mcp.McpServers

/** Opens the chosen profile before any store reads a file. Activities and services take theirs from here. */
class OrbitApp : Application() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(Profiles.open(base))

    /** One for the whole run: a sign-in can come back while no screen is open. */
    val toolServers: McpServers by lazy { McpServers.open(this) }
    internal val onlineBackup: OnlineBackup by lazy { OnlineBackup.open(this) }
}

/** For an activity or service: the same profile as the running application, even if another one was chosen since. */
internal fun Context.inOpenProfile(): Context = ProfileContext(this, applicationContext?.profile ?: Profiles.MAIN)

/** Ends this run and starts Orbit again. A new process is the only way to leave nothing of the old profile in memory. */
internal fun restartOrbit(context: Context) {
    context.startActivity(Intent.makeRestartActivityTask(ComponentName(context, MainActivity::class.java)))
    Runtime.getRuntime().exit(0)
}
