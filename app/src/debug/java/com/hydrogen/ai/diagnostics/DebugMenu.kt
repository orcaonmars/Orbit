package com.hydrogen.ai.diagnostics

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView
import com.hydrogen.ai.R
import java.text.DateFormat
import java.util.Date

/** Read-only and available only as this debug build's app settings activity. */
class DebugMenu : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val body = TextView(this).apply {
            val inset = (20 * resources.displayMetrics.density).toInt()
            setPadding(inset, inset, inset, inset)
            textSize = 18f
            text = getString(R.string.debug_history_loading)
            accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        setContentView(ScrollView(this).apply { addView(body) })
        if (Build.VERSION.SDK_INT < 30) {
            body.setText(R.string.debug_history_unsupported)
            return
        }
        ExitLedger.refresh(applicationContext) { rows ->
            runOnUiThread {
                if (!isDestroyed && !isFinishing) {
                    val labels = resources.getStringArray(R.array.debug_exit_reasons)
                    body.text = if (rows.isEmpty()) getString(R.string.debug_history_empty) else
                        rows.joinToString("\n\n") { row ->
                            getString(R.string.debug_exit_row, DateFormat.getDateTimeInstance().format(Date(row.time)),
                                labels.getOrElse(row.reason) { getString(R.string.debug_other_reason, row.reason) })
                        }
                }
            }
        }
    }
}
