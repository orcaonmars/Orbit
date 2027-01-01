package com.hydrogen.ai.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** Room for line breaks and a dictation that has to be shortened. The PC's own limit counts the goal as one line. */
internal const val GOAL_DRAFT_LIMIT = 4_000
internal const val GOAL_UNSURE = "Your PC didn’t confirm this goal, and no run for it is there. Check the PC before you send it again."
internal const val GOAL_UNREAD = "Your PC couldn’t say where a goal can start. Try again, or start it there."
internal const val GOAL_REFUSED = "Your PC didn’t accept this goal. Check the values below, then try again."

internal data class DeskGoalModel(val provider: String, val model: String, val effort: String, val local: Boolean) {
    /** Both sides have to agree. Ollama passes its cloud models on to its own servers, whatever the address says. */
    val onPc get() = local && runsOnPc(provider, model)
}

/** The models the owner last chose for a project on the PC. The phone only shows them. */
internal data class DeskGoalUse(
    val lead: DeskGoalModel, val workers: List<DeskGoalModel>, val preset: String, val localFirst: Boolean, val paid: Boolean,
    /** Names exactly these models. The PC refuses the goal when they changed. */
    val choice: String,
    /** Nobody chose models for this project yet, so the PC offers the ones it would start with. */
    val defaults: Boolean = false
)

/** Without [use] the owner has to start the first goal in this project on the PC. */
internal data class DeskGoalProject(
    val folder: DeskFolder, val use: DeskGoalUse?,
    /** The one model that gets a screenshot. Null when none of these models reads pictures. */
    val look: DeskGoalModel? = null
)

/** Work that never joined the result. Without [files] the PC couldn't read the copy. */
internal data class DeskGoalCopy(val task: Int, val name: String, val files: List<String>?, val count: Int)

/** The finished run a new goal takes the place of. Without [clear] only the PC can clear it. */
internal data class DeskGoalLast(val clear: String?, val branch: String, val copies: List<DeskGoalCopy>)

internal data class DeskGoalOffer(
    val projects: List<DeskGoalProject>, val busy: Boolean, val last: DeskGoalLast?,
    val minUsd: Double, val maxUsd: Double, val goalLength: Int
)

/** Everything one request sends, exactly as it was on screen. */
internal data class DeskGoalStart(val project: DeskGoalProject, val goal: String, val capUsd: Double, val clear: String?,
    val picture: DeskGoalPicture? = null)

// The same spaces the PC joins, so both count the same length.
private val SPACES = Regex("[\\s\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff]+")
internal fun goalLine(text: String) = text.replace(SPACES, " ").trim()

/** What the owner wrote and agreed to. Held in memory only, and never sent without a press. */
internal class DeskGoalForm(val pairing: Long) {
    var goal by mutableStateOf("")
    var cap by mutableStateOf("")
    var picture by mutableStateOf<DeskGoalPicture?>(null)
    var offer by mutableStateOf<DeskGoalOffer?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
    private var folder by mutableStateOf<String?>(null)
    private var agreed by mutableStateOf<String?>(null)
    private var opened = false
    /** Set while a goal may have reached the PC without an answer: its words, and the run that was there before. */
    var sent: Pair<String, String?>? = null

    val project get() = offer?.projects?.firstOrNull { it.folder.id == folder && it.use != null }
    /** An agreement counts only for the list that was on screen, so a new list needs a new one. */
    val clearing get() = agreed != null && agreed == offer?.last?.clear
    val capUsd get() = FleetSpendCap.parse(cap)?.takeIf { value -> offer?.let { value in it.minUsd..it.maxUsd } == true }
    /** How many characters have to go before the PC takes this goal. */
    val over get() = offer?.let { (goalLine(goal).length - it.goalLength).coerceAtLeast(0) } ?: 0

    fun choose(project: DeskGoalProject) {
        if (project.use != null && offer?.projects?.contains(project) == true) folder = project.folder.id
    }

    fun agree(last: DeskGoalLast, yes: Boolean) {
        if (offer?.last === last) agreed = last.clear.takeIf { yes }
    }

