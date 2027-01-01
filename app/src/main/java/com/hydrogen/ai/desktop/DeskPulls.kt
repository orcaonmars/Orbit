package com.hydrogen.ai.desktop

import androidx.annotation.StringRes
import com.hydrogen.ai.R
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal const val PULL_CHANGED = "This changed, or allowing it from the phone was turned off on your PC. Open it again."
internal const val PULL_GONE = "This is no longer waiting for you. Check the pull request on your PC."
internal const val PULL_UNCONFIRMED = "Your answer couldn’t be confirmed. Check the pull request on your PC."

internal enum class DeskPullAsk(val wire: String) { Push("push"), Merge("merge") }
internal data class DeskPull(val number: Int, val title: String, val step: String)

/** One piece of pull request work on the PC: a merge, a fix of failed checks, or a list merged in order. */
internal data class DeskPullWork(
    val id: String, val folder: String, val repo: String, val kind: String, val state: String, val at: Int, val items: List<DeskPull>,
    val problem: String?, val attempt: Int?, val attempts: Int?, val asks: DeskPullAsk?
) {
    val current get() = items[at]
}

/** [mayAllow] is true only while the owner lets this phone allow pushes and merges. */
internal data class DeskPulls(val works: List<DeskPullWork> = emptyList(), val mayAllow: Boolean = false) {
    /** Everything under way, newest first, and the last one that is done. */
    val shown get() = works.filter { it.state != "done" }.asReversed() + listOfNotNull(works.lastOrNull { it.state == "done" })
}

/** All that one yes covers. [review] names it, and is null unless everything is on screen and this phone may allow it. */
internal data class DeskPullReview(
    val work: String, val ask: DeskPullAsk, val review: String?, val number: Int, val title: String, val repo: String,
    val branch: String, val base: String, val commit: String, val from: String, val files: List<DeskLeadFile>,
    val touched: List<String>, val conflicts: List<String>, val method: String, val checks: String, val deletes: Boolean
) {
    fun matches(waiting: DeskPullWork) = waiting.id == work && waiting.asks == ask && waiting.current.number == number
}

@StringRes internal fun pullMethod(method: String): Int? = when (method) {
    "squash" -> R.string.pc_pulls_method_squash
    "merge" -> R.string.pc_pulls_method_merge
    "rebase" -> R.string.pc_pulls_method_rebase
    else -> null
}

private const val PULL_WORKS = 100
private const val PULL_ITEMS = 200
private const val PULL_PATHS = 50

private fun JsonObject.count(key: String) = number(key).also { require(it in 0..Int.MAX_VALUE) }.toInt()
private fun JsonObject.label(key: String, max: Int = 300) = string(key).replace(NOT_A_NAME, " ").takeWhole(max)
private fun JsonObject.paths(key: String) = get(key)?.jsonArray?.also { require(it.size <= PULL_PATHS) }.orEmpty().map { row ->
    row.jsonPrimitive.asText().also { require(it.isNotBlank() && it.length <= 300) }.replace(NOT_A_NAME, " ")
}

internal fun JsonElement.pulls(): DeskPulls = with(jsonObject) {
    val works = getValue("works").jsonArray.also { require(it.size <= PULL_WORKS) }.map { row ->
        with(row.jsonObject) {
            val items = getValue("items").jsonArray.also { require(it.size in 1..PULL_ITEMS) }.map { item ->
                with(item.jsonObject) { DeskPull(count("number"), label("title"), string("step").take(40)) }
            }
            val state = string("state").take(40)
            DeskPullWork(
                string("id").checkedId(), label("folder"), label("repo"), string("kind").take(40), state,
                count("at").also { require(it in items.indices) }, items,
                if ("problem" in this) label("problem", 1000) else null,
                if ("attempt" in this) count("attempt") else null, if ("attempts" in this) count("attempts") else null,
                if (state == "review" && "asks" in this) DeskPullAsk.entries.find { it.wire == string("asks") } else null
            )
        }
    }
    require(works.distinctBy { it.id }.size == works.size)
    DeskPulls(works, get("mayAllow") == JsonPrimitive(true))
}

internal fun JsonElement.pullReview(work: DeskPullWork): DeskPullReview = with(jsonObject) {
    val ask = checkNotNull(work.asks)
    require(string("work") == work.id && string("kind") == ask.wire && count("number") == work.current.number)
    val push = ask == DeskPullAsk.Push
    val files = if (push) leadFiles() else emptyList()
    val method = if (push) "" else string("method").take(40)
    val checks = if (push) "" else string("checks").take(40)
    val shown = DeskPullReview(
        work.id, ask, null, count("number"), label("title"), label("repo"), label("branch"), label("base"),
        string("commit").take(12), if (push) string("from").take(12) else "", files, paths("touched"), paths("conflicts"), method, checks,
        get("deletes") == JsonPrimitive(true)
    )
    // Offer a yes only for what is all on screen, whatever the PC says about it.
    val named = shown.branch.isNotBlank() && shown.base.isNotBlank() &&
        shown.branch == string("branch") && shown.base == string("base") && shown.repo == string("repo")
    val known = if (push) files.isNotEmpty() && files.all { it.patch != null }
        else pullMethod(method) != null && (checks == "passed" || checks == "none")
    shown.copy(review = if (named && known && "onPc" !in this && "review" in this) string("review").checkedId() else null)
}
