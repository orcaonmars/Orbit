package com.hydrogen.ai.desktop

import java.text.Normalizer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** Only a choice returned by the current PC is tappable. Never construct or send a path. */
internal class DeskFileChoice(
    val root: DeskFolder, val name: String = root.name, val ref: String? = null, val directory: Boolean = true
)

/** Session-only data. Neither ticket, refs nor text belong in saved state or chat. */
internal sealed interface DeskFilePage {
    class Options(val parent: DeskFileChoice?, val choices: List<DeskFileChoice>, val limited: Boolean) : DeskFilePage
    class Waiting(val choice: DeskFileChoice, val ticket: String) : DeskFilePage
    class Preview(val choice: DeskFileChoice, val text: String) : DeskFilePage
    class Problem(val message: String) : DeskFilePage
}

private val FILE_REF = Regex("[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}")
private val UNSAFE_NAME = Regex("""[\p{Cc}\p{Cf}\p{Cs}\p{Zl}\p{Zp}<>:"/\\|?*]""")

private fun String.entryName() = also {
    require(length in 1..128 && isNotBlank() && trim() == this && !endsWith('.') && !UNSAFE_NAME.containsMatchIn(this))
}

/** Response parsing never interpolates server errors, unknown fields or malformed names into UI. */
private inline fun <T> parseFileReply(block: () -> T): T = try {
    block()
} catch (_: Exception) {
    throw DeskRefusal("This file response couldn’t be verified. Request a fresh list on your PC.")
}

internal fun DeskFilePage.Waiting.readReply(result: JsonElement): DeskFilePage = parseFileReply {
    val body = result.jsonObject
    when (body.string("state")) {
        "pending" -> {
            require(body.size == 1)
            this
        }
        "listed" -> {
            require(choice.directory && body.keys == setOf("state", "entries", "limited"))
            val rows = body.getValue("entries").jsonArray
            require(rows.size <= 50)
            val entries = rows.map {
                val item = it.jsonObject
                require(item.keys == setOf("ref", "name", "kind"))
                val ref = item.string("ref").also { id -> require(FILE_REF.matches(id) && id != choice.ref) }
                val kind = item.string("kind")
                require(kind == "folder" || kind == "file")
                DeskFileChoice(choice.root, item.string("name").entryName(), ref, kind == "folder")
            }
            require(entries.distinctBy { it.ref }.size == entries.size)
            require(entries.distinctBy { Normalizer.normalize(it.name, Normalizer.Form.NFC).lowercase() }.size == entries.size)
            DeskFilePage.Options(choice, entries, body.flag("limited"))
        }
        "preview" -> {
            require(!choice.directory && body.keys == setOf("state", "name", "text"))
            require(body.string("name") == choice.name)
            val text = body.string("text")
            require(text.length <= 16_384 && text.encodeToByteArray(throwOnInvalidSequence = true).size <= 16_384)
            require(text.none { it.isISOControl() && it != '\r' && it != '\n' && it != '\t' })
            DeskFilePage.Preview(choice, text)
        }
        else -> error("Unknown file response")
    }
}

/** Created only when the authenticated hello explicitly advertises review on the PC. */
internal class DeskFileReads(
    private val request: suspend (String, JsonObjectBuilder.() -> Unit) -> JsonElement
) {
    suspend fun roots(): DeskFilePage.Options {
        val result = request("folders.list") {}
        val folders = parseFileReply { result.folders() }
        return DeskFilePage.Options(null, folders.filter { it.browse }.map { DeskFileChoice(it) }, limited = false)
    }

    suspend fun ask(choice: DeskFileChoice, stillPaired: () -> Boolean): DeskFilePage.Waiting {
        // Refresh grants immediately before each explicit read. No fallback to an ordinary project.
        val root = choice.root
        require(root.browse && (choice.ref?.let(FILE_REF::matches) ?: choice.directory))
        if (roots().choices.none { it.root.id == root.id && it.root.name == root.name } || !stillPaired()) {
            throw DeskRefusal("This folder is no longer shared for browsing. Check sharing on your PC.")
        }
        val receipt = request(if (choice.directory) "files.list" else "files.preview") {
            put("folder", root.id)
            put("folderName", root.name)
            choice.ref?.let { put(if (choice.directory) "directory" else "file", it) }
        }
        return parseFileReply {
            val body = receipt.jsonObject
            require(body.keys == setOf("ticket", "expiresInMs") && body.number("expiresInMs") == 60_000L)
            val ticket = body.string("ticket").also { require(FILE_REF.matches(it)) }
            DeskFilePage.Waiting(choice, ticket)
        }
    }

    suspend fun check(waiting: DeskFilePage.Waiting): DeskFilePage =
        waiting.readReply(request("files.poll") { put("ticket", waiting.ticket) })

    suspend fun cancel(waiting: DeskFilePage.Waiting) {
        val result = request("files.cancel") { put("ticket", waiting.ticket) }
        parseFileReply { require(result.jsonObject.isEmpty()) }
    }
}
