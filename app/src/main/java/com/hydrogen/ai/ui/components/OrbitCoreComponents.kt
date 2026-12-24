package com.hydrogen.ai.ui.components

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.IntrinsicSize
import com.hydrogen.ai.ui.theme.OrbitSpacing
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.theme.LocalOrbitPalette
import com.hydrogen.ai.ui.theme.OrbitPalettes
import com.hydrogen.ai.ui.theme.OrbitTheme

/** Shared action, divider and empty-state components. */
enum class OrbitButtonStyle { Primary, Secondary, Tonal, Ghost, Danger }
enum class OrbitButtonSize {
    M, L;

    fun minimumHeight(space: OrbitSpacing): Dp = if (this == L) space.row else space.touch
}

internal data class OrbitButtonPaint(val background: Color, val foreground: Color)

internal fun buttonPaint(style: OrbitButtonStyle, primary: Color, onPrimary: Color,
                         surface: Color, text: Color, muted: Color, negative: Color): OrbitButtonPaint =
    when (style) {
        OrbitButtonStyle.Primary -> OrbitButtonPaint(primary, onPrimary)
        OrbitButtonStyle.Secondary -> OrbitButtonPaint(surface, text)
        OrbitButtonStyle.Tonal -> OrbitButtonPaint(primary.copy(alpha = 0.14f), text)
        OrbitButtonStyle.Ghost -> OrbitButtonPaint(Color.Transparent, muted)
        OrbitButtonStyle.Danger -> OrbitButtonPaint(negative.copy(alpha = 0.14f), negative)
    }

/** Disabled state scales each color's own alpha so translucent styles never get more opaque. */
internal fun disabledPaint(paint: OrbitButtonPaint): OrbitButtonPaint = OrbitButtonPaint(
    background = paint.background.copy(alpha = paint.background.alpha * 0.5f),
    foreground = paint.foreground.copy(alpha = paint.foreground.alpha * 0.6f)
)

/** Loading disables clicks and replaces the leading icon with a progress indicator. */
@Composable
fun OrbitButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    style: OrbitButtonStyle = OrbitButtonStyle.Primary,
    size: OrbitButtonSize = OrbitButtonSize.M,
    enabled: Boolean = true, loading: Boolean = false, leadingIcon: ImageVector? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding
) {
    val colors = OrbitTheme.colors
    val paint = buttonPaint(style, colors.accentFill, colors.onAccent, colors.surface2,
        colors.text, colors.muted, colors.negative)
    val disabled = disabledPaint(paint)
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier.heightIn(min = size.minimumHeight(OrbitTheme.space)),
        shape = OrbitTheme.shapes.m,
        colors = ButtonDefaults.buttonColors(
            containerColor = paint.background,
            contentColor = paint.foreground,
            disabledContainerColor = disabled.background,
            disabledContentColor = disabled.foreground
        ),
        contentPadding = contentPadding
    ) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
            if (loading) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp,
                    color = disabled.foreground)
            } else if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            // A centred label beside an icon can otherwise reuse a wider paragraph after measurement.
            Text(text, modifier = Modifier.width(IntrinsicSize.Max), textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun OrbitDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier = modifier, thickness = 1.dp, color = OrbitTheme.colors.line)
}

@Composable
fun OrbitEmptyState(title: String, description: String, modifier: Modifier = Modifier,
                    actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val colors = OrbitTheme.colors
    Column(modifier.fillMaxWidth().padding(OrbitTheme.space.xxl),
        verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = colors.text,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().semantics { heading() })
        Text(description, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, color = colors.muted, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(OrbitTheme.space.xs))
            OrbitButton(actionLabel, onClick = onAction, style = OrbitButtonStyle.Secondary)
        }
    }
}

@Preview(name = "Paper controls", showBackground = true)
@Composable private fun PaperControlsPreview() {
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Paper) { ControlsPreview() }
}

@Preview(name = "Night controls", showBackground = true)
@Composable private fun NightControlsPreview() {
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Night) { ControlsPreview() }
}

@Preview(name = "Large font controls", fontScale = 1.5f, showBackground = true)
@Composable private fun LargeFontControlsPreview() {
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Paper) { ControlsPreview() }
}

@Composable private fun ControlsPreview() {
    val uiResources = LocalResources.current
    Column(Modifier.background(OrbitTheme.colors.bg).padding(OrbitTheme.space.l),
        verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)) {
        OrbitButton(uiResources.getString(R.string.ui_continue), onClick = {})
        OrbitButton(uiResources.getString(R.string.reply_try_again), onClick = {}, style = OrbitButtonStyle.Secondary,
            size = OrbitButtonSize.L)
        OrbitButton(uiResources.getString(R.string.ui_loading), onClick = {}, loading = true)
        OrbitDivider()
        OrbitEmptyState(uiResources.getString(R.string.ui_nothing_here_yet), uiResources.getString(R.string.ui_saved_items_will_appear_here),
            actionLabel = uiResources.getString(R.string.ui_refresh), onAction = {})
    }
}
