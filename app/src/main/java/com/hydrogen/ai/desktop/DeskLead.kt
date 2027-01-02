package com.hydrogen.ai.desktop

import com.hydrogen.ai.ui.theme.RunStage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The longest note Pagoda Desktop takes with a request for a new plan. */
internal const val LEAD_NOTE_LIMIT = 500
internal const val LEAD_CHANGED = "This run changed. Review its latest plan or status."
internal const val LEAD_DENIED = "Your PC didn’t accept this. Refresh, then review the latest plan or check the run there."
internal const val LEAD_RETRY_DENIED = "Your PC can’t try this again from here. Open the Fleet lead tab there."
internal const val LEAD_GONE = "That run is no longer on your PC, or its folder isn’t shared."
internal const val LEAD_UNCONFIRMED = "Your PC didn’t confirm this. Check the run there before trying again."

/** Full autonomy stays on the PC, so it has no action here. Starting a goal and applying a result have their own screens. */
internal enum class DeskLeadAction(val wire: String, val decides: Boolean = false) {
    Approve("approve", true), Decline("decline", true), Continue("continue"), Stop("stop")
}

/** One model the run may use, named as the PC sent it. */
internal data class DeskLeadModel(val provider: String, val model: String, val effort: String, val free: Boolean) {
    /** Whether its requests stay on the PC. A provider this phone doesn't know never counts. */
    val onPc get() = runsOnPc(provider, model)

    /** Whether this phone knows that its requests go to a service. */
    val hosted get() = !onPc && provider in HOSTED
}

private val OLLAMA_CLOUD = Regex("[:-]cloud$", RegexOption.IGNORE_CASE)

/** The PC's rule: only LM Studio and Ollama run there, and Ollama's cloud models run on Ollama's servers. */
internal fun runsOnPc(provider: String, model: String) =
    provider == "LM Studio" || (provider == "Ollama" && !OLLAMA_CLOUD.containsMatchIn(model))

/** What continuing a capped task adds, in millionths of a US dollar. The run cap is null when it stays as it is. */
internal data class DeskLeadRaise(val addMicros: Long, val runCapMicros: Long? = null)

/** What a task has used and may use, in millionths of a US dollar. A zero cap means it could not start. Without a raise it can’t get more. */
internal data class DeskLeadCapped(val spentMicros: Long, val capMicros: Long, val raise: DeskLeadRaise? = null)

internal data class DeskLeadTask(
    val number: Int, val name: String, val scope: String, val after: List<Int>, val state: String, val attempt: Int,
    val role: String = "", val model: Int? = null, val why: String = "",
    /** The model this task moves to when its current reply ends. */
    val switching: Int? = null,
    /** The stronger model the lead asks to use after two failures. */
    val raise: Int? = null,
    val estimateUsd: Pair<Double, Double>? = null,
    val capped: DeskLeadCapped? = null,
    /** Several models do this task. Their models can’t change while they work. */
    val racing: Boolean = false,
    val program: String? = null, val done: List<String> = emptyList()
) {
    val asking get() = state == "asking" && raise != null
    val atCap get() = state == "capped" && capped != null
}

internal data class DeskLeadDecision(
    val seq: Long, val at: Long, val by: String, val kind: String, val task: Int?, val detail: String
)

/** What the owner added while the work was under way. Without a task it is for everything unfinished. */
internal data class DeskLeadNote(val text: String, val task: Int?)

/** Everything an approval covers. Two equal plans show the owner the same thing. */
internal data class DeskLeadPlan(
    val revision: String?, val goal: String, val folder: String, val commit: String, val provider: String, val model: String,
    val capUsd: Double?, val limits: List<Int>, val tasks: List<List<Any?>>, val models: List<DeskLeadModel>,
    val notes: List<DeskLeadNote>, val shot: String
)

/** The PC’s own words, always last in its problem text. */
internal const val COST_OPEN = "Part of the cost is unknown. The Fleet lead tab on the PC shows for which model."

