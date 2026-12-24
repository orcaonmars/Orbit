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
 * Cue mapping: send, stop, copy, voice start and end, a picked suggestion, an opened chat = [lightTick];
 * switches = [toggled]; one choice out of several = [segmentTick]; long press = LongPress;
 * a batch of photos or a run over a minute that finishes on screen = [confirm]; a failed send or run = [reject].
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

internal fun HapticFeedback.segmentTick() = play(HapticFeedbackType.SegmentTick)

/** Android 14 added separate on and off effects. */
internal fun HapticFeedback.toggled(on: Boolean, sdk: Int = Build.VERSION.SDK_INT) = play(when {
    sdk < Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> HapticFeedbackType.SegmentTick
    on -> HapticFeedbackType.ToggleOn
    else -> HapticFeedbackType.ToggleOff
})

/** Android 11 added the confirming effect. */
internal fun HapticFeedback.confirm(sdk: Int = Build.VERSION.SDK_INT) =
    play(if (sdk >= Build.VERSION_CODES.R) HapticFeedbackType.Confirm else HapticFeedbackType.LongPress)

internal fun HapticFeedback.reject() = play(HapticFeedbackType.Reject)
