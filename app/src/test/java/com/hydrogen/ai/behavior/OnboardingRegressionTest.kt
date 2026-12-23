package com.hydrogen.ai.behavior

import com.hydrogen.ai.model.AboutOrbit
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationMarkdownExporter
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.StartGreeting
import com.hydrogen.ai.model.StartIdeas
import com.hydrogen.ai.model.WhatsNew
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingRegressionTest {

    private fun userMessage(id: String, content: String) = ChatMessage(
        id = id,
        correlationId = "c-$id",
        role = MessageRole.USER,
        content = content,
        createdAtEpochMs = 1L,
        modelId = "synthetic-model",
        status = MessageStatus.COMPLETED,
        attachments = emptyList()
    )

    private fun chat(title: String, messages: List<ChatMessage>) = Conversation(
        id = "synthetic-chat",
        title = title,
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 2L,
        modelId = "synthetic-model",
        messages = messages
    )

    @Test
    fun aFirstNameKeepsItsInnerSpaceAndPunctuation() {
        assertEquals("Good morning, Mary Ann", StartGreeting.greeting(9, " Mary Ann "))
        assertEquals("Good evening, O'Neil-Smith", StartGreeting.greeting(20, "O'Neil-Smith"))
    }

    @Test
    fun aFirstNameWithMarkdownInAGreetingTitleIsEscapedInTheExport() {
        val title = StartGreeting.greeting(9, "*Sam*_[x]")
        assertEquals("Good morning, *Sam*_[x]", title)

        val md = ConversationMarkdownExporter.export(chat(title, listOf(userMessage("1", "Hello"))))

        assertTrue(md, md.startsWith("# Good morning, \\*Sam\\*\\_\\[x\\]\n"))
    }

    @Test
    fun aMultiLineFirstNameInAGreetingTitleCannotStartANewHeading() {
        val title = StartGreeting.greeting(14, "Sam\n# Lee")
        assertEquals("Good afternoon, Sam\n# Lee", title)

        val md = ConversationMarkdownExporter.export(chat(title, listOf(userMessage("1", "Hello"))))

        assertTrue(md, md.startsWith("# Good afternoon, Sam \\# Lee\n"))
        assertFalse(md, Regex("^#+ Lee", RegexOption.MULTILINE).containsMatchIn(md))
    }

    @Test
    fun anIdeaSentWithoutFinishingTheSentenceExportsAsItsTrimmedDraft() {
        for (idea in StartIdeas.ALL) {
            val sent = userMessage(idea.id, idea.draft)
            val expected = idea.draft.trim()

            assertEquals(idea.id, expected, ConversationMarkdownExporter.messageText(sent))
            val md = ConversationMarkdownExporter.export(chat(idea.title, listOf(sent)))
            assertTrue(idea.id, md.contains("## You\n\n$expected\n"))
            assertTrue(idea.id, md.endsWith("$expected\n"))
        }
    }

    @Test
    fun consecutiveNewChatSeedsDoNotAllOpenWithTheSameIdea() {
        val seeds = 0L until 64L
        seeds.forEach { seed -> assertEquals("seed $seed", StartIdeas.pick(seed, 3), StartIdeas.pick(seed)) }
        val openers = seeds.map { StartIdeas.pick(it, 1).single().id }.toSet()
        assertTrue(openers.toString(), openers.size > 1)
    }

    @Test
    fun eachCreditedModuleBelongsToExactlyOneLibrary() {
        val modules = AboutOrbit.LIBRARIES.flatMap { it.modules }
        assertEquals(modules.toString(), modules.size, modules.toSet().size)
        val names = AboutOrbit.LIBRARIES.map { it.name }
        assertEquals(names.toString(), names.size, names.toSet().size)
        AboutOrbit.LIBRARIES.forEach { library ->
            assertTrue(library.name, library.by.isNotBlank())
            library.modules.forEach { assertTrue(it, it.isNotBlank() && it == it.trim()) }
        }
    }

    @Test
    fun aNegativeLastSeenVersionIsTreatedLikeNoVersionRecorded() {
        assertFalse(WhatsNew.shouldShow(lastSeenVersion = -1, currentVersion = 2, hadSavedData = false))
        assertTrue(WhatsNew.shouldShow(lastSeenVersion = -1, currentVersion = 2, hadSavedData = true))
    }
}
