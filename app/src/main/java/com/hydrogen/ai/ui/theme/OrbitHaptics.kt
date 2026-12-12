package com.hydrogen.ai.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * Wraps the platform haptics so the Appearance switch silences every tap in one place. Every call site keeps using
 * LocalHapticFeedback, so nothing has to check the preference itself.
 *
 * Cue mapping (docs/ORBIT_DESIGN.md, "Haptics"): send = Confirm, first word = light tick, finished = none,
 * long press = LongPress, toggles, chips and accents = SegmentTick, error = Reject.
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
