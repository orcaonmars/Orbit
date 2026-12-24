package com.hydrogen.ai.ui.theme

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/** WAITING is a run that needs an answer or is paused: it hasn't ended, and its time still counts. */
internal enum class RunStage { RUNNING, WAITING, DONE, FAILED, STOPPED }

internal enum class RunCue { FINISHED, FAILED }

/** A shorter run ends while the person is still looking, so it doesn't need a cue. */
internal const val LONG_RUN_MS = 60_000L

/** Which runs ended while they were on screen. A run that had already ended when it was first seen says nothing. */
internal class RunWatch(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private val since = mutableMapOf<String, Long>()

    /** At most one cue per update, and a failure wins. */
    fun update(runs: Map<String, RunStage>): RunCue? {
        since.keys.retainAll(runs.keys)
        val cues = runs.mapNotNull { (id, stage) ->
            when (stage) {
                RunStage.RUNNING -> { since.getOrPut(id, now); null }
                RunStage.WAITING -> null
                RunStage.STOPPED -> { since.remove(id); null }
                RunStage.FAILED -> since.remove(id)?.let { RunCue.FAILED }
                RunStage.DONE -> since.remove(id)?.let { from -> RunCue.FINISHED.takeIf { now() - from > LONG_RUN_MS } }
            }
        }
        return RunCue.FAILED.takeIf { it in cues } ?: cues.firstOrNull()
    }

    /** Nobody is looking any more. What ends from here on is news for a notification, not for the hand. */
    fun leave() = since.clear()
}

/** Lets the hand feel a long run finish, or any run fail, while this screen shows it. */
@Composable
internal fun RunFeedback(runs: Map<String, RunStage>) {
    val haptics = LocalHapticFeedback.current
    val watch = remember { RunWatch() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { watch.leave() }
    LaunchedEffect(runs) {
        when (watch.update(runs)) {
            RunCue.FINISHED -> haptics.confirm()
            RunCue.FAILED -> haptics.reject()
            null -> Unit
        }
    }
}
