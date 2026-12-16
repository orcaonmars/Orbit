package com.hydrogen.ai.desktop

import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal val fleetProviders = mapOf(
    "any" to "Any", "openai" to "OpenAI", "anthropic" to "Anthropic",
    "google" to "Google", "openrouter" to "OpenRouter", "custom" to "Custom",
    "lmstudio" to "LM Studio", "ollama" to "Ollama"
)

/** Providers that run on the PC itself and need no API key. */
internal val localFleetProviders = setOf("lmstudio", "ollama")

internal fun newTaskHint(provider: String): String =
    if (provider in localFleetProviders) "Runs on ${fleetProviders.getValue(provider)} on your PC. No API key is needed."
    else "Uses an API key saved on your PC. Your provider may charge for requests."

private val labels = mapOf(
    "running" to "Running", "queued" to "Queued", "paused" to "Paused", "stopped" to "Stopped",
    "needs-attention" to "Review on PC", "waiting-key" to "Waiting for an API key", "done" to "Complete"
)

internal data class FleetItem(
    val id: String, val title: String, val status: String, val turns: Long, val limit: Long, val note: String,
    /** Time left in the task's budget, in words, from Orbit Desktop. Empty when the task has none or the PC is older. */
    val budget: String = "",
    /** The question the task waits on. Empty when there is none or the PC is older. */
    val question: String = "",
    /** Orbit Desktop's continuity health ("healthy", "stalled" and so on). Empty when the PC is older. */
    val health: String = ""
) {
    /** The continuity word Orbit Desktop shows for this task: Watching, Restarted, Needs you, Paused or Done. */
    val watch get() = DeskWatch.fleet(status, health)

    /** A question can be answered from the phone. Approvals are still decided on the PC. */
    val answerable get() = status == "needs-attention" && question.isNotEmpty()

    val statusLabel get() = if (answerable) "Waiting for your answer" else labels.getValue(status)

    val actions get() = when (status) {
        "running", "queued", "waiting-key" -> listOf("pause", "stop")
        "paused" -> listOf("resume", "stop")
        "stopped" -> listOf("resume")
        "needs-attention" -> listOf("stop")
        else -> emptyList()
    }

    /** Guidance is for a task still at work. A task asking a question is answered on the PC. */
    val steerable get() = status in setOf("running", "queued", "waiting-key", "paused")
}

/** The longest guidance Orbit Desktop takes at once. */
internal const val FLEET_GUIDANCE_LIMIT = 2000

/** The longest answer Orbit Desktop keeps, and the longest question the phone shows. */
internal const val FLEET_ANSWER_LIMIT = 4000
internal const val FLEET_QUESTION_LIMIT = 1000

private val UNSAFE_QUESTION = Regex("[\\p{Cf}]|[\\p{Cc}&&[^\\n]]")

/** A question keeps its line breaks but loses other control and format characters. */
internal fun String.questionText() = replace(UNSAFE_QUESTION, "").replace(Regex("\\n{3,}"), "\n\n").trim().takeWhole(FLEET_QUESTION_LIMIT)

internal fun turnCount(turns: Long, limit: Long): String = when {
    turns > limit -> "$turns turns · limit $limit"
    else -> "$turns of $limit ${if (limit == 1L) "turn" else "turns"}"
}

