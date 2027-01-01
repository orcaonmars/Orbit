package com.hydrogen.ai.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualSourceTest {
    private fun block(markdown: String) = MarkdownParser.parse(markdown).filterIsInstance<MdBlock.CodeBlock>().single()
    private fun read(json: String) = VisualSource.read(Json.parseToJsonElement(json) as JsonObject)
    private fun problem(json: String) = assertThrows(VisualSource.Problem::class.java) { read(json) }.message

    @Test fun onlyAFinishedHtmlVisualBlockIsAVisual() {
        val visual = VisualSource.fence(block("```html visual three, chart.js three jquery\n<title> A  planet </title><p>Hi</p>\n```"))!!
        assertEquals("A planet", visual.title)
        assertEquals(listOf("three", "chart.js"), visual.libraries)
        assertTrue(visual.html.endsWith("<p>Hi</p>"))
        assertNull(VisualSource.fence(block("```HTML Visual\n<p>Hi</p>\n```"))!!.title)
        for (other in listOf("```html visual\n<p>Hi</p>", "```html\n<p>Hi</p>\n```", "```html visuals\n<p>Hi</p>\n```", "```js visual\n1\n```", "```html visual\n\n```")) {
            assertNull(other, VisualSource.fence(block(other)))
        }
    }

    @Test fun whatIsWrongWithARequestIsSaidPlainly() {
        assertEquals(Visual("Boxes", "<p>Hi</p>", listOf("katex")), read("""{"title":" Boxes ","html":"<p>Hi</p>","libraries":["katex","katex"]}"""))
        assertEquals("Send a title of 1 to 80 characters.", problem("""{"html":"x"}"""))
        assertEquals("Send a title of 1 to 80 characters.", problem("""{"title":"${"a".repeat(81)}","html":"x"}"""))
        assertEquals("Send the visual as text in html.", problem("""{"title":"a","html":5}"""))
        assertEquals("Unknown argument url. Send title, html and optional libraries.", problem("""{"title":"a","html":"x","url":"y"}"""))
        for (libraries in listOf("[\"jquery\"]", "\"three\"", "[1]", "null")) {
            assertEquals("The libraries can only be chart.js, three, katex. Write anything else yourself.", problem("""{"title":"a","html":"x","libraries":$libraries}"""))
        }
        // The limit is in bytes, and this is three for each character.
        val large = buildJsonObject { put("title", "a"); put("html", "\u4e2d".repeat(90_000)) }
        assertEquals("The html is 264 KiB. The limit is 256 KiB, so make the visual smaller.",
            assertThrows(VisualSource.Problem::class.java) { VisualSource.read(large) }.message)
    }

    @Test fun onlyOrbitsOwnFinishedRequestIsShown() {
        val call = ToolCallRecord("1.1", VisualSource.TOOL, """{"title":"a","html":"x"}""", executed = true, answered = true)
        assertEquals("a", VisualSource.shown(call)?.title)
        assertNull(VisualSource.shown(call.copy(executed = false)))
        assertNull(VisualSource.shown(call.copy(server = "Notes")))
        assertNull(VisualSource.shown(call.copy(argumentsJson = "{")))
    }

    @Test fun teachingItStaysShort() {
        // About four characters a token.
        assertTrue(VisualSource.TOOL_DESCRIPTION.length + VisualSource.TOOL_PARAMETERS.toString().length < 600 * 4)
        val line = OrbitInstructions.DEFAULT_STYLE.substringAfter("For something best understood").substringBefore('\n')
        assertTrue(line.length < 600 * 4 && VisualSource.LIBRARIES.all { it in line })
    }
}
