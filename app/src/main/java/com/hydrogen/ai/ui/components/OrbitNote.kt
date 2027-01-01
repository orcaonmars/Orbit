package com.hydrogen.ai.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * An explanation in one short sentence, with the rest behind **Details**. Strings over 120 characters are only
 * allowed as [details]. What a person must know before they act (what is sent, deleted or charged) belongs in [text].
 *
 * [text] is null when the sentence stands somewhere else, such as under a text field.
 */
@Composable
fun OrbitNote(
    text: String?,
    details: String,
    modifier: Modifier = Modifier,
    style: TextStyle = OrbitTheme.type.bodySmall,
    color: Color = OrbitTheme.colors.muted
) {
    val resources = LocalResources.current
    var open by rememberSaveable(details) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        if (text != null) Text(text, style = style, color = color)
        OrbitDisclosure(resources.getString(R.string.ui_details), open) { open = !open }
        if (open) Text(details, style = style, color = color)
    }
}

/** A quiet line that opens what is below it, always with a chevron. */
@Composable
fun OrbitDisclosure(label: String, open: Boolean, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    val state = LocalResources.current.getString(if (open) R.string.ui_shown else R.string.ui_hidden)
    Row(
        modifier.clip(OrbitTheme.shapes.s).clickable(role = Role.Button, onClick = onToggle)
            .semantics { stateDescription = state }.heightIn(min = OrbitTheme.space.touch),
        horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = OrbitTheme.type.labelMedium, color = OrbitTheme.colors.text)
        Icon(OrbitIcons.ChevronDown, null, Modifier.size(OrbitTheme.icon.s).graphicsLayer { rotationZ = if (open) 180f else 0f },
            tint = OrbitTheme.colors.muted)
    }
}
