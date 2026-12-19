package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.hydrogen.ai.model.StartGreeting
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.delay
import java.time.LocalTime

/** Refresh on return and at the next minute boundary, including after a time-zone change. */
@Composable
internal fun rememberLocalHour(): Int {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val hour by produceState(initialValue = LocalTime.now().hour, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = LocalTime.now()
                value = now.hour
                delay(millisUntilNextMinute(now))
            }
        }
    }
    return hour
}

internal fun millisUntilNextMinute(now: LocalTime): Long =
    60_000L - (now.second * 1_000L + now.nano / 1_000_000L)

/** The same planet on every empty chat. Only the caption changes with the kind of chat. */
@Composable
internal fun EmptyChatGreeting(hour: Int, name: String?, contextTitle: String?, heroSize: Dp) {
    val resources = LocalResources.current
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val type = OrbitTheme.type
    // The moon rests on the near side by day and the far side at night. No looping animation.
    OrbitHero(heroSize, StartGreeting.skyPosition(hour * 60).day, Modifier.testTag("emptyChatPlanet"))
    Spacer(Modifier.height(if (heroSize <= 120.dp) space.s else space.l))
    if (contextTitle != null) {
        Text(
            text = contextTitle,
            style = type.labelLarge,
            color = colors.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().semantics { heading() }
        )
        Spacer(Modifier.height(space.xs))
    }
    Text(
        text = StartGreeting.greeting(hour, name) { period, firstName ->
            val base = resources.getString(when (period) {
                StartGreeting.Period.MORNING -> R.string.ui_good_morning
                StartGreeting.Period.AFTERNOON -> R.string.ui_good_afternoon
                StartGreeting.Period.EVENING -> R.string.ui_good_evening
                StartGreeting.Period.LATE -> R.string.ui_still_up
            })
            if (firstName == null) base else resources.getString(R.string.ui_, base, firstName)
        },
        style = if (heroSize <= 120.dp) type.headlineSmall else type.displaySmall,
        color = colors.text,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().semantics { if (contextTitle == null) heading() }
    )
}
