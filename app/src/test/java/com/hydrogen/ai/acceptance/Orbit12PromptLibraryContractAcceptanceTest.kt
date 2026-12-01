package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.PromptLibrary
import com.hydrogen.ai.model.PromptPackCodec
import com.hydrogen.ai.model.PromptPackCodec.SharedPrompt
import com.hydrogen.ai.model.PromptTemplate
import com.hydrogen.ai.model.SavedPrompt
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit12PromptLibraryContractAcceptanceTest {

    private fun rawPack(json: String): String =
        PromptPackCodec.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray(Charsets.UTF_8))

    private fun packError(text: String): String? = PromptPackCodec.decode(text).exceptionOrNull()?.message

    @Test
    fun addRemoveAndReAddWorkflowKeepsNewestFirstAndAllowsReuseOfRemovedText() {
        val first = PromptLibrary.add(emptyList(), "Draft a cover letter", id = "a")
        val second = PromptLibrary.add(first, "Summarize meeting notes", id = "b")
        assertEquals(listOf("b", "a"), second.map { it.id })
        assertEquals(listOf("Summarize meeting notes", "Draft a cover letter"), second.map { it.title })

        val removed = PromptLibrary.remove(second, "a")
        assertEquals(listOf("b"), removed.map { it.id })
        assertEquals(removed, PromptLibrary.remove(removed, "missing-id"))

        val readded = PromptLibrary.add(removed, "Draft a cover letter", id = "c")
        assertEquals(listOf("c", "b"), readded.map { it.id })
        assertEquals("Draft a cover letter", readded.first().text)
    }

    @Test
    fun addingToAFullLibraryDropsOnlyTheOldestPrompt() {
        val full = (1..PromptLibrary.MAX_PROMPTS).fold(emptyList<SavedPrompt>()) { list, i ->
            PromptLibrary.add(list, "Prompt $i", id = "id-$i")
        }
        assertEquals(PromptLibrary.MAX_PROMPTS, full.size)
        assertEquals("id-100", full.first().id)
        assertEquals("id-1", full.last().id)

        val after = PromptLibrary.add(full, "Prompt 101", id = "id-101")
        assertEquals(PromptLibrary.MAX_PROMPTS, after.size)
        assertEquals("id-101", after.first().id)
        assertEquals("id-2", after.last().id)
        assertFalse(after.any { it.id == "id-1" })
        assertEquals(full.dropLast(1), after.drop(1))
    }

    @Test
    fun addClipsLongTextAndTreatsDifferencesPastTheLimitAsDuplicates() {
        val long = "Header\n" + "y".repeat(9_000)
        val library = PromptLibrary.add(emptyList(), long, id = "long")
        val stored = library.single()
        assertEquals(PromptLibrary.MAX_TEXT_LENGTH, stored.text.length)
        assertEquals(long.take(PromptLibrary.MAX_TEXT_LENGTH), stored.text)
        assertEquals("Header", stored.title)

        assertSame(library, PromptLibrary.add(library, long, id = "again"))
        val differsOnlyPastLimit = "Header\n" + "y".repeat(PromptLibrary.MAX_TEXT_LENGTH - 7) + "DIFFERENT TAIL"
        assertSame(library, PromptLibrary.add(library, differsOnlyPastLimit, id = "tail"))
    }

    @Test
    fun titleForHonorsExactLengthBoundaryAndTrimsBeforeEllipsis() {
        assertEquals("a".repeat(40), PromptLibrary.titleFor("a".repeat(40)))
        assertEquals("a".repeat(39) + "…", PromptLibrary.titleFor("a".repeat(41)))
        assertEquals("a".repeat(38) + "…", PromptLibrary.titleFor("a".repeat(38) + " " + "b".repeat(10)))
        assertEquals("Hello world", PromptLibrary.titleFor("\t\n   Hello\t\tworld  \nsecond line"))
        assertNull(PromptLibrary.titleFor(" \n\t \n"))
    }

    @Test
    fun encodeProducesExactStableJsonThatRoundTrips() {
        val prompts = listOf(SavedPrompt("a", "Fix", "Line1\nSay \"hi\""))
        val encoded = PromptLibrary.encode(prompts)
        assertEquals("[{\"id\":\"a\",\"title\":\"Fix\",\"text\":\"Line1\\nSay \\\"hi\\\"\"}]", encoded)
        assertEquals(encoded, PromptLibrary.encode(prompts))

        val decoded = PromptLibrary.decode(encoded)
        assertEquals(prompts, decoded)
        assertEquals(encoded, PromptLibrary.encode(decoded!!))
    }

    @Test
    fun encodeCapsAtMaxPromptsKeepingLeadingOrder() {
        val many = (1..105).map { SavedPrompt("p$it", "T$it", "Body $it") }
        val decoded = PromptLibrary.decode(PromptLibrary.encode(many))
        assertEquals(many.take(PromptLibrary.MAX_PROMPTS), decoded)
    }

    @Test
    fun decodeReturnsNullForMalformedInputButAcceptsEmptyListAndUnknownKeys() {
        assertNull(PromptLibrary.decode(""))
        assertNull(PromptLibrary.decode("{"))
        assertNull(PromptLibrary.decode("not json"))
        assertNull(PromptLibrary.decode("{\"id\":\"a\",\"title\":\"t\",\"text\":\"x\"}"))
        assertNull(PromptLibrary.decode("[{\"id\":\"a\",\"title\":\"t\"}]"))

        assertEquals(emptyList<SavedPrompt>(), PromptLibrary.decode("[]"))
        assertEquals(
            listOf(SavedPrompt("a", "t", "x")),
            PromptLibrary.decode("[{\"id\":\"a\",\"title\":\"t\",\"text\":\"x\",\"pinned\":true}]")
        )
    }

    @Test
    fun reloadRepairsTitlesClipsTextAndKeepsUserRenamedTitles() {
        val stored = listOf(
            SavedPrompt("a", "   ", "\n  Plan   trip\nmore"),
            SavedPrompt("b", "Line one\nLine two", "body b"),
            SavedPrompt("c", "x".repeat(50), "body c"),
            SavedPrompt("d", "Renamed by user", "z".repeat(PromptLibrary.MAX_TEXT_LENGTH + 5))
        )
        val reloaded = PromptLibrary.decode(PromptLibrary.encode(stored))
        assertEquals(
            listOf(
                SavedPrompt("a", "Plan trip", "\n  Plan   trip\nmore"),
                SavedPrompt("b", "Line one", "body b"),
                SavedPrompt("c", "x".repeat(39) + "…", "body c"),
                SavedPrompt("d", "Renamed by user", "z".repeat(PromptLibrary.MAX_TEXT_LENGTH))
            ),
            reloaded
        )
        assertEquals(reloaded, PromptLibrary.decode(PromptLibrary.encode(reloaded!!)))
    }

    @Test
    fun insertingTwoStarterPromptsInSequenceBuildsTheExpectedDraft() {
        val summarize = PromptLibrary.starterPrompts.first { it.id == "starter-summarize" }
        val explain = PromptLibrary.starterPrompts.first { it.id == "starter-explain" }

        val afterFirst = PromptLibrary.insertIntoDraft("", summarize.text)
        assertEquals(summarize.text, afterFirst)

        val afterSecond = PromptLibrary.insertIntoDraft(afterFirst, explain.text)
        assertEquals(
            "Summarize the following in 5 concise bullet points:\n\n" +
                "Explain this simply, as if to a smart 12-year-old:\n\n",
            afterSecond
        )
    }

    @Test
    fun exampleTemplateIsAddedFilledPreviewedAndInsertedIntoDraft() {
        val library = PromptTemplate.withExamples(PromptLibrary.starterPrompts, "ex")
        assertEquals(
            listOf("ex-3", "ex-2", "ex-1", "ex-0") + PromptLibrary.starterPrompts.map { it.id },
            library.map { it.id }
        )

        val trip = library.first { it.id == "ex-3" }
        assertEquals(PromptTemplate.EXAMPLES[3], trip.text)
        assertEquals(PromptLibrary.titleFor(trip.text), trip.title)
        assertTrue(trip.title.length <= PromptLibrary.MAX_TITLE_LENGTH)
        assertEquals("Plan a ___-day trip to ___ on a ___ budget, day by day.", PromptTemplate.blanked(trip.text))

        val filled = PromptTemplate.fill(trip.text, mapOf("days" to "3", "place" to "Lisbon", "budget" to "modest"))
        assertEquals("Plan a 3-day trip to Lisbon on a modest budget, day by day.", filled)
        assertEquals(
            "Context: travelling in May\n\nPlan a 3-day trip to Lisbon on a modest budget, day by day.",
            PromptLibrary.insertIntoDraft("Context: travelling in May  \n", filled)
        )
        assertEquals(PromptTemplate.EXAMPLES[3], trip.text)
    }

    @Test
    fun sharedPackPastedInAMessageMergesNewPromptsAndSurvivesReload() {
        val sender = listOf(
            SavedPrompt("s1", "Summarize", "Summarize this"),
            SavedPrompt("s2", "Haiku", "Write a haiku about {{topic}}")
        )
        val code = PromptPackCodec.encode(PromptPackCodec.fromSaved(sender))
        assertEquals(code, PromptPackCodec.encode(PromptPackCodec.fromSaved(sender)))
        assertNotEquals(code, PromptPackCodec.encode(PromptPackCodec.fromSaved(sender.reversed())))

        val decoded = PromptPackCodec.decode("here you go: $code\nbye").getOrThrow()
        assertEquals(
            listOf(SharedPrompt("Summarize", "Summarize this"), SharedPrompt("Haiku", "Write a haiku about {{topic}}")),
            decoded
        )

        val recipient = listOf(SavedPrompt("r1", "Mine", "Summarize this"))
        val (merged, added) = PromptPackCodec.mergeInto(recipient, decoded, idPrefix = "pack")
        assertEquals(1, added)
        assertEquals(
            listOf(SavedPrompt("pack-1", "Haiku", "Write a haiku about {{topic}}"), recipient.single()),
            merged
        )
        assertEquals(merged, PromptLibrary.decode(PromptLibrary.encode(merged)))
        assertEquals(listOf("topic"), PromptTemplate.variables(merged.first().text))
    }

    @Test
    fun brokenOrInvalidPacksReportPlainMessagesInsteadOfPartialImports() {
        val code = PromptPackCodec.encode(listOf(SharedPrompt("Fix", "Fix my grammar and keep my tone")))
        val token = code.removePrefix(PromptPackCodec.PREFIX)
        val truncated = PromptPackCodec.PREFIX + token.take(token.length / 2)
        assertEquals("The prompt pack is damaged.", packError(truncated))

        assertEquals("This prompt pack is from a newer Orbit version.", packError("orbit-prompts:v2:abc"))

        val mixed = rawPack("{\"prompts\":[{\"title\":\"Ok\",\"text\":\"Fine\"},{\"title\":\"Empty\",\"text\":\"    \"}]}")
        val result = PromptPackCodec.decode(mixed)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        assertEquals("Every prompt in the pack needs text.", packError(mixed))
    }
}
