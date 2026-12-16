package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.theme.OrbitIcons
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import com.hydrogen.ai.model.WebSearch
import com.hydrogen.ai.model.WebSearchResult
import com.hydrogen.ai.ui.theme.OrbitTheme

internal fun searchDisclosure(search: WebSearch): String =
    "${search.provider} can use this chat’s text, including pasted files, to decide what to search for. " +
        "Searches may cost extra. Orbit leaves out saved memory, your profile, custom instructions " +
        "and project files. Search pauses in chats with images."

@Composable
internal fun WebSearchButton(
    provider: WebSearch, enabled: Boolean, paused: Boolean, iconOnly: Boolean, onChange: (Boolean) -> Unit
) {
    val orbit = OrbitTheme.colors
    val space = OrbitTheme.space
    var confirm by remember(provider, enabled) { mutableStateOf(false) }
    val active = enabled && !paused
    val tint = when {
        active -> orbit.accent
        paused -> orbit.warning
        else -> orbit.muted
    }
    Row(
        modifier = Modifier
            .sizeIn(minWidth = space.touch, minHeight = space.touch)
            .clip(OrbitTheme.shapes.pill)
            .clickable(role = Role.Button) { if (enabled && !paused) onChange(false) else confirm = true }
            .semantics {
                contentDescription = "Web search with ${provider.provider}"
                stateDescription = when {
                    paused -> "Paused in chats with images"
                    enabled -> "On"
                    else -> "Off"
                }
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Row(
            Modifier.clip(OrbitTheme.shapes.pill)
                .background(if (enabled) tint.copy(alpha = 0.12f) else orbit.raised)
                .padding(horizontal = space.s, vertical = space.s),
            horizontalArrangement = Arrangement.spacedBy(space.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(OrbitIcons.Web, null, tint = tint, modifier = Modifier.size(space.xl))
            if (!iconOnly) Text(if (paused) "Paused" else "Web", style = MaterialTheme.typography.labelMedium, color = tint)
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(if (paused) "Web search paused" else "Let ${provider.provider} search the web?") },
            text = {
                Text(
                    if (paused) "This chat has images. Start a new text chat to search, or turn off Web for this connection."
                    else searchDisclosure(provider) + "\n\nThis choice is saved for this connection. Tap the globe to turn it off.",
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            },
            confirmButton = {
                TextButton(onClick = { confirm = false; onChange(!enabled) }) {
                    Text(if (enabled) "Turn off" else "Allow search")
                }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}

/** The server supplies plain titles. Only validated HTTP(S) destinations become actions, always by user tap. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WebSearchSources(result: WebSearchResult?) {
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val sources = remember(result) { result?.safeSources().orEmpty() }
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    var expanded by remember(result) { mutableStateOf(false) }
    if (result?.failed == true || sources.isEmpty()) {
        Text(
            when {
                result?.failed == true -> "Web search didn’t finish. Check the answer before relying on it."
                result == null -> "No web search used"
                else -> "Web search found no sources"
            },
            color = if (result == null) colors.muted else colors.warning,
            style = MaterialTheme.typography.bodySmall
        )
        if (sources.isEmpty()) return
    }
    val reveal = remember { BringIntoViewRequester() }
    LaunchedEffect(expanded) {
        if (expanded) {
            withFrameNanos { }
            reveal.bringIntoView()
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(reveal)
            .clip(OrbitTheme.shapes.m).background(colors.surface)
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = space.touch)
                .clickable(role = Role.Button) { expanded = !expanded }
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .padding(horizontal = space.m, vertical = space.s),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(space.s)
        ) {
            Icon(OrbitIcons.Web, null, tint = colors.accent, modifier = Modifier.size(space.xl))
            Text(if (sources.size == 1) "1 source" else "${sources.size} sources",
                style = MaterialTheme.typography.labelLarge, color = colors.text)
            Text(
                if (expanded) "" else sources.map { it.domain }.distinct().joinToString(", "),
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = colors.muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Icon(if (expanded) OrbitIcons.ChevronUp else OrbitIcons.ChevronDown, null, tint = colors.muted)
        }
        if (expanded) sources.forEachIndexed { index, source ->
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(min = space.touch)
                    .clickable(role = Role.Button, onClickLabel = "Open ${source.domain} in browser") {
                        try {
                            handler.openUri(source.url)
                        } catch (_: IllegalArgumentException) {
                            Toast.makeText(context, "No browser could open this source.", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .padding(horizontal = space.m, vertical = space.s),
                verticalArrangement = Arrangement.spacedBy(space.xxs)
            ) {
                Text("${index + 1}  ${source.domain}", style = MaterialTheme.typography.labelMedium, color = colors.accent)
                if (source.title != source.domain) Text(source.title, style = MaterialTheme.typography.bodyMedium, color = colors.text)
            }
        }
    }
}
