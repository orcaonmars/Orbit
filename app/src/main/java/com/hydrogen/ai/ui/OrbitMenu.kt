package com.hydrogen.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MenuDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * Pagoda's pop-up menu: a rounded floating card with a soft shadow and a hairline edge, roomier than the stock
 * Material menu. Every menu in the app goes through this so they all look the same.
 */
@Composable
fun OrbitMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 6.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val arrival = if (expanded) Modifier.orbitLift(fast = true) else Modifier
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.widthIn(min = 220.dp).padding(horizontal = space.s).then(arrival),
        offset = offset,
        shape = OrbitTheme.shapes.l,
        containerColor = colors.surface2,
        tonalElevation = 0.dp,
        shadowElevation = 12.dp,
        border = BorderStroke(1.dp, colors.line),
        content = content
    )
}

/** One row in an [OrbitMenu]: icon, label, a little rounding on press, and comfortable height. */
@Composable
fun OrbitMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true
) {
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val textColor = if (enabled) colors.text else colors.faint
    CompositionLocalProvider(LocalContentColor provides textColor) {
        DropdownMenuItem(
            text = {
                CompositionLocalProvider(LocalContentColor provides textColor) {
                    androidx.compose.material3.ProvideTextStyle(OrbitTheme.type.bodyMedium) { text() }
                }
            },
            onClick = onClick,
            modifier = modifier.clip(OrbitTheme.shapes.m),
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            enabled = enabled,
            colors = MenuDefaults.itemColors(
                textColor = colors.text,
                leadingIconColor = colors.muted,
                trailingIconColor = colors.muted,
                disabledTextColor = colors.faint,
                disabledLeadingIconColor = colors.faint,
                disabledTrailingIconColor = colors.faint
            ),
            contentPadding = PaddingValues(horizontal = space.l, vertical = space.xs)
        )
    }
}
