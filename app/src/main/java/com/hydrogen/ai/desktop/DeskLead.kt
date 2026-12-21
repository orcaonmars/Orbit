package com.hydrogen.ai.desktop

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The longest note Orbit Desktop takes with a request for a new plan. */
internal const val LEAD_NOTE_LIMIT = 500
internal const val LEAD_CHANGED = "This run changed. Review its latest plan or status."
internal const val LEAD_DENIED = "Your PC didn’t accept this. Refresh, then review the latest plan or check the run there."
internal const val LEAD_GONE = "That run is no longer on your PC, or its folder isn’t shared."
internal const val LEAD_UNCONFIRMED = "Your PC didn’t confirm this. Check the run there before trying again."

/** Starting a run, applying its result and Full autonomy stay on the PC, so they have no action here. */
internal enum class DeskLeadAction(val wire: String, val decides: Boolean = false) {
    Approve("approve", true), Decline("decline", true), Continue("continue"), Stop("stop")
}

internal data class DeskLeadTask(
    val number: Int, val name: String, val scope: String, val after: List<Int>, val state: String, val attempt: Int
)

internal data class DeskLeadDecision(
    val seq: Long, val at: Long, val by: String, val kind: String, val task: Int?, val detail: String
)

/** Everything an approval covers. Two equal plans show the owner the same thing. */
internal data class DeskLeadPlan(
    val revision: String?, val goal: String, val folder: String, val commit: String, val provider: String, val model: String,
    val capUsd: Double?, val limits: List<Int>, val tasks: List<List<Any>>
)

/** One Fleet lead run as the PC described it. A state from a newer PC stays readable but offers no decision. */
internal data class DeskLeadRun(
    val id: String, val phase: String, val goal: String, val folder: String, val commit: String,
    val provider: String, val model: String, val capUsd: Double?, val spentUsd: Double?,
    val parallel: Int, val turns: Int, val minutes: Int, val full: Boolean,
    val tasks: List<DeskLeadTask>, val revision: String?, val branch: String, val problem: String,
    val log: List<DeskLeadDecision>
) {
    val plan get() = DeskLeadPlan(revision, goal, folder, commit, provider, model, capUsd, listOf(parallel, turns, minutes),
        tasks.map { listOf(it.number, it.name, it.scope, it.after) })

    /** The plan waits, but it could not be shown in full here. */
    val reviewOnPc get() = phase == "plan-review" && revision == null

    val actions get() = when (phase) {
        "plan-review" -> if (revision == null) listOf(DeskLeadAction.Stop) else listOf(DeskLeadAction.Approve, DeskLeadAction.Decline)
        "interrupted" -> listOf(DeskLeadAction.Continue, DeskLeadAction.Stop)
        "planning", "running" -> listOf(DeskLeadAction.Stop)
        else -> emptyList()
    }
}

private val UNSAFE = Regex("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]")
private val HIDDEN = Regex("""\[(?:hidden|pairing code)]""")

private fun JsonObject.optionalText(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
private fun JsonObject.count(key: String, range: IntRange) = number(key).also { require(it in range.first..range.last) }.toInt()
private fun JsonObject.usd(key: String) = (get(key) as? JsonPrimitive)?.let {
    require(!it.isString)
    requireNotNull(it.doubleOrNull).also { value -> require(value.isFinite() && value >= 0) }
}

/** An empty result means the PC has no run, or none in a folder shared with this phone. */
internal fun JsonElement.leadRun(): DeskLeadRun? {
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
    val commit = shown(view.string("commit"), 40)
    val provider = shown(view.string("provider"), 80)
    val model = shown(view.string("model"), 256)
    val tasks = view.getValue("tasks").jsonArray.also { require(it.size <= 12) }.map { row ->
        with(row.jsonObject) {
            DeskLeadTask(count("number", 1..12), shown(string("name"), 200), shown(string("scope"), 300),
                getValue("after").jsonArray.map { it.jsonPrimitive.run { require(!isString); content.toInt() } }.also { require(it.size <= 12) },
                note(string("state"), 32), count("attempt", 0..1000))
        }
    }
    require(tasks.distinctBy { it.number }.size == tasks.size)
    val phase = note(view.string("phase"), 32)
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
        tasks, revision, note(view.optionalText("branch"), 200), note(view.optionalText("problem"), 300), log
    )
}
