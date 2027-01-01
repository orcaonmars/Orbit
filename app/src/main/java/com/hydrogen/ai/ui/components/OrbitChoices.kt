package com.hydrogen.ai.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.ui.theme.accentEdge
import com.hydrogen.ai.ui.theme.segmentTick
import com.hydrogen.ai.ui.theme.toggled

/** A row with a switch or checkbox: a tap anywhere turns it on or off, and can be felt. */
@Composable
internal fun Modifier.orbitToggle(
    value: Boolean, enabled: Boolean = true, role: Role = Role.Switch, onValueChange: (Boolean) -> Unit
): Modifier {
    val haptics = LocalHapticFeedback.current
    return toggleable(value, enabled, role) { on ->
        haptics.toggled(on)
        onValueChange(on)
    }
}

/** The switch at the end of a row. It only shows the state: the row takes the tap, with [orbitToggle]. */
@Composable
internal fun OrbitSwitch(checked: Boolean, enabled: Boolean = true) {
    val colors = OrbitTheme.colors
    Switch(checked, onCheckedChange = null, enabled = enabled, colors = SwitchDefaults.colors(
        checkedTrackColor = colors.accentFill, checkedThumbColor = colors.onAccent, checkedBorderColor = colors.accentEdge,
        uncheckedTrackColor = colors.surface2, uncheckedThumbColor = colors.fieldLine, uncheckedBorderColor = colors.fieldLine
    ))
}

/** One choice out of several: a radio row, a tab or a swatch. Tapping the current choice again changes nothing, so it stays still. */
@Composable
internal fun Modifier.orbitChoice(
    selected: Boolean, enabled: Boolean = true, role: Role = Role.RadioButton, onClick: () -> Unit
): Modifier {
    val haptics = LocalHapticFeedback.current
    return selectable(selected, enabled, role) {
        if (!selected) haptics.segmentTick()
        onClick()
    }
}

/** The stock filter chip with a tick when it is tapped. */
@Composable
internal fun OrbitFilterChip(
    selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, leadingIcon: (@Composable () -> Unit)? = null,
    colors: SelectableChipColors = FilterChipDefaults.filterChipColors(),
    border: BorderStroke? = FilterChipDefaults.filterChipBorder(enabled, selected)
) {
    val haptics = LocalHapticFeedback.current
    FilterChip(selected, { haptics.segmentTick(); onClick() }, label, modifier, enabled, leadingIcon, colors = colors, border = border)
}
