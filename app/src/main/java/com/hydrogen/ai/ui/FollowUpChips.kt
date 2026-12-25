package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.theme.lightTick
import androidx.compose.ui.platform.LocalHapticFeedback
import com.hydrogen.ai.R

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.ui.theme.OrbitTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FollowUpChips(chat: Conversation, index: Int, enabled: Boolean, onPick: (FollowUp) -> Unit) {
    val uiResources = LocalResources.current
    // Don't key on the whole chat: later streaming text doesn't change earlier suggestions.
    val suggestions = remember(chat.id, index, chat.messages.getOrNull(index - 1), chat.messages[index], uiResources.configuration) {
        FollowUp.forAnswer(chat, index, uiResources)
    }
    if (suggestions.isEmpty()) return
    val space = OrbitTheme.space
    val shape = CircleShape
    val colors = OrbitTheme.colors
    val motion = OrbitTheme.motion
    val haptics = LocalHapticFeedback.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(space.xs),
        verticalArrangement = Arrangement.spacedBy(space.xs)
    ) {
        suggestions.forEach { item ->
            val presses = remember(item.question) { MutableInteractionSource() }
            val pressed by presses.collectIsPressedAsState()
            val scale = animateFloatAsState(if (pressed && !motion.reduced) 0.96f else 1f, motion.tap(), label = "chip")
            Box(
                Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value }.clip(shape).background(colors.surface2)
                    .clickable(presses, LocalIndication.current, enabled = enabled, role = Role.Button,
                        onClickLabel = uiResources.getString(R.string.ui_add_to_draft)) { haptics.lightTick(); onPick(item) }
                    .heightIn(min = space.touch)
                    .padding(horizontal = space.m, vertical = space.s),
                contentAlignment = Alignment.Center
            ) {
                // The flow can measure a larger paragraph before settling on the chip's width.
                Text(item.question, modifier = Modifier.width(IntrinsicSize.Max), style = MaterialTheme.typography.labelMedium,
                    color = if (enabled) colors.text else colors.muted)
            }
        }
    }
}
