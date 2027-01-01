package com.hydrogen.ai.desktop

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal const val LEAD_REVIEW_OLD = "This review is out of date, or approving from the phone was turned off on your PC. Open the changes again."
internal const val LEAD_REVIEW_OFF = "Your PC can’t show these changes right now. Review them there."

/** One changed file. Without a patch, only the PC can show the change. */
internal data class DeskLeadFile(val path: String, val patch: String?)

/** A finished run's whole change. [review] names the exact result, and is null unless this phone may approve it. */
internal data class DeskLeadReview(
    val run: String, val review: String?, val branch: String, val from: String, val to: String, val moved: Boolean,
    val tested: String, val files: List<DeskLeadFile>,
    /** Changed files the project's checks rely on, so a pass is partly the workers' own word. Empty from an older PC. */
    val touched: List<String> = emptyList()
) {
    /** Some of the change can't be shown here. */
    val partial get() = files.isEmpty() || files.any { it.patch == null }
}

private const val REVIEW_FILES = 200
private const val REVIEW_TOUCHED = 50
private const val REVIEW_PATH = 300
private const val REVIEW_PATCH = 60_000
private const val REVIEW_TOTAL = 600_000

// Characters that can make a line look like something else. The same rule as on the PC.
private const val BIDI = "\\u061C\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069"
private val MISLEADING = Regex("[\\p{Cc}&&[^\\n\\r\\t]]|[$BIDI]")
internal val NOT_A_NAME = Regex("[\\p{Cc}\\p{Zl}\\p{Zp}$BIDI]")

/** Every changed file of a reply. A file that can't be shown exactly as it is has no patch. */
internal fun JsonObject.leadFiles(): List<DeskLeadFile> {
    var size = 0
    val files = getValue("files").jsonArray.also { require(it.size <= REVIEW_FILES) }.map { row ->
        with(row.jsonObject) {
            val path = string("path").also { require(it.length <= REVIEW_PATH) }
            val patch = if ("patch" in this) string("patch") else null
            require(patch == null || patch.length <= REVIEW_PATCH)
            size += patch?.length ?: 0
            DeskLeadFile(path.replace(NOT_A_NAME, " "), patch?.takeUnless {
                NOT_A_NAME.containsMatchIn(path) || MISLEADING.containsMatchIn(it) || deskPatch(it).lines.none { line -> line.kind == '@' }
            })
        }
    }
    require(size <= REVIEW_TOTAL)
    return files
}

/** Null when the result is already in the owner's branch. */
internal fun JsonElement.leadReview(run: String): DeskLeadReview? = with(jsonObject) {
    if (get("applied") == JsonPrimitive(true)) return null
    require(string("run") == run)
    val files = leadFiles()
    // A list that can't be read is refused, not dropped: a pass must not look better than the PC says it is.
    val touched = get("touched")?.jsonArray?.also { require(it.size <= REVIEW_TOUCHED) }.orEmpty().map { row ->
        val path = row.jsonPrimitive.also { require(it.isString) }.content
        require(path.isNotBlank() && path.length <= REVIEW_PATH)
        path.replace(NOT_A_NAME, " ")
    }
    val branch = string("branch").also { require(it.isNotBlank() && it.length <= 200) }
    val tested = string("tested").take(32)
    val shown = DeskLeadReview(run, null, branch.replace(NOT_A_NAME, " "), string("from").take(12), string("to").take(12), flag("moved"), tested, files, touched)
    // Approve only what is all on screen, whatever the PC says about it.
    val whole = !shown.partial && shown.branch == branch && get("applyOnPc") != JsonPrimitive(true) && (tested == "passed" || tested == "off")
    shown.copy(review = if (whole && "review" in this) string("review").checkedId() else null)
}

/** One line of a patch. [line] is its number in the new file, for a line that is there. */
internal data class DeskPatchLine(val text: String, val kind: Char, val line: Int? = null)
internal data class DeskPatch(val added: Boolean, val removed: Boolean, val lines: List<DeskPatchLine>)

private val HUNK = Regex("""@@ -\d+(?:,\d+)? \+(\d+)(?:,\d+)? @@.*""")

/** The lines to show. The file header is left out, since the path is shown on its own. */
internal fun deskPatch(patch: String): DeskPatch {
    var next: Int? = null
    var added = false
    var removed = false
    val lines = mutableListOf<DeskPatchLine>()
    for (row in patch.removeSuffix("\n").split('\n')) {
        val raw = row.removeSuffix("\r")
        val hunk = HUNK.matchEntire(raw)
        val at = next
        when {
            hunk != null -> {
                next = hunk.groupValues[1].toIntOrNull()
                lines += DeskPatchLine(raw, '@')
            }
            lines.isEmpty() && raw.startsWith("===") -> Unit
            lines.isEmpty() && raw.startsWith("--- ") -> added = raw == "--- /dev/null"
            lines.isEmpty() && raw.startsWith("+++ ") -> removed = raw == "+++ /dev/null"
            at != null && (raw.startsWith("+") || raw.startsWith(" ")) -> {
                lines += DeskPatchLine(raw, raw[0], at)
                next = at + 1
            }
            else -> lines += DeskPatchLine(raw, raw.firstOrNull() ?: ' ')
        }
    }
    return DeskPatch(added, removed, lines)
}