    /** The first project is chosen once. Later a project that went away leaves the choice open, never on another one. */
    fun show(next: DeskGoalOffer?) {
        offer = next ?: return
        if (!opened) {
            opened = true
            folder = next.projects.firstOrNull { it.use != null }?.folder?.id
        }
    }

    /** Null while anything is missing, too long, out of range or not agreed to. */
    fun ready(): DeskGoalStart? {
        val shown = offer?.takeUnless { it.busy } ?: return null
        val project = project ?: return null
        val cap = capUsd ?: return null
        val line = goalLine(goal)
        if (line.isEmpty() || over > 0 || (shown.last != null && !clearing) || (picture != null && project.look == null)) return null
        return DeskGoalStart(project, line, cap, shown.last?.clear, picture)
    }
}

/** An amount with cents, for reading. The cap field takes no more than two decimals, so nothing is rounded. */
internal fun goalDollars(value: Double) = String.format(Locale.US, "%.2f", value)

private val UNSAFE = Regex("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]")
private fun JsonObject.words(key: String, limit: Int) = string(key).also { require(it.length <= limit) }.replace(UNSAFE, " ")
private fun JsonObject.has(key: String) = get(key) == JsonPrimitive(true)
private fun JsonObject.usd(key: String) = requireNotNull((getValue(key) as JsonPrimitive).also { require(!it.isString) }.doubleOrNull)
    .also { require(it.isFinite() && it > 0) }

/** One sentence the PC wrote about a refusal, made safe to show. */
internal fun String.pcSentence() = replace(UNSAFE, " ").trim().takeWhole(200)

private fun JsonObject.goalModel() = DeskGoalModel(words("provider", 80), words("model", 256),
    if ("effort" in this) words("effort", 32) else "", has("local"))

private fun JsonObject.goalUse(choice: String) = DeskGoalUse(
    getValue("lead").jsonObject.goalModel(),
    getValue("workers").jsonArray.also { require(it.size in 1..12) }.map { it.jsonObject.goalModel() },
    words("preset", 32), has("localFirst"), flag("paid"), choice, has("defaults")
)

private fun JsonObject.goalLast() = DeskGoalLast(
    if ("clear" in this) string("clear").checkedId() else null,
    if ("branch" in this) words("branch", 200) else "",
    (get("copies") as? JsonArray).orEmpty().also { require(it.size <= 100) }.map { row ->
        with(row.jsonObject) {
            val files = (get("files") as? JsonArray)?.also { require(it.size <= 20) }?.map { file ->
                (file as JsonPrimitive).also { require(it.isString && it.content.length <= 300) }.content.replace(UNSAFE, " ")
            }
            val count = if (files == null) 0 else number("count").also { require(it in files.size..1_000_000) }.toInt()
            DeskGoalCopy(number("task").also { require(it in 1..100) }.toInt(), words("name", 200), files, count)
        }
    }
)

/** Where a goal can start now. Whatever would be deleted has to be complete here, so a damaged list fails as a whole. */
internal fun JsonElement.goalOffer(): DeskGoalOffer {
    val view = jsonObject
    val rows = view.getValue("projects").jsonArray.map { it.jsonObject }
    // The same rule as for other shared folders: a name that can't be told apart here can't be chosen here.
    val folders = JsonArray(rows.map { JsonObject(it + ("id" to it.getValue("folder")) + ("fleet" to JsonPrimitive(true))) }).folders()
    val projects = folders.zip(rows).filter { (folder, _) -> folder.fleet }.map { (folder, row) ->
        val choice = if ("choice" in row) row.string("choice").checkedId() else null
        DeskGoalProject(folder, choice?.let { id -> (row["use"] as? JsonObject)?.goalUse(id) },
            (row["look"] as? JsonObject)?.goalModel())
    }
    val cap = view.getValue("capUsd").jsonObject
    val min = cap.usd("min")
    val max = cap.usd("max").also { require(it >= min) }
    return DeskGoalOffer(projects, view.has("busy"), (view["last"] as? JsonObject)?.goalLast(), min, max,
        view.number("goalLength").also { require(it in 1..GOAL_DRAFT_LIMIT) }.toInt())
}
