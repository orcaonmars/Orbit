package com.hydrogen.ai.desktop

import android.content.res.Resources
import com.hydrogen.ai.R

/**
 * Plain continuity status words, matching Pagoda Desktop (src/continuity-status.ts).
 * Kept free of Android and Compose so the JVM unit tests can cover every mapping.
 */
internal enum class WatchLabel(val text: String, val labelRes: Int) {
    Watching("Watching", R.string.ui_watching),
    Restarted("Restarted", R.string.ui_restarted),
    NeedsYou("Needs you", R.string.ui_needs_you),
    Paused("Paused", R.string.ui_paused),
    Done("Done", R.string.studio_settings_done),
    Off("Off", R.string.ui_off)
}

internal enum class WatchTone { Quiet, Active, Attention }

internal data class WatchView(
    val label: WatchLabel, val detail: String, val tone: WatchTone,
    val detailRes: Int, val count: Int? = null
) {
    fun localizedDetail(resources: Resources): String =
        if (count == null) resources.getString(detailRes) else resources.getString(detailRes, count)

    /** One sentence for screen readers: the word first, then what it means. */
    val accessibleLabel: String get() = "Status: ${label.text}. $detail"
}

internal object DeskWatch {
    private val unknown = WatchView(WatchLabel.Off, "Status not available. Check this task on your PC.", WatchTone.Quiet, R.string.ui_status_not_available_check_this_task_on_your_pc)

    /**
     * A fleet task view from fleet.list. The phone gets no turn list, so a running task whose health
     * is `stalled` stands in for the desktop's stalled-turn count: Pagoda restarts those steps.
     */
    fun fleet(status: String?, health: String? = null): WatchView = when (status?.trim()) {
        "running" -> if (health?.trim() == "stalled") {
            WatchView(WatchLabel.Restarted, "Pagoda restarted this task after a silent step.", WatchTone.Active, R.string.ui_orbit_restarted_this_task_after_a_silent_step)
        } else {
            WatchView(WatchLabel.Watching, "Pagoda is watching this task and will restart it if it stalls.", WatchTone.Active, R.string.ui_orbit_is_watching_this_task_and_will_restart_it)
        }
        "queued" -> WatchView(WatchLabel.Watching, "Waiting to start.", WatchTone.Quiet, R.string.ui_waiting_to_start)
        "waiting-key" -> WatchView(WatchLabel.Watching, "Waiting for a free key.", WatchTone.Quiet, R.string.ui_waiting_for_a_free_key)
        "needs-attention" -> WatchView(
            WatchLabel.NeedsYou, "Pagoda needs an answer or a decision before it can go on.", WatchTone.Attention, R.string.ui_orbit_needs_an_answer_or_a_decision_before_it
        )
        "paused" -> WatchView(WatchLabel.Paused, "Paused. Resume to continue.", WatchTone.Quiet, R.string.ui_paused_resume_to_continue)
        "stopped" -> WatchView(WatchLabel.Paused, "Stopped. Resume to start again.", WatchTone.Quiet, R.string.ui_stopped_resume_to_start_again)
        "done" -> WatchView(WatchLabel.Done, "Finished.", WatchTone.Quiet, R.string.ui_finished)
        else -> unknown
    }

    /** A coding task summary (TaskSummary): `state` plus the number of steps waiting for review. */
    fun task(state: String?, pending: Int = 0): WatchView {
        if (pending > 0) {
            val steps = if (pending == 1) "1 step needs" else "$pending steps need"
            return WatchView(
                WatchLabel.NeedsYou, "$steps your review.", WatchTone.Attention,
                if (pending == 1) R.string.ui_1_step_needs_your_review else R.string.ui_1_d_steps_need_your_review,
                pending.takeIf { it != 1 }
            )
        }
        return when (state?.trim()) {
            "working" -> WatchView(WatchLabel.Watching, "Running on your PC.", WatchTone.Active, R.string.ui_running_on_your_pc_865c00f)
            "waiting" -> WatchView(WatchLabel.NeedsYou, "Check Pagoda Desktop for the next step.", WatchTone.Attention, R.string.ui_check_orbit_desktop_for_the_next_step)
            "finished" -> WatchView(WatchLabel.Done, "Finished.", WatchTone.Quiet, R.string.ui_finished)
            "idle" -> WatchView(WatchLabel.Paused, "Not running. Send a message to continue.", WatchTone.Quiet, R.string.ui_not_running_send_a_message_to_continue)
            else -> unknown
        }
    }
}
