package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.PromptLibrary
import com.hydrogen.ai.model.PromptPackCodec
import com.hydrogen.ai.model.PromptPackCodec.SharedPrompt
import com.hydrogen.ai.model.PromptTemplate
import com.hydrogen.ai.model.SavedPrompt
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit12PromptLibraryRegressionAcceptanceTest {

    private fun rawCode(json: String): String =
        PromptPackCodec.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray(Charsets.UTF_8))

    private fun errorOf(text: String): String =
        PromptPackCodec.decode(text).exceptionOrNull()?.message ?: "no error"

    @Test
    fun reloadWithDuplicateAndIdlessEntriesKeepsFirstCopyAndFillsAllHundredSlots() {
        val entries = buildList {
            add("""{"id":"","title":"Orphan","text":"No id here"}""")
            add("""{"id":"p0","title":"First copy","text":"Original body"}""")
            add("""{"id":"p0","title":"Second copy","text":"Overwritten body"}""")
            (1..100).forEach { add("""{"id":"p$it","title":"Prompt $it","text":"Body $it"}""") }
        }
        val decoded = PromptLibrary.decode("[" + entries.joinToString(",") + "]")!!

        assertEquals((0..99).map { "p$it" }, decoded.map { it.id })
        assertEquals(SavedPrompt("p0", "First copy", "Original body"), decoded.first())
        assertEquals(SavedPrompt("p99", "Prompt 99", "Body 99"), decoded.last())

        val afterRemove = PromptLibrary.remove(decoded, "p0")
        assertEquals(99, afterRemove.size)
        assertEquals("p1", afterRemove.first().id)
        assertEquals(decoded, PromptLibrary.decode(PromptLibrary.encode(decoded)))
    }

    @Test
    fun sharingLibraryWithControlCharacterNearCopyStillSendsAllTwentyPrompts() {
        val library = (1..20).map { SavedPrompt("s$it", "P$it", "Prompt number $it") }
        val nearCopy = SavedPrompt("s1-copy", "  P1\u0007 ", "\r\n Prompt number 1 \t")
        val withCopy = listOf(library[0], nearCopy) + library.drop(1)
        assertEquals(21, withCopy.size)

        val shared = PromptPackCodec.decode(PromptPackCodec.encode(PromptPackCodec.fromSaved(withCopy))).getOrThrow()
        assertEquals(PromptPackCodec.fromSaved(library), shared)

        val (merged, added) = PromptPackCodec.mergeInto(emptyList(), shared, idPrefix = "imp")
        assertEquals(20, added)
        assertEquals((0..19).map { "imp-$it" }, merged.map { it.id })
        assertEquals(library.map { it.title to it.text }, merged.map { it.title to it.text })
    }

    @Test
    fun tabAndNewlinePlaceholderSurvivesSharingAndOnlyTheTrimmedNameIsFilled() {
        val text = "Explain {{\ttopic\n}} in {{target\tlanguage}}"
        val saved = PromptLibrary.add(PromptLibrary.starterPrompts, text, id = "t1")
        val prompt = saved.first()
        assertEquals("Explain {{ topic", prompt.title)
        assertEquals(text, prompt.text)

        val shared = PromptPackCodec.decode(PromptPackCodec.encode(PromptPackCodec.fromSaved(listOf(prompt)))).getOrThrow()
        assertEquals(listOf(SharedPrompt("Explain {{ topic", text)), shared)

        val (recipient, added) = PromptPackCodec.mergeInto(emptyList(), shared, idPrefix = "r")
        assertEquals(1, added)
        val received = recipient.single().text
        assertEquals(text, received)

        assertEquals(listOf("topic"), PromptTemplate.variables(received))
        val filled = PromptTemplate.fill(received, mapOf("topic" to "tides", "target language" to "French"))
        assertEquals("Explain tides in {{target\tlanguage}}", filled)
        assertEquals("Explain ___ in {{target language}}", PromptTemplate.blanked(received))
        assertEquals("Notes:\n\nExplain tides in {{target\tlanguage}}", PromptLibrary.insertIntoDraft("Notes:", filled))
    }

    @Test
    fun packWithCarriageReturnsAndControlCharsIsMeasuredAfterCleaning() {
        val title = "T".repeat(PromptPackCodec.MAX_TITLE) + "\\u0007"
        val okText = "x".repeat(PromptPackCodec.MAX_TEXT - 2) + "\\r\\ny"
        val accepted = PromptPackCodec.decode(
            rawCode("{\"prompts\":[{\"title\":\"" + title + "\",\"text\":\"" + okText + "\"}]}")
        ).getOrThrow()
        val expectedText = "x".repeat(PromptPackCodec.MAX_TEXT - 2) + "\ny"
        assertEquals(listOf(SharedPrompt("T".repeat(PromptPackCodec.MAX_TITLE), expectedText)), accepted)
        assertEquals(PromptPackCodec.MAX_TEXT, accepted.single().text.length)

        val longText = "x".repeat(PromptPackCodec.MAX_TEXT - 1) + "\\r\\ny"
        assertEquals(
            "Prompt texts must be 4000 characters or fewer.",
            errorOf(rawCode("{\"prompts\":[{\"title\":\"t\",\"text\":\"" + longText + "\"}]}"))
        )
        val longTitle = "T".repeat(PromptPackCodec.MAX_TITLE + 1) + "\\u0007"
        assertEquals(
            "Prompt titles must be 60 characters or fewer.",
            errorOf(rawCode("{\"prompts\":[{\"title\":\"" + longTitle + "\",\"text\":\"ok\"}]}"))
        )

        val (merged, added) = PromptPackCodec.mergeInto(PromptLibrary.starterPrompts, accepted, idPrefix = "imp")
        assertEquals(1, added)
        assertEquals(SavedPrompt("imp-0", "T".repeat(PromptLibrary.MAX_TITLE_LENGTH - 1) + "…", expectedText), merged.first())
        assertEquals(PromptLibrary.starterPrompts, merged.drop(1))
    }

    @Test
    fun messyPromptsEncodeToCanonicalPackThatReencodesByteForByte() {
        val messy = listOf(
            SharedPrompt("  ", "\r\n  Draft a reply\t\nthanks  "),
            SharedPrompt("Notes\u0007", "Take notes"),
            SharedPrompt("Empty", " \u0007 ")
        )
        val code = PromptPackCodec.encode(messy)
        val expectedJson =
            """{"prompts":[{"title":"Draft a reply","text":"Draft a reply\t\nthanks"},{"title":"Notes","text":"Take notes"}]}"""
        assertEquals(rawCode(expectedJson), code)
        assertEquals(code, PromptPackCodec.encode(messy))

        val decoded = PromptPackCodec.decode(code).getOrThrow()
        assertEquals(
            listOf(SharedPrompt("Draft a reply", "Draft a reply\t\nthanks"), SharedPrompt("Notes", "Take notes")),
            decoded
        )
        assertEquals(code, PromptPackCodec.encode(decoded))
    }

    @Test
    fun decodeCollapsesEntriesThatMatchOnlyAfterCleaningAndAutoTitle() {
        val json = "{\"prompts\":[" +
            "{\"title\":\"\",\"text\":\"Hello world\"}," +
            "{\"title\":\"Hello\\u0007 world\",\"text\":\"Hello world\\r\"}," +
            "{\"title\":\"Other\",\"text\":\"Other text\"}]}"
        val decoded = PromptPackCodec.decode(rawCode(json)).getOrThrow()
        assertEquals(listOf(SharedPrompt("Hello world", "Hello world"), SharedPrompt("Other", "Other text")), decoded)

        val mine = SavedPrompt("mine", "Other", "  Other text ")
        val (merged, added) = PromptPackCodec.mergeInto(listOf(mine), decoded, idPrefix = "imp")
        assertEquals(1, added)
        assertEquals(listOf(SavedPrompt("imp-0", "Hello world", "Hello world"), mine), merged)
    }

    @Test
    fun rawPackOverTwentyEntriesIsRefusedEvenWhenDuplicatesWouldCollapse() {
        val prompts = (1..20).map { SharedPrompt("P$it", "Prompt number $it") }
        val withDuplicate = prompts + prompts.first()
        val items = withDuplicate.joinToString(",") { "{\"title\":\"${it.title}\",\"text\":\"${it.text}\"}" }
        assertEquals("A prompt pack can hold at most 20 prompts.", errorOf(rawCode("{\"prompts\":[$items]}")))

        val reencoded = PromptPackCodec.decode(PromptPackCodec.encode(withDuplicate)).getOrThrow()
        assertEquals(prompts, reencoded)
    }

    @Test
    fun mergeIntoWalksIdSuffixesPastEveryTakenIdAndSurvivesReload() {
        val existing = listOf(
            SavedPrompt("imp-1", "Old A", "a body"),
            SavedPrompt("imp-1-1", "Old B", "b body"),
            SavedPrompt("imp-0", "Old C", "c body")
        )
        val imported = listOf(SharedPrompt("Dup", " a body "), SharedPrompt("New", "new body"))
        val (merged, added) = PromptPackCodec.mergeInto(existing, imported, idPrefix = "imp")

        assertEquals(1, added)
        assertEquals(listOf(SavedPrompt("imp-1-2", "New", "new body")) + existing, merged)
        assertEquals(merged.size, merged.map { it.id }.toSet().size)
        assertEquals(merged, PromptLibrary.decode(PromptLibrary.encode(merged)))
        assertEquals(existing, PromptLibrary.remove(merged, "imp-1-2"))
    }

    @Test
    fun savingADuplicateOfTheOldestPromptIntoAFullLibraryKeepsItInPlace() {
        val full = (1..PromptLibrary.MAX_PROMPTS).map { SavedPrompt("f$it", "Prompt $it", "Body number $it") }
        assertSame(full, PromptLibrary.add(full, "  Body number 100\n", id = "new"))
        assertSame(full, PromptLibrary.add(full, "Body number 100", id = "new"))
        assertEquals("f100", full.last().id)

        val (merged, added) = PromptPackCodec.mergeInto(full, listOf(SharedPrompt("Fresh", "Fresh body")), idPrefix = "imp")
        assertEquals(0, added)
        assertEquals(full, merged)
        assertTrue(merged.none { it.text == "Fresh body" })
    }
}
