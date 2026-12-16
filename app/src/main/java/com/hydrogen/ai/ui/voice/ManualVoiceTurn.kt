package com.hydrogen.ai.ui.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hydrogen.ai.model.Dictation

/**
 * A manual turn needs two events, in either order: final words from Android and
 * completion of the same gesture. A recognizer may finish before the finger lifts.
 * No pending transcript or gesture survives disposal or cancellation.
 */
internal class ManualVoiceTurn(context: Context, private val speech: InAppSpeech) {
    private val app = context.applicationContext
    private val focus = SpeechFocus(app)

    private class Turn(val held: Boolean, val onSend: (String) -> Unit, val onError: (String) -> Unit) {
        var words by mutableStateOf<String?>(null)
        var finished by mutableStateOf(false)
    }

    private var current by mutableStateOf<Turn?>(null)
    val active get() = current != null
    val held get() = current?.held == true
    val finishing get() = current?.finished == true
    val preview get() = current?.words

    private fun permitted() = app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

    /** Returns the up/cancel handler for this press only. The accessible button uses [finishTap]. */
    fun begin(held: Boolean, onSend: (String) -> Unit, onError: (String) -> Unit): ((Boolean) -> Unit)? {
        if (active || !speech.inForeground || speech.active) return null
        if (!permitted()) {
            onError(Dictation.MIC_PERMISSION_MESSAGE)
            return null
        }
        val turn = Turn(held, onSend, onError)
        current = turn
        if (!focus.acquire { fail(turn, "Recording interrupted. Try again.") }) {
            fail(turn, "Another app is using audio. Try again when it’s finished.")
            return null
        }
        // Do not attach a new listener to a recognizer that can still deliver an old result.
        speech.release()
        speech.start(
            InAppSpeech.Mode.TURN,
            onResult = { words ->
                if (current === turn) {
                    if (words.isNullOrBlank()) fail(turn, Dictation.NO_SPEECH_MESSAGE)
                    else {
                        turn.words = words
                        if (turn.finished) send(turn, words)
                    }
                }
            },
            onFailure = { fail(turn, it) },
            retryBusy = false
        )
        return { released ->
            if (current === turn && !turn.finished) {
                if (released) finish(turn) else cancel()
            }
        }
    }

    fun finishTap() {
        current?.takeIf { !it.held && !it.finished }?.let(::finish)
    }

    private fun finish(turn: Turn) {
        turn.finished = true
        val words = turn.words
        if (words == null) speech.finish() else send(turn, words)
    }

    private fun send(turn: Turn, words: String) {
        cancel()
        if (!speech.inForeground) return
        if (permitted()) turn.onSend(words) else turn.onError(Dictation.MIC_PERMISSION_MESSAGE)
    }

    private fun fail(turn: Turn, message: String) {
        if (current !== turn) return
        cancel()
        turn.onError(message)
    }

    fun cancel() {
        if (!active) return
        current = null
        speech.release()
        focus.release()
    }
}
