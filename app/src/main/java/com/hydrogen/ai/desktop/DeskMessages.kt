package com.hydrogen.ai.desktop

import java.text.Normalizer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal data class DeskFolder(
    val id: String, val name: String, val fleet: Boolean = false, val browse: Boolean = false
)
internal data class DeskInfo(
    val name: String, val version: String, val folders: List<DeskFolder>,
    val fleetReadPage: Boolean = false, val fileReview: Boolean = false, val fleetLead: Boolean = false,
    /** The PC can show and change which model does each task. */
    val fleetLeadPicks: Boolean = false,
    /** The PC takes a new Fleet goal from a phone. */
    val fleetLeadStart: Boolean = false,
    /** A new Fleet goal can come with a screenshot. */
    val fleetLeadPicture: Boolean = false,
    /** The PC takes an answer to a request from a running agent program. */
    val fleetDecide: Boolean = false,
    /** True while the PC lets this phone answer its settings agent. */
    val settingsApprovals: Boolean = false,
    /** The PC can show its work on GitHub pull requests. */
    val pullRequests: Boolean = false,
    /** The PC can sync chats. The owner still has to turn it on there. */
    val chatSync: Boolean = false,
    val fleetLeadProgramReview: Boolean = false,
    /** The PC takes guidance for a lead run that is under way, and tries unfinished work again. */
    val fleetLeadSteer: Boolean = false,
    /** The PC can redo finished files that the owner's branch changed too. */
    val fleetLeadUpdate: Boolean = false,
    /** The PC can lend its models. The owner still has to turn it on there. */
    val pcModels: Boolean = false
)
internal data class DeskSummary(
    val id: String,
    val title: String,
    val folder: String,
    val mode: String,
    val state: String,
    val pending: Int
)
internal data class DeskMessage(val id: String, val role: String, val text: String, val status: String)
internal data class DeskTodo(val text: String, val state: String)

internal data class DeskStep(
    val id: String,
    val kind: String,
    val status: String,
    val title: String,
    val command: String?,
    val diff: String?,
    val diffTruncated: Boolean,
    val risks: List<String>,
    val output: String?,
    val exitCode: Long?
) {
    val pending get() = status == "pending"
    val reviewable: Boolean
        get() {
            if (!pending || diffTruncated || risks.any { it.isBlank() || hidden.containsMatchIn(it) }) return false
            if (hidden.containsMatchIn(title)) return false
            return when (kind) {
                "run_command" -> diff == null && !command.isNullOrBlank() && command.length <= 16_000 &&
                    !hidden.containsMatchIn(command)
                "write_file", "edit_file" -> command == null && !diff.isNullOrBlank() && diff.length <= 60_000 &&
                    "--- " in diff && "\n+++ " in diff && "\n@@ " in diff && !hidden.containsMatchIn(diff)
                else -> false
            }
        }

    companion object {
        // Do not let invisible direction controls, terminal escapes or lone CRs misrepresent an approval.
        private val hidden = Regex("[\\p{Cf}\\x00-\\x08\\x0b\\x0c\\x0e-\\x1f\\x7f-\\x9f]|\\r(?!\\n)|\\[(?:hidden|pairing code)]")
    }
}

