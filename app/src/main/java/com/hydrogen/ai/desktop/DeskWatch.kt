package com.hydrogen.ai.desktop

/**
 * Plain continuity status words, matching Orbit Desktop (src/continuity-status.ts).
 * Kept free of Android and Compose so the JVM unit tests can cover every mapping.
 */
internal enum class WatchLabel(val text: String) {
    Watching("Watching"),
    Restarted("Restarted"),
    NeedsYou("Needs you"),
    Paused("Paused"),
    Done("Done"),
    Off("Off")
}

internal enum class WatchTone { Quiet, Active, Attention }

internal data class WatchView(val label: WatchLabel, val detail: String, val tone: WatchTone) {
    /** One sentence for screen readers: the word first, then what it means. */
    val accessibleLabel: String get() = "Status: ${label.text}. $detail"
}

internal object DeskWatch {
    private val unknown = WatchView(WatchLabel.Off, "Status not available. Check this task on your PC.", WatchTone.Quiet)

    /**
     * A fleet task view from fleet.list. The phone gets no turn list, so a running task whose health
     * is `stalled` stands in for the desktop's stalled-turn count: Orbit restarts those steps.
     */
    fun fleet(status: String?, health: String? = null): WatchView = when (status?.trim()) {
        "running" -> if (health?.trim() == "stalled") {
            WatchView(WatchLabel.Restarted, "Orbit restarted this task after a silent step.", WatchTone.Active)
        } else {
            WatchView(WatchLabel.Watching, "Orbit is watching this task and will restart it if it stalls.", WatchTone.Active)
        }
        "queued" -> WatchView(WatchLabel.Watching, "Waiting to start.", WatchTone.Quiet)
        "waiting-key" -> WatchView(WatchLabel.Watching, "Waiting for a free key.", WatchTone.Quiet)
        "needs-attention" -> WatchView(
            WatchLabel.NeedsYou, "Orbit needs an answer or a decision before it can go on.", WatchTone.Attention
        )
        "paused" -> WatchView(WatchLabel.Paused, "Paused. Resume to continue.", WatchTone.Quiet)
        "stopped" -> WatchView(WatchLabel.Paused, "Stopped. Resume to start again.", WatchTone.Quiet)
        "done" -> WatchView(WatchLabel.Done, "Finished.", WatchTone.Quiet)
        else -> unknown
    }

    /** A coding task summary (TaskSummary): `state` plus the number of steps waiting for review. */
    fun task(state: String?, pending: Int = 0): WatchView {
        if (pending > 0) {
            val steps = if (pending == 1) "1 step needs" else "$pending steps need"
            return WatchView(WatchLabel.NeedsYou, "$steps your review.", WatchTone.Attention)
        }
        return when (state?.trim()) {
            "working" -> WatchView(WatchLabel.Watching, "Running on your PC.", WatchTone.Active)
            "waiting" -> WatchView(WatchLabel.NeedsYou, "Check Orbit Desktop for the next step.", WatchTone.Attention)
            "finished" -> WatchView(WatchLabel.Done, "Finished.", WatchTone.Quiet)
            "idle" -> WatchView(WatchLabel.Paused, "Not running. Send a message to continue.", WatchTone.Quiet)
            else -> unknown
        }
    }
}
