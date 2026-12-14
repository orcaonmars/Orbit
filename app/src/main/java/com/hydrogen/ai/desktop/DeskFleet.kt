package com.hydrogen.ai.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.OrbitButtonShape
import com.hydrogen.ai.ui.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

internal val fleetProviders = mapOf(
    "any" to "Any", "openai" to "OpenAI", "anthropic" to "Anthropic",
    "google" to "Google", "openrouter" to "OpenRouter", "custom" to "Custom"
)

internal data class FleetItem(
    val id: String, val title: String, val status: String, val turns: Long, val limit: Long, val note: String,
    val health: String = ""
) {
    val watch get() = DeskWatch.fleet(status, health)
    val actions get() = when (status) {
        "running", "queued", "waiting-key" -> listOf("pause", "stop")
        "paused" -> listOf("resume", "stop")
        "stopped" -> listOf("resume")
        "needs-attention" -> listOf("stop")
        else -> emptyList()
    }
}

internal fun JsonElement.fleetItems(): List<FleetItem> {
    val rows = jsonArray
    require(rows.size <= 50)
    val ids = mutableSetOf<String>()
    return rows.map { row ->
        with(row.jsonObject) {
            val id = string("id").checkedId()
            require(ids.add(id))
            // Status and health only choose words, so an unknown or missing value shows as Off instead of
            // failing the whole list. Actions stay limited to the statuses the protocol names.
            val status = text("status").take(32)
            val limit = number("maxTurns")
            val turns = number("turns")
            require(limit in 1..200 && turns in 0..limit)
            val note = text("healthNote")
            FleetItem(id, string("title").deviceLabel(), status, turns, limit,
                if (note.isBlank()) "" else note.deviceLabel(), text("health").take(32))
        }
    }
}

/** A string field that may be missing, null or not text. Anything but text reads as empty. */
private fun JsonObject.text(key: String): String =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()

/** The continuity word with a matching icon and colour. Screen readers hear the word and its meaning. */
@Composable
internal fun DeskWatchBadge(watch: WatchView, modifier: Modifier = Modifier) {
    val colors = OrbitTheme.colors
    val tint = when (watch.tone) {
        WatchTone.Active -> colors.accent
        WatchTone.Attention -> colors.warning
        WatchTone.Quiet -> if (watch.label == WatchLabel.Done) colors.positive else colors.muted
    }
    val icon = when (watch.label) {
        WatchLabel.Watching -> OrbitIcons.Waveform
        WatchLabel.Restarted -> OrbitIcons.Refresh
        WatchLabel.NeedsYou -> OrbitIcons.Info
        WatchLabel.Paused -> OrbitIcons.Pause
        WatchLabel.Done -> OrbitIcons.Check
        WatchLabel.Off -> OrbitIcons.EyeOff
    }
    Row(
        modifier.clearAndSetSemantics { contentDescription = watch.accessibleLabel },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = tint)
        Text(watch.label.text, style = OrbitTheme.type.labelLarge, color = tint)
    }
}

@Composable
internal fun DeskFleetPanel(controller: DeskController) {
    val space = OrbitTheme.space
    var creating by remember { mutableStateOf(false) }
    var model by remember { mutableStateOf("") }
    var goal by remember { mutableStateOf("") }
    var provider by remember { mutableStateOf("any") }
    val ready = !controller.busy
    LazyColumn(contentPadding = PaddingValues(space.l), verticalArrangement = Arrangement.spacedBy(space.m)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                DeskHeading("Tasks on your PC")
                TextButton({ creating = !creating }, enabled = ready) {
                    Text(if (creating) "Cancel" else "New task")
                }
            }
            if (controller.problem == null) DeskHint("Refresh for updates. Review edits on your PC.")
        }
        if (creating) item {
            DeskCard {
                DeskHeading("New text task")
                DeskHint("Uses a key on your PC. Your provider may charge for requests.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(space.s)) {
                    fleetProviders.forEach { (id, label) ->
                        FilterChip(provider == id, { provider = id }, { Text(label) }, enabled = ready)
                    }
                }
                OutlinedTextField(model, { if (it.length <= 256) model = it }, Modifier.fillMaxWidth(),
                    enabled = ready, label = { Text("Model ID") }, shape = OrbitTheme.shapes.m, singleLine = true)
                OutlinedTextField(goal, { if (it.length <= 8000) goal = it }, Modifier.fillMaxWidth(),
                    enabled = ready, label = { Text("Goal") }, shape = OrbitTheme.shapes.m, minLines = 2, maxLines = 6)
                Button({
                    controller.startFleet(goal, model, provider) {
                        goal = ""
                        creating = false
                    }
                }, Modifier.fillMaxWidth(), enabled = ready && goal.isNotBlank() && model.isNotBlank(),
                    shape = OrbitButtonShape) { Text("Start task") }
            }
        }
        if (controller.fleetItems.isEmpty() && ready && !creating && controller.problem == null) item {
            DeskCard {
                DeskHeading("No tasks yet")
                DeskHint("Start a text task here or add a project task on your PC.")
            }
        }
        items(controller.fleetItems, key = { it.id }) { item ->
            DeskCard {
                DeskHeading(item.title)
                val watch = item.watch
                DeskWatchBadge(watch)
                DeskHint("${watch.detail} ${item.turns} of ${item.limit} turns.")
                if (item.note.isNotBlank() && item.status !in setOf("done", "stopped", "paused")) DeskHint(item.note)
                FlowRow {
                    item.actions.forEach { action ->
                        TextButton({ controller.changeFleet(item, action) }, enabled = ready) {
                            Text(action.replaceFirstChar { it.uppercase() })
                        }
                    }
                }
            }
        }
        item { TextButton(controller::disconnect) { Text("Disconnect from PC") } }
    }
}
