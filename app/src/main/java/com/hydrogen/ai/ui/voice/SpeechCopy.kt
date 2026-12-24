package com.hydrogen.ai.ui.voice

import android.content.res.Resources
import com.hydrogen.ai.R
import com.hydrogen.ai.model.Dictation

internal fun speechPrivacy(resources: Resources, local: Boolean): String =
    resources.getString(if (local) R.string.ui_speech_is_turned_into_text_on_this_phone else R.string.ui_your_phone_s_speech_service_turns_speech_into_text)

/** Called only for recognizer notices, never on captured speech, drafts or model answers. */
internal fun speechNotice(resources: Resources, message: String): String {
    val label = when (message) {
        Dictation.NO_SPEECH_MESSAGE -> R.string.ui_didn_t_catch_that_try_again
        Dictation.SERVICE_RETRY_MESSAGE -> R.string.locale_on_device_speech_stopped_tap_to_try_your
        Dictation.MIC_PERMISSION_MESSAGE -> R.string.ui_orbit_needs_the_microphone_to_hear_you
        Dictation.UNAVAILABLE_MESSAGE -> R.string.ui_this_phone_has_no_speech_service_orbit_can_use
        "Your phone's speech recognition needs the internet. Check your network, then try again." -> R.string.locale_your_phone_s_speech_service_needs_a_connection
        "Couldn't use the microphone. Close other apps that are using it, then try again." -> R.string.locale_couldn_t_use_the_microphone_close_other_apps
        "Your phone's speech recognition is busy. Wait a moment, then try again." -> R.string.locale_your_phone_s_speech_service_is_busy_wait
        "Your phone's speech recognition doesn't have your language yet. Add it in the phone's settings." -> R.string.locale_your_phone_s_speech_service_doesn_t_have
        "Speech input stopped. Try again." -> R.string.locale_speech_input_stopped_try_again
        else -> return message
    }
    return resources.getString(label)
}
