package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.PromptLibrary
import com.hydrogen.ai.model.PromptPackCodec
import com.hydrogen.ai.model.PromptPackCodec.SharedPrompt
import com.hydrogen.ai.model.PromptTemplate
import com.hydrogen.ai.model.SavedPrompt
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit12PromptLibraryBoundaryAcceptanceTest {

    private fun rawCode(json: String): String =
        PromptPackCodec.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray(Charsets.UTF_8))

    private fun error(text: String): String =
        PromptPackCodec.decode(text).exceptionOrNull()?.message ?: "no error"

    @Test
    fun unicodeTitleCollapsesWhitespaceAndSurvivesLibraryRoundTrip() {
        val text = "\n \t R\u00E9sum\u00E9   d'\u00E9t\u00E9\t日本語 ✨\n第二行 \uD83D\uDE00"
        val expectedTitle = "R\u00E9sum\u00E9 d'\u00E9t\u00E9 日本語 ✨"
        assertEquals(expectedTitle, PromptLibrary.titleFor(text))

        val added = PromptLibrary.add(emptyList(), text, id = "u1")
        assertEquals(listOf(SavedPrompt("u1", expectedTitle, text)), added)
        assertEquals(added, PromptLibrary.decode(PromptLibrary.encode(added)))
    }

    @Test
    fun emptyAndBlankInputsLeaveTheLibraryUnchanged() {
        val empty = emptyList<SavedPrompt>()
        assertNull(PromptLibrary.titleFor(""))
        assertNull(PromptLibrary.titleFor("\n\t \r\n  "))
        assertSame(empty, PromptLibrary.add(empty, "", id = "x"))
        assertSame(empty, PromptLibrary.add(empty, " \n\t\u3000", id = "x"))
        assertEquals(empty, PromptLibrary.remove(empty, "x"))
        assertEquals(empty, PromptLibrary.search(empty, "anything"))
        assertEquals("[]", PromptLibrary.encode(empty))
        assertEquals("", PromptLibrary.preview(SavedPrompt("p", "t", "")))
        assertEquals(
            empty,
            PromptLibrary.decode("""[{"id":"","title":"t","text":"body"},{"id":"a","title":"t","text":"  "}]""")
        )
    }

    @Test
    fun encodeEscapesQuotesBackslashesAndControlCharactersButKeepsUnicodeRaw() {
        val prompt = SavedPrompt("u", "Caf\u00E9 ✨", "line1\n\t\"q\" \\ 日本")
        val encoded = PromptLibrary.encode(listOf(prompt))
        assertEquals("""[{"id":"u","title":"Café ✨","text":"line1\n\t\"q\" \\ 日本"}]""", encoded)
        assertEquals(listOf(prompt), PromptLibrary.decode(encoded))
    }

    @Test
    fun packAcceptsMultibyteTitleAndTextExactlyAtTheLimits() {
        val prompt = SharedPrompt("\u00E9".repeat(PromptPackCodec.MAX_TITLE), "日".repeat(PromptPackCodec.MAX_TEXT))
        assertEquals(listOf(prompt), PromptPackCodec.decode(PromptPackCodec.encode(listOf(prompt))).getOrThrow())

        val title = "a".repeat(PromptPackCodec.MAX_TITLE)
        val decoded = PromptPackCodec.decode(rawCode("{\"prompts\":[{\"title\":\"$title\\u0007\",\"text\":\"ok\"}]}"))
        assertEquals(listOf(SharedPrompt(title, "ok")), decoded.getOrThrow())
    }

    @Test
    fun largestAsciiPackFitsUnderTheTokenLimitAndRoundTrips() {
        val prompts = (1..PromptPackCodec.MAX_PROMPTS).map { i ->
            val head = "Prompt " + i.toString().padStart(2, '0') + " "
            SharedPrompt("T$i", head + "x".repeat(PromptPackCodec.MAX_TEXT - head.length))
        }
        val code = PromptPackCodec.encode(prompts)
        assertTrue(code.length - PromptPackCodec.PREFIX.length <= PromptPackCodec.MAX_TOKEN)
        assertEquals(prompts, PromptPackCodec.decode(code).getOrThrow())
    }

    @Test
    fun decodeReadsTheFirstPackUpToWhitespaceAndToleratesPadding() {
        val one = SharedPrompt("One", "First pack")
        val first = PromptPackCodec.encode(listOf(one))
        val second = PromptPackCodec.encode(listOf(SharedPrompt("Two", "Second pack")))
        assertEquals(listOf(one), PromptPackCodec.decode("see\n$first\tand $second").getOrThrow())
        assertEquals(listOf(one), PromptPackCodec.decode("$first==").getOrThrow())
        assertEquals("No Orbit prompt pack found.", error(""))
        assertEquals("No Orbit prompt pack found.", error("ORBIT-PROMPTS:V1:abc"))
    }

    @Test
    fun decodeNamesBlankTitlesFromFirstLineAndReportsStructuralProblems() {
        val named = PromptPackCodec.decode(rawCode("""{"prompts":[{"title":"  ","text":"\n  First line here\nmore"}]}"""))
        assertEquals(listOf(SharedPrompt("First line here", "First line here\nmore")), named.getOrThrow())

        val extra = PromptPackCodec.decode(rawCode("""{"prompts":[{"title":"A","text":"B","extra":1}],"v":2}"""))
        assertEquals(listOf(SharedPrompt("A", "B")), extra.getOrThrow())

        assertEquals("The prompt pack is damaged.", error(rawCode("""{"prompts":[{"text":"no title"}]}""")))
        assertEquals("The prompt pack is damaged.", error(rawCode("""{"prompts":"nope"}""")))
        assertEquals("The prompt pack has no prompts.", error(rawCode("{}")))
    }

    @Test
    fun mergeIntoHandlesEmptyFullAndSelfDuplicatePacks() {
        val (none, noneAdded) = PromptPackCodec.mergeInto(emptyList(), emptyList(), idPrefix = "p")
        assertEquals(emptyList<SavedPrompt>(), none)
        assertEquals(0, noneAdded)

        val full = (1..PromptLibrary.MAX_PROMPTS).map { SavedPrompt("f$it", "F $it", "Full $it") }
        val (stillFull, fullAdded) = PromptPackCodec.mergeInto(full, listOf(SharedPrompt("New", "Brand new")), idPrefix = "p")
        assertEquals(full, stillFull)
        assertEquals(0, fullAdded)

        val imported = listOf(
            SharedPrompt("", "Alpha body"),
            SharedPrompt("Again", "  Alpha body  "),
            SharedPrompt("Beta title", "Beta")
        )
        val (merged, added) = PromptPackCodec.mergeInto(emptyList(), imported, idPrefix = "p")
        assertEquals(2, added)
        assertEquals(
            listOf(SavedPrompt("p-0", "Alpha body", "Alpha body"), SavedPrompt("p-2", "Beta title", "Beta")),
            merged
        )
    }

    @Test
    fun unicodeLetterNamesAreBlanksButEmojiNamesStayLiteral() {
        val text = "{{主题}} {{Th\u00E8me}} {{TH\u00C8ME}} {{\uD83D\uDE00}}"
        assertEquals(listOf("主题", "Th\u00E8me"), PromptTemplate.variables(text))
        assertEquals(
            "猫 \u00E9t\u00E9 \u00E9t\u00E9 {{\uD83D\uDE00}}",
            PromptTemplate.fill(text, mapOf("主题" to "猫", "th\u00E8me" to "\u00E9t\u00E9", "\uD83D\uDE00" to "x"))
        )
        assertEquals("___ ___ ___ {{\uD83D\uDE00}}", PromptTemplate.blanked(text))
        assertEquals("主题", PromptTemplate.label("主题"))
        assertEquals("\u00C9lan vital", PromptTemplate.label("\u00E9lan_vital"))
    }

    @Test
    fun templateEmptyTextsAndEmptyValuesAreHandledPredictably() {
        assertTrue(PromptTemplate.variables("").isEmpty())
        assertEquals("", PromptTemplate.blanked(""))
        assertEquals("", PromptTemplate.blanked(" \n\t "))
        assertEquals("", PromptTemplate.fill("", mapOf("a" to "x")))
        assertEquals("Hi !", PromptTemplate.fill("Hi {{name}}!", mapOf("name" to "")))
        assertEquals("first", PromptTemplate.fill("{{Topic}}", linkedMapOf("Topic" to "first", "topic" to "second")))
    }

    @Test
    fun insertIntoDraftTreatsUnicodeSpacesAsBlankAndKeepsPromptVerbatim() {
        assertEquals("  Summarize:\n", PromptLibrary.insertIntoDraft("\u00A0\u3000\n", "  Summarize:\n"))
        assertEquals("notes\n\n  Summarize:\n", PromptLibrary.insertIntoDraft("notes\u00A0\u3000 \n", "  Summarize:\n"))
        assertEquals("notes\n\n", PromptLibrary.insertIntoDraft("notes", ""))
        assertEquals("", PromptLibrary.insertIntoDraft("", ""))
    }
}