internal fun JsonElement.fleetItems(): List<FleetItem> {
    val rows = jsonArray
    require(rows.size <= 50)
    val ids = mutableSetOf<String>()
    return rows.map { row ->
        with(row.jsonObject) {
            val id = string("id").checkedId()
            require(ids.add(id))
            val status = string("status")
            val limit = number("maxTurns")
            val turns = number("turns")
            // A follow-up turn may run past the limit, which stays as the owner set it.
            require(status in labels && limit in 1..200 && turns in 0..1000)
            // A note of only control or format characters is missing, not the device's default label.
            val note = string("healthNote").deviceLabel(fallback = "")
            // Optional: older desktop versions do not send it.
            val budget = get("budget")?.jsonPrimitive?.takeIf { it.isString }?.content?.deviceLabel(fallback = "").orEmpty()
            val question = get("question")?.jsonPrimitive?.takeIf { it.isString }?.content?.questionText().orEmpty()
            val health = (get("health") as? JsonPrimitive)?.takeIf { it.isString }?.content?.take(32).orEmpty()
            FleetItem(id, string("title").deviceLabel(), status, turns, limit, note, budget, question, health)
        }
    }
}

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
    var steering by remember { mutableStateOf<String?>(null) }
    var guidance by remember { mutableStateOf("") }
    var sentTo by remember { mutableStateOf<String?>(null) }
    var sentNote by remember { mutableStateOf("") }
    var answers by remember { mutableStateOf(mapOf<String, String>()) }
    val ready = !controller.busy
    LazyColumn(contentPadding = PaddingValues(space.l), verticalArrangement = Arrangement.spacedBy(space.m)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                DeskHeading("Tasks on your PC")
                TextButton({ creating = !creating }, enabled = ready) {
                    Text(if (creating) "Cancel" else "New task")
                }
            }
            if (controller.problem == null) DeskHint("Refresh for updates. Review edits on your PC.")
        }
        if (creating) item(key = "new-task") {
            DeskCard {
                DeskHeading("New text task")
                DeskHint(newTaskHint(provider))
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
        items(controller.fleetItems, key = { "task-${it.id}" }, contentType = { "task" }) { item ->
            DeskCard {
                DeskHeading(item.title)
                DeskWatchBadge(item.watch)
                androidx.compose.animation.Crossfade(
                    targetState = item.statusLabel, animationSpec = OrbitTheme.motion.enter(), label = "task-status"
                ) { status ->
                    val budget = if (item.budget.isNotEmpty()) " · ${item.budget}" else ""
                    Text("$status · ${turnCount(item.turns, item.limit)}$budget", color = OrbitTheme.colors.accent)
                }
                if (item.note.isNotBlank() && item.status !in setOf("done", "stopped", "paused") && !item.answerable) DeskHint(item.note)
                if (sentTo == item.id && steering != item.id) DeskHint(sentNote)
                if (item.answerable) {
                    Text(item.question)
                    val answer = answers[item.id].orEmpty()
                    OutlinedTextField(answer, { if (it.length <= FLEET_ANSWER_LIMIT) answers = answers + (item.id to it) }, Modifier.fillMaxWidth(),
                        enabled = ready, label = { Text("Your answer") }, shape = OrbitTheme.shapes.m, minLines = 2, maxLines = 6)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Button({
                            controller.answerFleet(item, answer) {
                                answers = answers - item.id
                                sentTo = item.id
                                sentNote = "Answer sent. The task continues on your PC."
                            }
                        }, enabled = ready && answer.isNotBlank(), shape = OrbitButtonShape) { Text("Send answer") }
                    }
                }
                if (steering == item.id && item.steerable) {
                    OutlinedTextField(guidance, { if (it.length <= FLEET_GUIDANCE_LIMIT) guidance = it }, Modifier.fillMaxWidth(),
                        enabled = ready, label = { Text("Guidance") }, shape = OrbitTheme.shapes.m, minLines = 2, maxLines = 5,
                        supportingText = { Text("For example: keep the public API as it is.") })
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(space.s, androidx.compose.ui.Alignment.End)) {
                        TextButton({ steering = null; guidance = "" }, enabled = ready) { Text("Cancel") }
                        Button({
                            controller.steerFleet(item, guidance) {
                                guidance = ""
                                steering = null
                                sentTo = item.id
                                sentNote = "Guidance sent. The task reads it on its next turn."
                            }
                        }, enabled = ready && guidance.isNotBlank(), shape = OrbitButtonShape) { Text("Send") }
                    }
                }
                FlowRow {
                    if (item.steerable && steering != item.id) {
                        TextButton({ steering = item.id; guidance = ""; sentTo = null }, enabled = ready) { Text("Add guidance") }
                    }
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
