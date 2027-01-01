package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.theme.reject
import com.hydrogen.ai.ui.theme.confirm
import com.hydrogen.ai.ui.theme.OrbitCodeStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.R
import com.hydrogen.ai.mcp.ToolAsk
import com.hydrogen.ai.mcp.ToolPermit
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.model.ToolCallRecord
import com.hydrogen.ai.model.VisualSource
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.components.OrbitPanel
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Shows which tool a model wants to use and everything it would send. Going back means no. */
@Composable
internal fun ToolAskDialog(ask: ToolAsk, onAnswer: (ToolPermit) -> Unit) {
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    val type = OrbitTheme.type
    val haptics = LocalHapticFeedback.current
    val sent = remember(ask) { shownArguments(ask.arguments) }
    // A stray tap beside the question must not answer it.
    OrbitPanel({ onAnswer(ToolPermit.NO) }, strayTaps = false) {
        Column {
            Text(stringResource(R.string.tool_ask_title), Modifier.fillMaxWidth().padding(start = space.l, end = space.l, top = space.l)
                .semantics { heading() }, style = type.titleMedium)
            LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), contentPadding = PaddingValues(space.l)) {
                val apart = Modifier.padding(bottom = space.m)
                if (ask.mayRepeat) item { OrbitProblem(stringResource(R.string.tool_ask_repeat), apart, warning = true) }
                item {
                    val name = plain(ask.tool)
                    val title = ask.title?.let(::plain)?.takeIf { it.isNotBlank() && it != name }
                    Text(stringResource(R.string.tool_ask_body, if (title == null) name else "$title ($name)", plain(ask.server)), apart, style = type.bodyMedium)
                }
                item {
                    Text(stringResource(if (ask.arguments.isEmpty()) R.string.tool_ask_nothing else R.string.tool_ask_sends),
                        Modifier.padding(bottom = space.s), style = type.bodySmall, color = colors.muted)
                }
                // One code well, drawn in parts so a long text stays quick.
                if (ask.arguments.isNotEmpty()) itemsIndexed(sent) { index, part ->
                    val corner = space.m
                    val top = if (index == 0) corner else 0.dp
                    val bottom = if (index == sent.lastIndex) corner else 0.dp
                    val round = OrbitTheme.shapes.m
                    val square = CornerSize(0.dp)
                    Text(part, Modifier.fillMaxWidth().background(colors.code, round.copy(
                        if (index == 0) round.topStart else square, if (index == 0) round.topEnd else square,
                        if (index == sent.lastIndex) round.bottomEnd else square, if (index == sent.lastIndex) round.bottomStart else square
                    )).padding(start = space.m, end = space.m, top = top, bottom = bottom), style = OrbitCodeStyle)
                }
            }
            // The same order and size as a question from the PC.
            Column(Modifier.fillMaxWidth().padding(start = space.l, end = space.l, bottom = space.l), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                val wide = Modifier.fillMaxWidth()
                OrbitButton(stringResource(R.string.tool_ask_once), { haptics.confirm(); onAnswer(ToolPermit.ONCE) }, wide)
                if (!ask.mayRepeat) OrbitButton(stringResource(R.string.tools_allow), { haptics.confirm(); onAnswer(ToolPermit.ALWAYS) }, wide,
                    style = OrbitButtonStyle.Secondary)
                OrbitButton(stringResource(R.string.tool_ask_no), { haptics.reject(); onAnswer(ToolPermit.NO) }, wide, style = OrbitButtonStyle.Ghost)
            }
        }
    }
}

/** Which tools this reply used, and which it asked for in vain. Shown for stopped and failed replies too. */
@Composable
internal fun ToolsUsedNote(calls: List<ToolCallRecord>) {
    // A visual is on show itself. One that couldn't be shown is the model's to correct.
    val (visuals, tools) = calls.filter { it.answered }.partition(VisualSource::isTool)
    for (call in visuals) key(call.id) {
        val visual = remember(call) { VisualSource.shown(call) }
        if (visual != null) CodeBlockView(remember(visual) {
            MdBlock.CodeBlock("html", visual.html, closed = true, meta = "visual " + visual.libraries.joinToString(" "))
        }, visual.title?.let(::plain))
    }
    val (used, other) = tools.partition { it.executed }
    val style = OrbitTheme.type.bodySmall
    val color = OrbitTheme.colors.muted
    if (used.isNotEmpty()) {
        val names = used.map { call -> plain(call.name) + call.server?.let { " (${plain(it)})" }.orEmpty() }.distinct()
        Text(stringResource(R.string.tools_used, names.joinToString(", ")), style = style, color = color)
    }
    if (other.isNotEmpty()) Text(stringResource(R.string.tools_not_used, other.map { plain(it.name) }.distinct().joinToString(", ")), style = style, color = color)
}

/** Characters that hide or reorder text would make the question look like something else. */
private val unseen = Regex("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}&&[^\\n]]")
internal fun plain(text: String) = unseen.replace(text) { found -> found.value.map { "\\u%04x".format(it.code) }.joinToString("") }

private val pretty = Json { prettyPrint = true }

/** All of it, in parts small enough to draw. */
internal fun shownArguments(arguments: JsonObject): List<String> =
    plain(pretty.encodeToString(JsonObject.serializer(), arguments)).lines().flatMap { it.chunked(2_000).ifEmpty { listOf("") } }.chunked(20)
        .map { it.joinToString("\n") }
