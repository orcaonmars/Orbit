package com.hydrogen.ai.ui.theme

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * Wraps the platform haptics so the Appearance switch silences every tap in one place. Every call site keeps using
 * LocalHapticFeedback, so nothing has to check the preference itself.
 *
 * Cue mapping: send, stop, copy, voice start and end, a picked suggestion, an opened chat,
 * the opened chat list = [lightTick]; switches = [toggled]; one choice out of several = [segmentTick];
 * a long press = [longPress]; an approval, a batch of photos or a run over a minute that finishes on screen
 * = [confirm]; a refusal, a failed send or run = [reject].
 * Nothing on tokens, scrolling or typing.
 */
internal class GatedHapticFeedback(
    private val inner: HapticFeedback,
    private val enabled: Boolean
) : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        if (enabled) inner.performHapticFeedback(hapticFeedbackType)
    }
}

@Composable
internal fun rememberGatedHaptics(enabled: Boolean): HapticFeedback {
    val inner = LocalHapticFeedback.current
    return remember(inner, enabled) { GatedHapticFeedback(inner, enabled) }
}

/** A missing haptic service must not prevent the action. */
private fun HapticFeedback.play(type: HapticFeedbackType) {
    runCatching { performHapticFeedback(type) }
}

/** A small platform tick. */
internal fun HapticFeedback.lightTick() = play(HapticFeedbackType.TextHandleMove)

internal fun HapticFeedback.longPress() = play(HapticFeedbackType.LongPress)

/** Android 14 added this effect. An older phone stays still. */
internal fun HapticFeedback.segmentTick(sdk: Int = Build.VERSION.SDK_INT) {
    if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) play(HapticFeedbackType.SegmentTick)
}

/** Android 14 added separate on and off effects. A switch on an older phone stays still. */
internal fun HapticFeedback.toggled(on: Boolean, sdk: Int = Build.VERSION.SDK_INT) {
    if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) play(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
}

/** Android 11 added the confirming effect. */
internal fun HapticFeedback.confirm(sdk: Int = Build.VERSION.SDK_INT) =
    play(if (sdk >= Build.VERSION_CODES.R) HapticFeedbackType.Confirm else HapticFeedbackType.LongPress)

/** Android 11 added the rejecting effect. An older phone shows the failure and stays still. */
internal fun HapticFeedback.reject(sdk: Int = Build.VERSION.SDK_INT) {
    if (sdk >= Build.VERSION_CODES.R) play(HapticFeedbackType.Reject)
}
