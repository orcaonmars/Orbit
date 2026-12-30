package com.hydrogen.ai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.model.offline.ModelPriority
import com.hydrogen.ai.model.offline.PhoneModelRating
import com.hydrogen.ai.model.offline.PhoneWordSpeed
import com.hydrogen.ai.model.offline.WordSpeedBand
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.round

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhoneModelPriorityChooser(
    selected: ModelPriority, onSelect: (ModelPriority) -> Unit, modifier: Modifier = Modifier
) {
    val res = LocalResources.current
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(space.xs)) {
        Text(res.getString(R.string.phone_rating_priority), Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleSmall, color = colors.text)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // At larger text sizes or a narrow column, let every choice use a full row. The
            // compact chips remain on ordinary-width screens.
            val stacked = maxWidth < 280.dp || LocalDensity.current.fontScale >= 1.5f
            if (stacked) {
                // At very narrow widths the selected check must not eat the label's line.
                val checkBelow = maxWidth < 200.dp
                Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                    for (priority in ModelPriority.entries) {
                        PhonePriorityChoice(priority, selected, onSelect, Modifier.fillMaxWidth(),
                            expanded = true, checkBelow = checkBelow)
                    }
                }
            } else {
                FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(space.xs),
                    verticalArrangement = Arrangement.spacedBy(space.xs)) {
                    for (priority in ModelPriority.entries) PhonePriorityChoice(priority, selected, onSelect)
                }
            }
        }
    }
}

@Composable
private fun PhonePriorityChoice(
    priority: ModelPriority,
    selected: ModelPriority,
    onSelect: (ModelPriority) -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    checkBelow: Boolean = false,
) {
    val res = LocalResources.current
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    val chosen = priority == selected
    val label = res.getString(when (priority) {
        ModelPriority.FASTEST -> R.string.phone_rating_fastest
        ModelPriority.BALANCED -> R.string.phone_rating_balanced
        ModelPriority.QUALITY -> R.string.phone_rating_quality_first
    })
    val target = modifier.clip(OrbitTheme.shapes.m)
        .background(if (chosen) colors.surface2 else colors.surface)
        .orbitChoice(chosen) { if (!chosen) onSelect(priority) }
        .heightIn(min = space.touch).widthIn(min = space.touch)
        .padding(horizontal = space.s, vertical = space.xs)
    if (checkBelow) {
        Column(target, verticalArrangement = Arrangement.spacedBy(space.xs)) {
            Text(label, Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelMedium, color = colors.text)
            if (chosen) Icon(OrbitIcons.Check, null, Modifier.size(OrbitTheme.icon.s), tint = colors.text)
        }
    } else {
        Row(target, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(space.xs)) {
            if (chosen) Icon(OrbitIcons.Check, null, Modifier.size(OrbitTheme.icon.s), tint = colors.text)
            Text(label, if (expanded) Modifier.weight(1f) else Modifier,
                style = MaterialTheme.typography.labelMedium, color = colors.text)
        }
    }
}

/** The caller passes the ranked candidate or null after its candidates have finished loading. */
@Composable
internal fun PhoneModelRecommendation(
    modelName: String?, priority: ModelPriority, tight: Boolean = false, modifier: Modifier = Modifier
) {
    val res = LocalResources.current
    if (modelName == null) {
        Text(res.getString(R.string.phone_rating_none), modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium, color = OrbitTheme.colors.muted)
        return
    }
    val reason = when (priority) {
        ModelPriority.FASTEST -> if (tight) R.string.phone_rating_tight_fast else R.string.phone_rating_why_fast
        ModelPriority.BALANCED -> if (tight) R.string.phone_rating_tight_balanced else R.string.phone_rating_why_balanced
        ModelPriority.QUALITY -> if (tight) R.string.phone_rating_tight_quality else R.string.phone_rating_why_quality
    }
    // The summary sits above the choice controls. Announce changes to both lines together without
    // moving accessibility focus away from the choice a person just pressed.
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {
        heading()
        liveRegion = LiveRegionMode.Polite
    }, verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
        Text(res.getString(R.string.phone_rating_recommended, modelName),
            style = MaterialTheme.typography.titleMedium, color = OrbitTheme.colors.text)
        Text(res.getString(reason), style = MaterialTheme.typography.bodyMedium, color = OrbitTheme.colors.muted)
    }
}

@Composable
internal fun PhoneModelRatingLines(rating: PhoneModelRating, modifier: Modifier = Modifier) {
    val res = LocalResources.current
    val speed = rating.speed
    val colors = OrbitTheme.colors
    val type = MaterialTheme.typography
    Column(modifier, verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xxs)) {
        if (speed == null) {
            Text(res.getString(R.string.phone_rating_speed_unknown), style = type.bodySmall, color = colors.muted)
        } else {
            val band = when (speed.band) {
                WordSpeedBand.SLOW -> R.string.phone_rating_slow
                WordSpeedBand.STEADY -> R.string.phone_rating_steady
                WordSpeedBand.FAST -> R.string.phone_rating_fast
            }
            val rate = speed.wordsPerSecond
            val number = formatPhoneWordsPerSecond(speed, res.configuration.locales[0])
            val line = when {
                rate < 0.1 -> R.string.phone_rating_speed_low
                speed.measured -> R.string.phone_rating_speed
                else -> R.string.phone_rating_speed_approx
            }
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Text(res.getString(line, res.getString(band), number), style = type.bodyMedium, color = colors.text)
                Text(res.getString(if (speed.measured) R.string.phone_rating_source_measured
                    else R.string.phone_rating_source_estimate), style = type.bodySmall, color = colors.muted)
            }
        }
        val quality = rating.quality?.let { res.getString(R.string.phone_rating_quality, it) }
            ?: res.getString(R.string.phone_rating_quality_unknown)
        Text(quality, style = type.bodyMedium, color = colors.text)
    }
}

/** Preserve the true band when ordinary rounding would cross a speed boundary, without changing the ranking. */
internal fun formatPhoneWordsPerSecond(speed: PhoneWordSpeed, locale: Locale): String {
    val rate = speed.wordsPerSecond
    val crossesBand = rate >= 1.0 && speed.copy(wordsPerSecond = round(rate)).band != speed.band
    return NumberFormat.getNumberInstance(locale).apply {
        maximumFractionDigits = when {
            crossesBand -> 2
            rate < 1.0 -> 1
            else -> 0
        }
        if (crossesBand) roundingMode = RoundingMode.DOWN
    }.format(rate.coerceAtLeast(0.1))
}

@Composable
internal fun PhoneModelSpeedTestAction(
    running: Boolean, onTest: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    modelName: String? = null
) {
    val res = LocalResources.current
    val description = modelName?.let { name -> res.getString(
        if (running) R.string.phone_rating_testing_named else R.string.phone_rating_test_speed_named, name
    ) }
    // A row may contain one of many identically titled buttons. Keep the visible label short,
    // but give TalkBack the exact model that this action will test.
    val accessible = if (description == null) modifier else modifier.semantics { contentDescription = description }
    OrbitButton(text = res.getString(if (running) R.string.phone_rating_testing else R.string.phone_rating_test_speed),
        onClick = onTest, modifier = accessible, style = OrbitButtonStyle.Secondary, enabled = enabled, loading = running)
}
