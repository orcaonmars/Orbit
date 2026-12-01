package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.Personas
import com.hydrogen.ai.model.PromptLibrary
import com.hydrogen.ai.model.PromptPackCodec
import com.hydrogen.ai.model.PromptPackCodec.SharedPrompt
import com.hydrogen.ai.model.PromptTemplate
import com.hydrogen.ai.model.SavedPrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit12PromptLibraryWorkflowAcceptanceTest {

    /** Paste flow used by the acceptance cases: merged library plus the message the user would see, if any. */
    private fun importPasted(
        library: List<SavedPrompt>,
        pasted: String,
        idPrefix: String
    ): Pair<List<SavedPrompt>, String?> =
        PromptPackCodec.decode(pasted).fold(
            onSuccess = { PromptPackCodec.mergeInto(library, it, idPrefix).first to null },
            onFailure = { library to it.message }
        )

    @Test
    fun personaStarterCompletedInComposerIsSavedWithClippedTitleAndFoundBySearch() {
        val quiz = Personas.byId("tutor")!!.starters.first { it.title == "Quiz me" }
        val draft = PromptLibrary.insertIntoDraft("", quiz.prompt)
        assertEquals(quiz.prompt, draft)

        val typed = draft + "photosynthesis"
        val saved = PromptLibrary.add(PromptLibrary.starterPrompts, typed, id = "user-1")

        assertEquals(PromptLibrary.starterPrompts.size + 1, saved.size)
        assertEquals(
            SavedPrompt("user-1", "Quiz me with 5 questions, one at a time…", typed),
            saved.first()
        )
        assertEquals(listOf(saved.first()), PromptLibrary.search(saved, "PHOTOSYNTHESIS"))
        assertSame(saved, PromptLibrary.add(saved, "$typed  \n", id = "user-2"))
        assertEquals(saved, PromptLibrary.decode(PromptLibrary.encode(saved)))
    }

    @Test
    fun exampleTemplatesSharedAsPackAreMergedAndFilledByRecipient() {
        val senderLibrary = PromptTemplate.withExamples(emptyList(), "ex")
        val code = PromptPackCodec.encode(PromptPackCodec.fromSaved(senderLibrary))
        val decoded = PromptPackCodec.decode("Templates for you: $code").getOrThrow()
        assertEquals(PromptPackCodec.fromSaved(senderLibrary), decoded)

        val recipient = listOf(SavedPrompt("mine", "Mine", "My own prompt"))
        val (merged, added) = PromptPackCodec.mergeInto(recipient, decoded, idPrefix = "rcv")

        assertEquals(PromptTemplate.EXAMPLES.size, added)
        assertEquals(listOf("rcv-0", "rcv-1", "rcv-2", "rcv-3", "mine"), merged.map { it.id })
        assertEquals(
            senderLibrary.map { it.title to it.text },
            merged.take(PromptTemplate.EXAMPLES.size).map { it.title to it.text }
        )

        val trip = merged.first { it.id == "rcv-0" }
        assertEquals(listOf("days", "place", "budget"), PromptTemplate.variables(trip.text))
        val filled = PromptTemplate.fill(
            trip.text,
            mapOf("days" to "3", "place" to "Lisbon", "budget" to "modest")
        )
        assertEquals("Plan a 3-day trip to Lisbon on a modest budget, day by day.", filled)
        assertEquals(
            "Thinking about spring.\n\nPlan a 3-day trip to Lisbon on a modest budget, day by day.",
            PromptLibrary.insertIntoDraft("Thinking about spring.", filled)
        )
    }

    @Test
    fun sharingStarterPromptsBackIntoTheSameLibraryAddsNothingAndReencodesIdentically() {
        val code = PromptPackCodec.encode(PromptPackCodec.fromSaved(PromptLibrary.starterPrompts))
        val decoded = PromptPackCodec.decode(code).getOrThrow()

        assertEquals(
            PromptLibrary.starterPrompts.map { SharedPrompt(it.title, it.text.trim()) },
            decoded
        )
        assertEquals(code, PromptPackCodec.encode(decoded))

        val (merged, added) = PromptPackCodec.mergeInto(PromptLibrary.starterPrompts, decoded, idPrefix = "imp")
        assertEquals(0, added)
        assertEquals(PromptLibrary.starterPrompts, merged)
    }

    @Test
    fun truncatedOrFutureVersionPacksShowMessagesAndLeaveTheLibraryUntouched() {
        val code = PromptPackCodec.encode(PromptPackCodec.fromSaved(PromptLibrary.starterPrompts.take(2)))
        val library = listOf(SavedPrompt("mine", "Mine", "My own prompt"))

        val (afterTruncated, truncatedMessage) = importPasted(library, code.dropLast(4), "imp-a")
        assertEquals("The prompt pack is damaged.", truncatedMessage)
        assertSame(library, afterTruncated)

        val future = code.replace(PromptPackCodec.PREFIX, "orbit-prompts:v2:")
        val (afterFuture, futureMessage) = importPasted(library, future, "imp-b")
        assertEquals("This prompt pack is from a newer Orbit version.", futureMessage)
        assertSame(library, afterFuture)

        val (afterIntact, intactMessage) = importPasted(library, "here: $code", "imp-c")
        assertNull(intactMessage)
        assertEquals(listOf("imp-c-0", "imp-c-1", "mine"), afterIntact.map { it.id })
    }

    @Test
    fun importIntoNearlyFullLibraryThenLocalAddKeepsTheHundredPromptCap() {
        val existing = (1..98).map { SavedPrompt("old-$it", "Old $it", "Old body $it") }
        val code = PromptPackCodec.encode(
            listOf(
                SharedPrompt("Trip", "Plan a trip"),
                SharedPrompt("Email", "Write an email"),
                SharedPrompt("Code", "Review code")
            )
        )
        val decoded = PromptPackCodec.decode(code).getOrThrow()

        val (merged, added) = PromptPackCodec.mergeInto(existing, decoded, idPrefix = "imp")
        assertEquals(2, added)
        assertEquals(PromptLibrary.MAX_PROMPTS, merged.size)
        assertEquals(listOf("imp-0", "imp-1"), merged.take(2).map { it.id })
        assertEquals(existing, merged.drop(2))

        val afterAdd = PromptLibrary.add(merged, "Plan a picnic", id = "local-1")
        assertEquals(PromptLibrary.MAX_PROMPTS, afterAdd.size)
        assertEquals("local-1", afterAdd.first().id)
        assertEquals(merged.take(PromptLibrary.MAX_PROMPTS - 1), afterAdd.drop(1))
        assertEquals("old-97", afterAdd.last().id)
        assertEquals(afterAdd, PromptLibrary.decode(PromptLibrary.encode(afterAdd)))

        val (unchanged, addedWhenFull) = PromptPackCodec.mergeInto(afterAdd, decoded, idPrefix = "imp2")
        assertEquals(0, addedWhenFull)
        assertEquals(afterAdd, unchanged)
    }

    @Test
    fun untitledTemplateInPackGetsFirstLineTitleAndFillsIntoExistingDraft() {
        val code = PromptPackCodec.encode(
            listOf(
                SharedPrompt("Empty", " \u0007 "),
                SharedPrompt("", "  Explain {{topic}} to {{audience}}\nUse one example.  ")
            )
        )
        val decoded = PromptPackCodec.decode(code).getOrThrow()
        val body = "Explain {{topic}} to {{audience}}\nUse one example."
        assertEquals(listOf(SharedPrompt("Explain {{topic}} to {{audience}}", body)), decoded)

        val (library, added) = PromptPackCodec.mergeInto(emptyList(), decoded, idPrefix = "pack")
        assertEquals(1, added)
        assertEquals(listOf(SavedPrompt("pack-0", "Explain {{topic}} to {{audience}}", body)), library)

        val prompt = library.single()
        assertEquals("Explain ___ to ___ Use one example.", PromptTemplate.blanked(prompt.text))
        assertEquals(
            listOf("Topic", "Audience"),
            PromptTemplate.variables(prompt.text).map { PromptTemplate.label(it) }
        )
        val filled = PromptTemplate.fill(prompt.text, mapOf("Topic" to "tides", "AUDIENCE" to "kids"))
        assertEquals("Explain tides to kids\nUse one example.", filled)
        assertEquals(
            "Notes:\n\nExplain tides to kids\nUse one example.",
            PromptLibrary.insertIntoDraft("Notes:\n  ", filled)
        )
        assertEquals(body, prompt.text)
    }

    @Test
    fun longLibraryPromptIsClippedToPackLimitWhenSharedAndKeepsItsTitle() {
        val long = "Step ".repeat(1000)
        val library = PromptLibrary.add(emptyList(), long, id = "long")
        val title = "Step Step Step Step Step Step Step Step…"
        assertEquals(listOf(SavedPrompt("long", title, long)), library)

        val code = PromptPackCodec.encode(PromptPackCodec.fromSaved(library))
        assertTrue(code.none { it.isWhitespace() })
        assertTrue(code.length <= PromptPackCodec.MAX_TOKEN)

        val shared = PromptPackCodec.decode(code).getOrThrow().single()
        val clippedBody = "Step ".repeat(800).trimEnd()
        assertEquals(SharedPrompt(title, clippedBody), shared)

        val (received, added) = PromptPackCodec.mergeInto(emptyList(), listOf(shared), idPrefix = "rx")
        assertEquals(1, added)
        assertEquals(listOf(SavedPrompt("rx-0", title, clippedBody)), received)
    }

    @Test
    fun personaStartersHaveNoBlanksAndStayVerbatimWhenSavedAndInserted() {
        Personas.all.flatMap { it.starters }.forEach { starter ->
            assertTrue(starter.prompt, PromptTemplate.variables(starter.prompt).isEmpty())
            assertEquals(starter.prompt, PromptTemplate.fill(starter.prompt, mapOf("topic" to "tides")))
            assertEquals(
                "Context: my notes\n\n" + starter.prompt,
                PromptLibrary.insertIntoDraft("Context: my notes\n", starter.prompt)
            )
        }

        val coder = Personas.byId("coder")!!
        val library = coder.starters.foldIndexed(emptyList<SavedPrompt>()) { index, list, starter ->
            PromptLibrary.add(list, starter.prompt, id = "coder-$index")
        }
        assertEquals(listOf("coder-3", "coder-2", "coder-1", "coder-0"), library.map { it.id })
        assertEquals(coder.starters.map { it.prompt }.reversed(), library.map { it.text })
        assertEquals(library, PromptLibrary.decode(PromptLibrary.encode(library)))
    }
}
