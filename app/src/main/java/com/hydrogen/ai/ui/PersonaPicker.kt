package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.model.CustomPersonaLibrary
import com.hydrogen.ai.model.Persona
import com.hydrogen.ai.model.Personas

/**
 * Lets a horizontally scrolling row run under its parent's side padding, so chips scroll off the screen
 * edge instead of being cut at the padding. Pair it with the same amount of content padding.
 */
internal fun Modifier.bleedHorizontally(amount: Dp): Modifier = layout { measurable, constraints ->
    val extra = (amount * 2).roundToPx()
    val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + extra else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = maxWidth))
    val reported = (placeable.width - extra).coerceIn(constraints.minWidth, constraints.maxWidth)
    layout(reported, placeable.height) { placeable.place((reported - placeable.width) / 2, 0) }
}

/** Icon for a persona chip; plain Orbit (no persona) uses the sparkle, imported personas a face. */
internal fun personaIcon(persona: Persona?): ImageVector = when (persona?.id) {
    null -> OrbitIcons.Sparkle
    "tutor" -> OrbitIcons.Book
    "coder" -> OrbitIcons.Terminal
    "writer" -> OrbitIcons.Edit
    "translator" -> OrbitIcons.Web
    "coach" -> OrbitIcons.Flag
    "brainstorm" -> OrbitIcons.Sparkle
    else -> if (CustomPersonaLibrary.isCustom(persona.id)) OrbitIcons.Person else OrbitIcons.Sparkle
}

/** Icon for a persona starter card, by [com.hydrogen.ai.model.PersonaStarter.icon] key. */
internal fun starterIcon(key: String): ImageVector = when (key) {
    "quiz" -> OrbitIcons.Book
    "math" -> OrbitIcons.Calculator
    "calendar" -> OrbitIcons.Calendar
    "code" -> OrbitIcons.Terminal
    "bug" -> OrbitIcons.Terminal
    "review" -> OrbitIcons.File
    "edit" -> OrbitIcons.Edit
    "email" -> OrbitIcons.Envelope
    "shorten" -> OrbitIcons.Tune
    "campaign" -> OrbitIcons.Speaker
    "translate" -> OrbitIcons.Web
    "language" -> OrbitIcons.Web
    "spellcheck" -> OrbitIcons.Check
    "habit" -> OrbitIcons.Refresh
    "checklist" -> OrbitIcons.Checklist
    "decide" -> OrbitIcons.Compare
    "name" -> OrbitIcons.Person
    "gift" -> OrbitIcons.Gift
    "rocket" -> OrbitIcons.ArrowUpward
    else -> OrbitIcons.Sparkle
}

/**
 * A scrollable row of assistant chips on the start screen: plain Orbit first, then each built-in
 * persona, then [custom] ones (made or imported) and, when [onCreate] is set, a "Create" chip at the end.
 * The selected chip wears an accent edge. [contentPadding] lets the row scroll edge to edge.
 */
@Composable
fun PersonaPicker(
    active: Persona?,
    onPick: (Persona?) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    custom: List<Persona> = emptyList(),
    onCreate: (() -> Unit)? = null
) {
    val haptics = LocalHapticFeedback.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s),
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .padding(contentPadding)
            .selectableGroup()
    ) {
        (listOf<Persona?>(null) + Personas.all + custom).forEach { persona ->
            PersonaChip(
                label = persona?.name ?: "Orbit",
                icon = personaIcon(persona),
                selected = active?.id == persona?.id,
                onClick = {
                    if (active?.id != persona?.id) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onPick(persona)
                    }
                }
            )
        }
        if (onCreate != null) {
            PersonaChip(
                label = "Create",
                icon = OrbitIcons.Add,
                selected = false,
                onClick = onCreate,
                role = Role.Button
            )
        }
    }
}

@Composable
private fun PersonaChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    role: Role = Role.RadioButton
) {
    val shape = OrbitTheme.shapes.pill
    val orbit = OrbitTheme.colors
    val content = orbit.text
    val base = Modifier
        .heightIn(min = OrbitTheme.space.touch)
        .clip(shape)
        .let {
            if (role == Role.RadioButton) it.selectable(selected = selected, role = role, onClick = onClick)
            else it.clickable(role = role, onClick = onClick)
        }
    // Selected: accent-soft with an accent edge (docs/ORBIT_DESIGN.md, "Selected chips"). Not selected: quiet.
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = if (selected) {
            base
                .background(orbit.accentSoft)
                .border(BorderStroke(1.dp, orbit.accent.copy(alpha = 0.55f)), shape)
        } else {
            base
                .background(orbit.surface)
                .border(BorderStroke(1.dp, orbit.line), shape)
        }.padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.xs)
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (selected) orbit.accent else orbit.muted,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(OrbitTheme.space.xs))
        Text(
            label,
            color = content,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}