/** One Fleet lead run as the PC described it. A state from a newer PC stays readable but offers no decision. */
internal data class DeskLeadRun(
    val id: String, val phase: String, val goal: String, val folder: String, val commit: String,
    val provider: String, val model: String, val capUsd: Double?, val spentUsd: Double?,
    val parallel: Int, val turns: Int, val minutes: Int, val full: Boolean,
    val tasks: List<DeskLeadTask>, val revision: String?, val branch: String, val problem: String,
    val log: List<DeskLeadDecision>,
    /** Empty when the PC uses one model for everything or doesn’t share the choices. */
    val models: List<DeskLeadModel> = emptyList(),
    /** The owner lets this phone review, approve and send back the finished work. */
    val canReview: Boolean = false,
    /** The owner's last build and test run on the PC. */
    val check: String = "",
    /**
     * The part of [spentUsd] the PC only holds because its real cost is unknown. Zero means part of the cost is unknown
     * and nothing is held for it. Null means the PC doesn’t say, which older PCs never do, so it is no promise either way.
     */
    val unknownUsd: Double? = null,
    /** The owner's guidance so far, oldest first. */
    val notes: List<DeskLeadNote> = emptyList(),
    /** The run ended with unfinished tasks and can go on with them. */
    val canRetry: Boolean = false,
    /** Files the owner's branch changed too. The result can’t be applied before a worker redid them. */
    val clash: List<String> = emptyList(),
    /** What a model saw in the screenshot the goal came with. The plan was made from it. */
    val shot: String = ""
) {
    /** Tasks that still take guidance. */
    val guidable get() = if (phase == "running" || phase == "interrupted")
        tasks.filter { it.state in setOf("waiting", "asking", "capped", "running") } else emptyList()

    /** No plan was approved, so trying again starts with a new one. Stop marks the tasks of a declined plan as skipped too. */
    val planless get() = branch.isBlank() && tasks.none { it.attempt > 0 } && log.none { it.kind == "plan-approved" }

    /** What went wrong. The PC ends it with [COST_OPEN] for older apps, which the cost line here says itself when [unknownUsd] is 0. */
    val shownProblem get() = if (capUsd != null && unknownUsd == 0.0) problem.removeSuffix(COST_OPEN).trimEnd() else problem

    /** Tasks a worker can change again after the run finished. */
    val changeable get() = tasks.filter { it.role != "scout" && it.state in setOf("done", "unchanged", "failed") }

    val programs get() = tasks.any { it.program != null }

    val plan get() = DeskLeadPlan(revision, goal, folder, commit, provider, model, capUsd, listOf(parallel, turns, minutes),
        tasks.map { listOf(it.number, it.name, it.scope, it.after, it.role, it.model, it.why, it.program, it.done) }, models, notes, shot)

    val stage get() = when (phase) {
        "planning", "running" -> RunStage.RUNNING
        "ready", "applied" -> RunStage.DONE
        "failed" -> RunStage.FAILED
        "stopped" -> RunStage.STOPPED
        else -> RunStage.WAITING
    }

    /** The plan waits, but it could not be shown in full here. */
    val reviewOnPc get() = phase == "plan-review" && revision == null

    /** Whether this phone may still choose the task’s model. Finished work keeps the one it used. */
    fun canAssign(task: DeskLeadTask) = task.model != null && when (phase) {
        "plan-review" -> revision != null && models.size > 1 && !task.racing
        "running", "interrupted" -> task.asking || (models.size > 1 && !task.racing && (task.state == "waiting" || task.state == "running" || task.atCap))
        else -> false
    }

    /** The stronger model the lead asks for, when using it could start sending this task's files to a service. */
    fun leavingPc(task: DeskLeadTask) = task.raise?.let(models::getOrNull)
        ?.takeIf { next -> !next.onPc && task.model?.let(models::getOrNull)?.let { it.onPc || !it.hosted } != false }

    /** Whether the task waits for the owner, who may also leave it out. */
    fun canLeaveOut(task: DeskLeadTask) = task.model != null && (phase == "running" || phase == "interrupted") && (task.asking || task.atCap)

    /** The amounts this phone may allow for a capped task, or null when the PC offers none. */
    fun raiseFor(task: DeskLeadTask) = task.capped?.raise.takeIf { task.atCap && canLeaveOut(task) }

    val actions get() = when (phase) {
        "plan-review" -> if (revision == null) listOf(DeskLeadAction.Stop) else listOf(DeskLeadAction.Approve, DeskLeadAction.Decline)
        "interrupted" -> listOf(DeskLeadAction.Continue, DeskLeadAction.Stop)
        "planning", "running" -> listOf(DeskLeadAction.Stop)
        else -> emptyList()
    }
}

/** Services the PC names that never run on it. Any other name is new to this phone. */
private val HOSTED = setOf("OpenAI", "Anthropic", "Google Gemini", "Mistral", "Groq", "DeepSeek", "OpenRouter", "ChatGPT (Codex)", "Ollama")

private val UNSAFE = Regex("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]")
private val HIDDEN = Regex("""\[(?:hidden|pairing code)]""")