internal data class DeskTask(
    val summary: DeskSummary,
    val seq: Long,
    val messages: List<DeskMessage>,
    val steps: List<DeskStep>,
    val todos: List<DeskTodo>,
    val planReady: Boolean,
    /** Names the plan on screen. Start sends it so the PC refuses a plan that changed after it was shown. */
    val planRevision: String? = null,
    val output: String = "",
    val thinking: Boolean = false,
    val error: String? = null
) {
    val canAct get() = planReady && summary.mode == "plan" && summary.state != "working" &&
        summary.pending == 0 && steps.none { it.pending || it.status == "running" }

    /** A gap means the local preview is obsolete. Replace it from task.get before accepting input. */
    fun applyEvent(envelope: JsonObject): DeskTask? {
        require(envelope.string("type") == "event")
        // v1 server spreads the event into the envelope, so a task update replaces the outer task ID
        // with a TaskSummary. PROTOCOL.md also describes an equivalent nested event object.
        val event = envelope["event"] as? JsonObject ?: envelope
        val task = when (val field = envelope.getValue("task")) {
            is JsonObject -> field.string("id")
            is JsonPrimitive -> field.asText()
            else -> error("Invalid task field")
        }.checkedId()
        val next = envelope.number("seq").also { require(it > 0) }
        if (task != summary.id || next <= seq) return this
        if (next != seq + 1) return null
        return when (event.string("event")) {
            "task" -> {
                val updated = event.getValue("task").jsonObject.summary()
                require(updated.id == task)
                val ready = event.flag("planReady")
                copy(summary = updated, seq = next, todos = event.todos(), planReady = ready,
                    planRevision = if (ready) event.planRevision() else null)
            }
            "step" -> {
                val step = event.getValue("step").jsonObject.step()
                val list = steps.upsert(step, 40) { it.id == step.id }
                copy(seq = next, steps = list, planReady = false, planRevision = null)
            }
            "text", "reply" -> {
                val id = event.string("message").checkedId()
                val prior = messages.firstOrNull { it.id == id } ?: DeskMessage(id, "assistant", "", "streaming")
                require(prior.role == "assistant")
                val updated = if (event.string("event") == "text") {
                    prior.copy(text = (prior.text + event.string("delta")).takeLastWhole(20_000))
                } else prior.copy(status = event.string("status").take(32))
                copy(seq = next, messages = messages.upsert(updated, 60) { it.id == id }, thinking = false)
            }
            "thinking" -> copy(seq = next, thinking = true)
            "output" -> copy(seq = next, output = (output + event.string("delta")).takeLastWhole(8000))
            "error" -> copy(seq = next, thinking = false, error = event.string("message").takeWhole(500), planReady = false, planRevision = null)
            else -> null
        }
    }
}

/** Older PCs leave the revision out; Start then sends none, as before. */
private fun JsonObject.planRevision(): String? = (this["planRevision"] as? JsonPrimitive)?.let {
    require(it.isString)
    it.content.checkedId()
}

private fun <T> List<T>.upsert(value: T, limit: Int, matches: (T) -> Boolean): List<T> {
    val index = indexOfFirst(matches)
    return if (index < 0) (this + value).takeLast(limit) else toMutableList().apply { set(index, value) }
}

private fun <T> JsonArray.objects(max: Int, decode: JsonObject.() -> T): List<T> {
    require(size <= max)
    return map { it.jsonObject.decode() }
}

private fun <T> List<T>.distinctIds(id: (T) -> String) = also { require(distinctBy(id).size == size) }

private val UNREVIEWABLE_FOLDER = Regex("""[\p{Cs}\p{Zl}\p{Zp}/\\:]|\[(?:hidden|pairing code)]""")

// Match the PC's case-insensitive, canonically equivalent label check, including
// other project folders. The normalized form must never replace the label we echo.
private fun DeskFolder.labelKey() = Normalizer.normalize(name, Normalizer.Form.NFC).lowercase()

internal fun JsonElement.folders(): List<DeskFolder> {
    val rows = jsonArray.objects(1_000) {
        val raw = string("name")
        val label = raw.deviceLabel()
        val eligible = raw == label && raw.isNotBlank() &&
            raw != "." && raw != ".." && !UNREVIEWABLE_FOLDER.containsMatchIn(raw)
        DeskFolder(string("id").checkedId(), label,
            fleet = eligible && get("fleet") == JsonPrimitive(true),
            browse = eligible && get("browse") == JsonPrimitive(true))
    }.distinctIds { it.id }
    val counts = rows.groupingBy { it.labelKey() }.eachCount()
    return rows.map { if (counts[it.labelKey()] != 1) it.copy(fleet = false, browse = false) else it }
}

