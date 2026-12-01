package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompareModelsPolicyTest {
    private fun msg(
        id: String,
        role: MessageRole,
        model: String = "gemma",
        status: MessageStatus = MessageStatus.COMPLETED,
        comparison: Boolean = false
    ) = ChatMessage(
        id = id, correlationId = id, role = role, content = id, createdAtEpochMs = 0,
        modelId = model, status = status, comparison = comparison
    )

    private val chat = listOf(
        msg("q1", MessageRole.USER),
        msg("a1", MessageRole.ASSISTANT),
        msg("a1b", MessageRole.ASSISTANT, model = "qwen", comparison = true),
        msg("q2", MessageRole.USER),
        msg("a2", MessageRole.ASSISTANT)
    )

    @Test
    fun latestCompletedAnswerCanBeCompared() {
        assertTrue(CompareModelsPolicy.canCompare(chat))
        assertFalse(CompareModelsPolicy.canCompare(chat.dropLast(1)))
        assertFalse(CompareModelsPolicy.canCompare(emptyList()))
        assertFalse(CompareModelsPolicy.canCompare(chat.dropLast(1) + msg("a2", MessageRole.ASSISTANT, status = MessageStatus.STREAMING)))
    }

    @Test
    fun toolCallsAndFullTurnsAreNotCompared() {
        val tool = msg("a2", MessageRole.ASSISTANT).copy(
            turnMetadata = GeminiTurnMetadata(toolCalls = listOf(ToolCallRecord(id = "t", name = "list_directory")))
        )
        assertFalse(CompareModelsPolicy.canCompare(chat.dropLast(1) + tool))
        val full = chat + (1 until CompareModelsPolicy.MAX_ANSWERS).map {
            msg("c$it", MessageRole.ASSISTANT, model = "m$it", comparison = true)
        }
        assertFalse(CompareModelsPolicy.canCompare(full))
        assertTrue(CompareModelsPolicy.canCompare(full.dropLast(1)))
    }

    @Test
    fun comparedAnswersAreNeverSentAsContext() {
        assertEquals(listOf("q1", "a1", "q2"), CompareModelsPolicy.promptHistory(chat).map { it.id })
        assertEquals(listOf("q1", "a1", "q2", "a2"), CompareModelsPolicy.context(chat).map { it.id })
    }

    @Test
    fun choicesSkipModelsThatAlreadyAnswered() {
        val answered = CompareModelsPolicy.answeredModels(chat + msg("a2b", MessageRole.ASSISTANT, model = "qwen", comparison = true))
        assertEquals(setOf("gemma", "qwen"), answered)
        assertEquals(
            listOf("llama"),
            CompareModelsPolicy.choices(listOf("gemma", " llama ", "", "qwen", "llama", "text-embedding-nomic-embed-text-v1.5"), answered)
        )
    }

    @Test
    fun modelLabelsMarkEveryAnswerOfAComparedQuestion() {
        assertTrue(CompareModelsPolicy.showsModelLabel(chat, 1))
        assertTrue(CompareModelsPolicy.showsModelLabel(chat, 2))
        assertFalse(CompareModelsPolicy.showsModelLabel(chat, 0))
        assertFalse(CompareModelsPolicy.showsModelLabel(chat, 4))
    }

    @Test
    fun nonAssistantComparisonDoesNotLabelThePreviousAnswer() {
        for (role in listOf(MessageRole.USER, MessageRole.SYSTEM)) {
            val messages = listOf(
                msg("q", MessageRole.USER),
                msg("a", MessageRole.ASSISTANT),
                msg("next", role, comparison = true)
            )
            assertFalse(CompareModelsPolicy.showsModelLabel(messages, 1))
            assertFalse(CompareModelsPolicy.showsModelLabel(messages, 2))
        }
    }

    @Test
    fun staleSelectionIsNeverAskedAfterTheListChanges() {
        val answered = setOf("gemma")
        val before = CompareModelsPolicy.choices(listOf("gemma", "llama", "qwen"), answered)
        assertEquals("llama", CompareModelsPolicy.resolvePick("llama", "", before, answered))

        // The list reloads (or is swapped for another server's / empty while loading): the "llama" row is gone,
        // so the hidden selection must not stay askable.
        val reloaded = CompareModelsPolicy.choices(listOf("gemma", "qwen"), answered)
        assertNull(CompareModelsPolicy.resolvePick("llama", "", reloaded, answered))
        assertNull(CompareModelsPolicy.resolvePick("llama", "", emptyList(), answered))
        assertNull(CompareModelsPolicy.resolvePick("", "", before, answered))

        // Typing a name still works (explicitly chosen by the user) unless that model already answered.
        assertEquals("mistral", CompareModelsPolicy.resolvePick("llama", " mistral ", reloaded, answered))
        assertNull(CompareModelsPolicy.resolvePick("llama", " gemma ", before, answered))
    }

    @Test
    fun selectedModelAlreadyAnsweredUnderAnotherSpellingIsRejected() {
        val oldChoices = CompareModelsPolicy.choices(listOf("llama3", "mistral"), emptySet())
        assertNull(
            CompareModelsPolicy.resolvePick("llama3", "", oldChoices, setOf("LLAMA3:latest"))
        )
        assertEquals("mistral", CompareModelsPolicy.resolvePick("mistral", "", oldChoices, setOf("LLAMA3:latest")))
        assertNull(CompareModelsPolicy.resolvePick("removed", "", listOf("llama3"), emptySet()))
        assertEquals("mistral", CompareModelsPolicy.resolvePick("llama3", " mistral ", oldChoices, setOf("LLAMA3:latest")))
    }

    @Test
    fun caseAndLatestTagNameTheSameModel() {
        assertTrue(CompareModelsPolicy.sameModel("llama3", "llama3:latest"))
        assertTrue(CompareModelsPolicy.sameModel(" Qwen2.5-7B ", "qwen2.5-7b:LATEST"))
        assertFalse(CompareModelsPolicy.sameModel("llama3:8b", "llama3:70b"))
        assertFalse(CompareModelsPolicy.sameModel("llama3", "llama3.1"))

        val answered = setOf("llama3", "Qwen2.5-7B")
        assertEquals(
            listOf("mistral:7b"),
            CompareModelsPolicy.choices(
                listOf("llama3:latest", "LLAMA3", "qwen2.5-7b", "qwen2.5-7b:latest", "mistral:7b"),
                answered
            )
        )
    }

    @Test
    fun listedDuplicatesKeepServerOrderAndFirstSpelling() {
        assertEquals(
            listOf("Qwen2.5-7B", "llama3:latest", "gemma2"),
            CompareModelsPolicy.choices(
                listOf("Qwen2.5-7B", "qwen2.5-7b:latest", "llama3:latest", "llama3", "gemma2", " GEMMA2 "),
                emptySet()
            )
        )
    }

    @Test
    fun onlyEmbeddingTokensHideAModel() {
        val listed = listOf(
            "nomic-embed-text", "text-embedding-3-small", "openai/embeddings:latest",
            "mxbai_embed.v1", "embed", "embedded-coder", "myembed-7b", "llama3"
        )
        assertEquals(listOf("embedded-coder", "myembed-7b", "llama3"), CompareModelsPolicy.choices(listed, emptySet()))
    }

    @Test
    fun typedNameThatAlreadyAnsweredUnderAnotherSpellingIsNotAsked() {
        val answered = setOf("llama3")
        assertNull(CompareModelsPolicy.resolvePick("", "LLAMA3:latest", emptyList(), answered))
        assertEquals("llama3:8b", CompareModelsPolicy.resolvePick("", "llama3:8b", emptyList(), answered))
    }

    @Test
    fun whitespaceOnlyTypedNameFallsBackToTheSelection() {
        val answered = setOf("gemma")
        val listed = CompareModelsPolicy.choices(listOf("gemma", "llama", "qwen"), answered)
        // A typed field holding only spaces is no name: the radio selection is asked, never a blank model.
        assertEquals("llama", CompareModelsPolicy.resolvePick("llama", "   ", listed, answered))
        assertEquals("llama", CompareModelsPolicy.resolvePick(" llama ", "\t", listed, answered))
        // With no usable selection either, nothing is asked.
        assertNull(CompareModelsPolicy.resolvePick("", "  ", listed, answered))
        assertNull(CompareModelsPolicy.resolvePick("removed", "  ", listed, answered))
    }
}
