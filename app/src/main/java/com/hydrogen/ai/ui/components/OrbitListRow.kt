package com.hydrogen.ai.ui.components

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.theme.LocalOrbitPalette
import com.hydrogen.ai.ui.theme.OrbitPalettes
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * Reusable clickable list row for chat, model and settings surfaces.
 * Surface owns the click semantics and ripples; callers provide a real action.
 * The row is at least 56dp tall and adapts its height for large system fonts.
 */
@Composable
fun OrbitListRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    trailingText: String? = null,
    enabled: Boolean = true,
    selected: Boolean? = null,
    showChevron: Boolean = false
) {
    val palette = OrbitTheme.colors
    val space = OrbitTheme.space
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().defaultMinSize(minHeight = space.row)
            .semantics {
                role = Role.Button
                if (selected != null) this.selected = selected
            },
        shape = OrbitTheme.shapes.m,
        color = if (selected == true) palette.surface2 else palette.surface,
        contentColor = if (enabled) palette.text else palette.muted
    ) {
        Row(
            modifier = Modifier.padding(horizontal = space.l, vertical = space.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(space.m)
        ) {
            if (leadingIcon != null) {
                // A 36 dp tinted disc keeps icons on one line and lets rows scan as a list.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(36.dp).clip(CircleShape).background(palette.surface2)
                ) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = palette.muted
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(space.xxs)
            ) {
                Text(title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted
                    )
                }
                // Keep auxiliary text with the title so long values cannot take all of its width.
                if (trailingText != null) {
                    Text(trailingText, Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelMedium, color = palette.muted)
                }
            }
            if (showChevron) {
                Icon(OrbitIcons.ChevronRight, contentDescription = null,
                    modifier = Modifier.size(18.dp), tint = palette.muted)
            }
        }
    }
}

@Preview(name = "Orbit list: Paper", showBackground = true)
@Composable
private fun OrbitListRowPaperPreview() {
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Paper) {
        RowPreview()
    }
}

@Preview(name = "Orbit list: Night", showBackground = true)
@Composable
private fun OrbitListRowNightPreview() {
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Night) {
        RowPreview()
    }
}

@Preview(name = "Orbit list: large text", showBackground = true, fontScale = 1.5f)
@Composable
private fun OrbitListRowLargeTextPreview() {
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Paper) {
        RowPreview()
    }
}

@Composable
private fun RowPreview() {
    val uiResources = LocalResources.current
    OrbitListRow(
        title = uiResources.getString(R.string.ui_local_ai),
        subtitle = uiResources.getString(R.string.ui_model_available_on_this_computer),
        leadingIcon = OrbitIcons.Check,
        trailingText = "Ready",
        onClick = {},
        selected = true
    )
}
