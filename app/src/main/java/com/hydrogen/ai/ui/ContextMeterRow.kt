package com.hydrogen.ai.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.ContextUsage
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * The context ring above the composer (docs/ORBIT_DESIGN.md, Composer): hidden until a chat uses half of the
 * model's context budget, then a 16 dp ring that fills as the chat grows, with one plain line beside it. The ring
 * turns amber near the limit. Trimming old messages is routine in a long chat, so it stays quiet (muted text, amber
 * ring); only a prompt that may not fit at all is shown in red.
 *
 * With [compact] the line stays on one row and opens on tap, so a small screen with large text keeps its room for the
 * conversation. Screen readers always get the whole sentence, and the red warning is never shortened.
 */
@Composable
fun ContextMeterRow(usage: ContextUsage?, modifier: Modifier = Modifier, compact: Boolean = false) {
    val uiResources = LocalResources.current
    val motion = OrbitTheme.motion
    val level = usage?.level ?: ContextUsage.Level.HIDDEN
    AnimatedVisibility(
        visible = level != ContextUsage.Level.HIDDEN,
        enter = fadeIn(motion.enter()) + expandVertically(motion.enter()),
        exit = fadeOut(motion.tap()) + shrinkVertically(motion.enter()),
        modifier = modifier
    ) {
        val scheme = MaterialTheme.colorScheme
        val orbit = OrbitTheme.colors
        val tint = when (level) {
            ContextUsage.Level.OVER_LIMIT -> scheme.error
            ContextUsage.Level.NEAR, ContextUsage.Level.TRIMMED -> scheme.tertiary
            else -> orbit.accent
        }
        val progress by animateFloatAsState(
            targetValue = if (level == ContextUsage.Level.TRIMMED || level == ContextUsage.Level.OVER_LIMIT) 1f else (usage?.fraction ?: 0f).coerceIn(0f, 1f),
            animationSpec = motion.enter(),
            label = "context-progress"
        )
        val shortened = compact && level != ContextUsage.Level.OVER_LIMIT
        var expanded by remember { mutableStateOf(false) }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (!shortened) Modifier else Modifier
                        .heightIn(min = OrbitTheme.space.touch)
                        .clickable(role = Role.Button) { expanded = !expanded }
                        .semantics {
                            stateDescription = uiResources.getString(if (expanded) R.string.ui_expanded else R.string.ui_collapsed)
                        }
                )
                .padding(horizontal = OrbitTheme.space.xs)
        ) {
            ContextRing(progress = progress, track = orbit.line, fill = tint)
            Spacer(Modifier.width(OrbitTheme.space.s))
            Text(
                text = when (level) {
                    ContextUsage.Level.HIDDEN -> ""
                    ContextUsage.Level.OVER_LIMIT -> uiResources.getString(R.string.ui_current_prompt_or_instructions_may_be_too_large_for)
                    ContextUsage.Level.TRIMMED -> if (usage?.droppedMessages == 1) uiResources.getString(R.string.ui_long_chat_the_oldest_message_isn_t_sent_to)
                        else uiResources.getString(R.string.ui_long_chat_the_oldest_1_d_messages_aren_t, usage?.droppedMessages ?: 0)
                    ContextUsage.Level.NEAR -> uiResources.getString(R.string.ui_this_chat_is_1_d_full_older_messages_may, usage?.percent ?: 0)
                    ContextUsage.Level.NOTICE -> uiResources.getString(R.string.ui_this_chat_is_1_d_full, usage?.percent ?: 0)
                },
                maxLines = if (shortened && !expanded) 1 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall,
                color = if (level == ContextUsage.Level.OVER_LIMIT) tint else orbit.muted
            )
        }
    }
}

/** Decorative: the label beside it carries the words for screen readers. */
@Composable
private fun ContextRing(progress: Float, track: Color, fill: Color) {
    Canvas(Modifier.size(16.dp)) {
        val stroke = 2.dp.toPx()
        val inset = stroke / 2
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawArc(track, 0f, 360f, useCenter = false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(stroke))
        drawArc(
            fill,
            startAngle = -90f,
            sweepAngle = 360f * progress,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(stroke, cap = StrokeCap.Round)
        )
    }
}