internal fun JsonObject.info(expectedId: String): DeskInfo {
    require(number("protocol") == 1L && getValue("device").jsonObject.string("id") == expectedId)
    val desk = getValue("desk").jsonObject
    return DeskInfo(
        desk.string("name").deviceLabel(), desk.string("version").take(40), getValue("folders").folders(),
        fleetReadPage = get("fleetReadPage") == JsonPrimitive(true),
        fileReview = get("fileReview") == JsonPrimitive(true),
        chatSync = get("chatSync") == JsonPrimitive(true),
        pcModels = get("pcModels") == JsonPrimitive(true),
        fleetLead = get("fleetLead") == JsonPrimitive(true),
        fleetLeadProgramReview = get("fleetLeadProgramReview") == JsonPrimitive(true),
        fleetLeadPicks = get("fleetLeadPicks") == JsonPrimitive(true),
        fleetLeadSteer = get("fleetLeadSteer") == JsonPrimitive(true),
        fleetLeadUpdate = get("fleetLeadUpdate") == JsonPrimitive(true),
        fleetLeadStart = get("fleetLeadStart") == JsonPrimitive(true),
        fleetLeadPicture = get("fleetLeadStart") == JsonPrimitive(true) && get("fleetLeadPicture") == JsonPrimitive(true),
        fleetDecide = get("fleetDecide") == JsonPrimitive(true),
        settingsApprovals = get("settingsApprovals") == JsonPrimitive(true),
        pullRequests = get("pullRequests") == JsonPrimitive(true)
    )
}

internal fun JsonElement.summaries() = jsonArray.objects(5000) { summary() }.distinctIds { it.id }
internal fun JsonObject.summary() = DeskSummary(
    string("id").checkedId(), string("title").takeWhole(500), string("folder").take(256),
    string("mode").also { require(it == "plan" || it == "act") },
    string("state").also { require(it in setOf("working", "waiting", "finished", "idle")) },
    number("pending").also { require(it in 0..100_000) }.toInt()
)

/** Optional view fields may be omitted or, from other encoders, sent as null. Both mean absent. */
private fun JsonObject.present(key: String) = get(key)?.takeUnless { it is JsonNull }
private fun JsonObject.optional(key: String) = present(key)?.jsonPrimitive?.asText()
internal fun JsonObject.step(): DeskStep {
    val title = string("title")
    val command = optional("command")
    val diff = optional("diff")
    val risks = present("risks")?.jsonArray.orEmpty()
    val riskLabels = risks.take(16).map { it.jsonPrimitive.asText() }
    // The transport limit is per packet, not per retained step. Bound the rolling snapshot too.
    val clipped = title.length > 16_000 || (command?.length ?: 0) > 16_000 || (diff?.length ?: 0) > 60_000 ||
        risks.size > 16 || riskLabels.any { it.length > 1000 }
    return DeskStep(
        string("id").checkedId(), string("kind").checkedId(), string("status").checkedId(), title.take(16_000),
        command?.take(16_000), diff?.take(60_000), clipped || (present("diffTruncated") != null && flag("diffTruncated")),
        riskLabels.map { it.take(1000) }, optional("output")?.takeLastWhole(8000),
        if (present("exitCode") != null) number("exitCode") else null
    )
}
private fun JsonObject.todos() = present("todos")?.jsonArray?.objects(500) {
    DeskTodo(string("text").take(2000), string("state").take(40))
}.orEmpty()

internal fun JsonObject.snapshot(taskId: String): DeskTask {
    val task = getValue("task").jsonObject
    val summary = task.summary()
    require(summary.id == taskId)
    return DeskTask(
        summary, number("seq").also { require(it >= 0) },
        task.getValue("messages").jsonArray.objects(60) {
            val role = string("role").also { require(it in setOf("user", "assistant", "tool")) }
            DeskMessage(string("id").checkedId(), role, string("text").take(20_100), string("status").take(32))
        }.distinctIds { it.id },
        task.getValue("steps").jsonArray.objects(40) { step() }.distinctIds { it.id },
        task.todos(), task.flag("planReady"),
        planRevision = if (task.flag("planReady")) task.planRevision() else null
    )
}
