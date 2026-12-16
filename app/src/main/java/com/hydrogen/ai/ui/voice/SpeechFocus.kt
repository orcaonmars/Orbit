package com.hydrogen.ai.ui.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

/** Give calls and other audio priority. A loss ends playback; a gain never switches the mic on. */
internal class SpeechFocus(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var request: AudioFocusRequest? = null
    val attributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    fun acquire(stop: () -> Unit): Boolean {
        release()
        val manager = audio ?: return false
        lateinit var next: AudioFocusRequest
        next = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ change ->
                if (change < 0 && request === next) stop()
            }, Handler(Looper.getMainLooper()))
            .build()
        val granted = runCatching {
            manager.requestAudioFocus(next) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }.getOrDefault(false)
        if (granted) request = next
        return granted
    }

    fun release() {
        val old = request ?: return
        request = null
        runCatching { audio?.abandonAudioFocusRequest(old) }
    }
}
