package com.hydrogen.ai.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** A small interactive page a model wrote. [libraries] are names from [VisualSource.LIBRARIES]. */
data class Visual(val title: String?, val html: String, val libraries: List<String>)

/** Interactive visuals come as a fenced block for any model, or through a tool for a chat that uses tools. */
object VisualSource {
    const val MAX_BYTES = 256 * 1024
    const val TOOL = "render_visualization"
    private const val MAX_TITLE = 80

    /** The only code a visual can ask for. Each is a file inside the app, never an address. */
    val LIBRARIES = listOf("chart.js", "three", "katex")

    const val TOOL_DESCRIPTION = "Show the person one small interactive visual, when moving or trying something explains more than words. " +
        "html is the body of a page with its own inline style and script. It runs offline: no web addresses, storage or eval. " +
        "Libraries, loaded for you as globals: chart.js (Chart), three (THREE with OrbitControls), katex (katex, renderMathInElement). " +
        "It must fit a phone, 300 px wide, in light and dark: use the CSS colors --text, --muted, --line and --accent. " +
        "Label every control and give units. orbit.ask(text) offers the person a follow-up message to send."

    val TOOL_PARAMETERS: JsonObject = Json.parseToJsonElement(
        """{"type":"object","additionalProperties":false,"required":["title","html"],"properties":{"title":{"type":"string","maxLength":80},""" +
            """"html":{"type":"string"},"libraries":{"type":"array","items":{"type":"string","enum":["chart.js","three","katex"]}}}}"""
    ) as JsonObject

    fun tooLarge(html: String) = html.length > MAX_BYTES || html.toByteArray().size > MAX_BYTES

    /** The visual in a finished block such as "html visual chart.js", or null when it is ordinary code. */
    fun fence(block: MdBlock.CodeBlock): Visual? {
        if (!block.closed || block.code.isBlank() || !block.language.equals("html", ignoreCase = true)) return null
        val words = block.meta.trim().lowercase().split(Regex("[\\s,]+"))
        if (words.first() != "visual") return null
        return Visual(title(block.code), block.code, words.drop(1).filter { it in LIBRARIES }.distinct())
    }

    private fun title(html: String): String? = Regex("<title>([^<]{1,200})</title>", RegexOption.IGNORE_CASE).find(html)
        ?.groupValues?.get(1)?.replace(Regex("\\s+"), " ")?.trim()?.take(MAX_TITLE)?.takeIf { it.isNotEmpty() }

    class Problem(override val message: String) : Exception(message)

    /** Checks what a model sent to [TOOL]. The [Problem] is written for the model, so it can try again. */
    fun read(arguments: JsonObject): Visual {
        arguments.keys.firstOrNull { it !in setOf("title", "html", "libraries") }?.let {
            throw Problem("Unknown argument ${it.take(40)}. Send title, html and optional libraries.")
        }
        fun text(name: String) = (arguments[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }
        val title = text("title")?.takeIf { it.length <= MAX_TITLE } ?: throw Problem("Send a title of 1 to 80 characters.")
        val html = text("html") ?: throw Problem("Send the visual as text in html.")
        if (tooLarge(html)) {
            throw Problem("The html is ${(html.toByteArray().size + 1023) / 1024} KiB. The limit is 256 KiB, so make the visual smaller.")
        }
        val asked = arguments["libraries"] ?: JsonArray(emptyList())
        val names = (asked as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf { word -> word.isString }?.content }
        if (names == null || !names.all { it in LIBRARIES }) {
            throw Problem("The libraries can only be ${LIBRARIES.joinToString(", ")}. Write anything else yourself.")
        }
        return Visual(title.trim(), html, names.filterNotNull().distinct())
    }

    /** The visual an earlier tool request showed, or null for any other request. */
    fun shown(call: ToolCallRecord): Visual? {
        if (!isTool(call) || !call.executed) return null
        val arguments = runCatching { Json.parseToJsonElement(call.argumentsJson) }.getOrNull() as? JsonObject ?: return null
        return try { read(arguments) } catch (_: Problem) { null }
    }

    /** Pagoda's own tool. One with the same name on a tool server has that server's name with it. */
    fun isTool(call: ToolCallRecord) = call.name == TOOL && call.server == null && call.answered
}