private fun JsonObject.optionalText(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
private fun JsonObject.count(key: String, range: IntRange) = number(key).also { require(it in range.first..range.last) }.toInt()
private fun JsonObject.usd(key: String) = (get(key) as? JsonPrimitive)?.let {
    require(!it.isString)
    requireNotNull(it.doubleOrNull).also { value -> require(value.isFinite() && value >= 0) }
}

/** The most the PC accepts for one amount the owner allows, in millionths of a US dollar. */
private const val MOST_MICROS = 1_000_000_000L
private fun JsonObject.micros(key: String, range: LongRange) = number(key).also { require(it in range) }
private fun JsonObject.capped() = DeskLeadCapped(micros("spentMicros", 0..Long.MAX_VALUE), micros("capMicros", 0..Long.MAX_VALUE), get("raise")?.jsonObject?.run {
    DeskLeadRaise(micros("addMicros", 1..MOST_MICROS), if ("runCapMicros" in this) micros("runCapMicros", 1..MOST_MICROS) else null)
})

/** An empty result means the PC has no run, or none in a folder shared with this phone. */
internal fun JsonElement.leadRun(): DeskLeadRun? = leadRun(programReview = false)

internal fun JsonElement.leadRun(programReview: Boolean): DeskLeadRun? {
    val view = jsonObject["run"]?.jsonObject ?: return null
    // An approval covers these words, so a hidden, shortened or invisible part leaves the decision to the PC.
    var whole = true
    fun shown(value: String, limit: Int): String {
        val text = value.replace(UNSAFE, " ").takeWhole(limit)
        if (text != value || HIDDEN.containsMatchIn(value)) whole = false
        return text
    }
    fun note(value: String, limit: Int) = value.replace(UNSAFE, " ").trim().takeWhole(limit)

    val goal = shown(view.string("goal"), 1000)
    val folder = shown(view.string("folder"), 256)
    val shot = shown(view.optionalText("shot"), 1500)
    val commit = shown(view.string("commit"), 40)
    val provider = shown(view.string("provider"), 80)
    val model = shown(view.string("model"), 256)
    val models = (view["models"] as? JsonArray).orEmpty().also { require(it.size <= 12) }.map { row ->
        with(row.jsonObject) {
            DeskLeadModel(shown(string("provider"), 80), shown(string("model"), 256), shown(optionalText("effort"), 32), get("free") == JsonPrimitive(true))
        }
    }
    fun JsonObject.place(key: String) = if (key in this) count(key, models.indices) else null
    val tasks = view.getValue("tasks").jsonArray.also { require(it.size <= 12) }.map { row ->
        with(row.jsonObject) {
            val program = get("agent")?.jsonObject?.let { shown(it.string("name"), 40) }
            val done = get("done")?.jsonArray.orEmpty().also { require(it.size <= 3) }.map {
                shown(it.jsonPrimitive.also { point -> require(point.isString) }.content, 200)
            }
            if (program != null && (program.isBlank() || !programReview || models.isEmpty() ||
                    view["programCosts"] != JsonPrimitive("outside-cap") || "model" in this || "estimateUsd" in this)) whole = false
            DeskLeadTask(count("number", 1..12), shown(string("name"), 200), shown(string("scope"), 300),
                getValue("after").jsonArray.map { it.jsonPrimitive.run { require(!isString); content.toInt() } }.also { require(it.size <= 12) },
                note(string("state"), 32), count("attempt", 0..1000),
                shown(optionalText("role"), 32), if (models.isEmpty() || program != null) null else count("model", models.indices), shown(optionalText("why"), 200),
                place("switching"), place("raise"), (get("estimateUsd") as? JsonArray)?.let { range ->
                    require(range.size == 2)
                    val (low, high) = range.map { requireNotNull(it.jsonPrimitive.also { value -> require(!value.isString) }.doubleOrNull) }
                    require(low.isFinite() && high.isFinite() && low >= 0 && high >= low)
                    low to high
                }, get("capped")?.jsonObject?.capped(), "race" in this && count("race", 1..12) > 0, program, done)
        }
    }
    require(tasks.distinctBy { it.number }.size == tasks.size)
    val notes = (view["notes"] as? JsonArray).orEmpty().also { require(it.size <= 3000) }.map { row ->
        with(row.jsonObject) { DeskLeadNote(shown(string("text"), LEAD_NOTE_LIMIT), if ("task" in this) count("task", 1..12) else null) }
    }
    val phase = note(view.string("phase"), 32)
    if (view["reviewOnPc"] == JsonPrimitive(true) || ("programCosts" in view && tasks.none { it.program != null })) whole = false
    val revision = view.optionalText("revision").takeIf {
        it.isNotEmpty() && phase == "plan-review" && whole && tasks.isNotEmpty() && goal.isNotBlank()
    }?.checkedId()
    val log = (view["log"] as? JsonArray).orEmpty().also { require(it.size <= 100) }.map { row ->
        with(row.jsonObject) {
            DeskLeadDecision(number("seq"), number("at"), note(string("by"), 32), note(string("kind"), 48),
                if ("task" in this) count("task", 1..12) else null, note(optionalText("detail"), 200))
        }
    }
    require(log.distinctBy { it.seq }.size == log.size)
    return DeskLeadRun(
        view.string("run").checkedId(), phase, goal, folder, commit, provider, model, view.usd("capUsd"), view.usd("spentUsd"),
        view.count("parallel", 1..100), view.count("turns", 1..10_000), view.count("minutes", 1..100_000), view.flag("full"),
        tasks, revision, note(view.optionalText("branch"), 200), note(view.optionalText("problem"), 300), log, models,
        phase == "ready" && tasks.none { it.program != null } && view["canReview"] == JsonPrimitive(true), note(view.optionalText("check"), 32), view.usd("unknownUsd"),
        notes, view["canRetry"] == JsonPrimitive(true),
        (view["clash"] as? JsonArray).orEmpty().also { require(it.size <= 50) }.map { note(it.jsonPrimitive.also { path -> require(path.isString) }.content, 300) }, shot
    )
}
