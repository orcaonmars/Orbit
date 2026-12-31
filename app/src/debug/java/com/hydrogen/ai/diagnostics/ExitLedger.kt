package com.hydrogen.ai.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.util.concurrent.Executors

internal data class ExitStamp(val time: Long, val reason: Int) {
    fun encode() = "$time:$reason"
    companion object {
        fun decode(row: String): ExitStamp? {
            val parts = row.split(':')
            if (parts.size != 2) return null
            return ExitStamp(parts[0].toLongOrNull() ?: return null, parts[1].toIntOrNull() ?: return null)
                .takeIf { it.time > 0 && it.reason >= 0 }
        }
    }
}

internal object ExitLedger {
    private val worker = Executors.newSingleThreadExecutor()
    private const val PREFS = "debug_exit_history"
    private const val ROWS = "stamps"

    fun refresh(context: Context, done: ((List<ExitStamp>) -> Unit)? = null) {
        worker.execute {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val previous = prefs.getString(ROWS, null).orEmpty().lineSequence().mapNotNull(ExitStamp::decode).toList()
            val latest = if (Build.VERSION.SDK_INT >= 30) {
                try {
                    context.getSystemService(ActivityManager::class.java)
                        ?.getHistoricalProcessExitReasons(context.packageName, 0, 8).orEmpty()
                        .map { ExitStamp(it.timestamp, it.reason) }
                } catch (_: SecurityException) { emptyList() }
            } else emptyList()
            val rows = (latest + previous).distinct().sortedByDescending { it.time }.take(8)
            if (rows != previous) prefs.edit().putString(ROWS, rows.joinToString("\n") { it.encode() }).apply()
            done?.invoke(rows)
        }
    }
}
