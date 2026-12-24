package com.hydrogen.ai.mcp

import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ToolCallRecord
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.ChatDispatchResult.Failure
import com.hydrogen.ai.network.ChatDispatchResult.Success
import com.hydrogen.ai.network.StreamDelta
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolLoopTest {
    private class Vault : McpVault {
        var text: String? = null
        override fun read() = text
        override fun write(text: String) { this.text = text }
        override fun clear() { text = null }
    }

    private val fake = FakeMcpServer()
    private val servers = McpServers(Vault(), McpOAuth("test:/back"), McpLimits(2_000, 5_000, 1_500), CoroutineScope(Dispatchers.Default))
    private val requests = mutableListOf<ChatDispatchRequest>()
    private val asked = mutableListOf<ToolAsk>()
    private val steps = mutableListOf<Success>()
    private val deltas = mutableListOf<StreamDelta>()
    private var permit = ToolPermit.ONCE
    private var saves = true
    @After fun close() = fake.close()

    private fun wants(vararg calls: Pair<String, String>, text: String = "") = Success(text, "m",
        GeminiTurnMetadata(toolCalls = calls.map { ToolCallRecord("same-id", it.first, it.second) }, finishReason = "tool_calls"))

    private fun run(vararg replies: ChatDispatchResult, askAll: Boolean = false, room: () -> Boolean = { true }, without: MutableSet<String> = mutableSetOf(),
        request: ChatDispatchRequest = ChatDispatchRequest("c", "m", emptyList(), emptyList())) = runBlocking {
        val left = replies.toMutableList()
        ToolLoop(servers, { asked += it; permit }, { saves }, { steps += it }, room, askAll, without)
            .run(request, "service|m", { deltas += it }) { next, _ -> requests += next; if (left.size > 1) left.removeAt(0) else left.single() }
    }

    private fun add(choice: ToolChoice = ToolChoice.ASK) = runBlocking {
        servers.add(fake.url, "Notes", "")
        servers.setChoice(servers.state.value.servers.last().id, "echo", choice)
    }
    private fun answers(request: ChatDispatchRequest = requests.last()) = request.toolRounds.flatMap { it.answers }

    @Test fun withoutToolsTheRequestIsUnchanged() {
        val request = ChatDispatchRequest("c", "m", emptyList(), emptyList())
        run(Success("Hi", "m"), request = request)
        assertTrue(requests.single() === request)
        add(ToolChoice.DENY)
        run(Success("Hi", "m"), request = request)
        assertTrue(requests.last() === request)
    }

    @Test fun asksRunsOnceAndContinues() {
        add()
        val result = run(wants("echo" to """{"say":"hi"}""", text = "Let me look."), Success("It says done.", "m")) as Success
        assertEquals("Notes" to "echo", asked.single().let { it.server to it.tool })
        assertEquals("""{"say":"hi"}""", asked.single().arguments.toString())
        assertEquals(1, fake.calls().size)
        assertEquals("done", answers().single().text)
        assertEquals("same-id", requests.last().toolRounds.single().calls.single().id)
        assertEquals("Let me look.\n\nIt says done.", result.assistantText)
        val record = result.turnMetadata!!.toolCalls.single()
        assertTrue(record.executed && record.answered)
        assertEquals("Notes", record.server)
        // The step that asked for the tool was paid for too, and its text shows even when nothing streams.
        assertTrue(steps.single().turnMetadata!!.toolCalls.isEmpty())
        assertEquals("Let me look.", deltas.first().textDelta)
        assertTrue(deltas.first { it.toolCalls.isNotEmpty() }.toolCalls.single().executed)
    }

    @Test fun aVisualIsShownWithoutAQuestionAndAMistakeGoesBackToTheModel() {
        add()
        val result = run(wants("render_visualization" to """{"title":"a"}""", "render_visualization" to """{"title":"a","html":"x"}"""),
            wants("render_visualization" to "{\"a\":"), Success("Try it.", "m")) as Success
        assertTrue(asked.isEmpty() && fake.calls().isEmpty())
        assertEquals("render_visualization", requests.first().tools.last().name)
        assertEquals(listOf(true, false, true), answers().map { it.failed })
        assertEquals("Send the visual as text in html. Nothing was shown.", answers().first().text)
        assertEquals("The arguments were not a JSON object. Nothing was shown.", answers().last().text)
        assertEquals(listOf(false, true, false), result.turnMetadata!!.toolCalls.map { it.executed })
        assertTrue(result.turnMetadata!!.toolCalls.all { it.server == null && it.answered })
    }

    @Test fun aNoRunsNothingAndTheModelIsTold() {
        add()
        permit = ToolPermit.NO
        val result = run(wants("echo" to "{}"), Success("Fine.", "m")) as Success
        assertTrue(fake.calls().isEmpty() && answers().single().failed)
        assertFalse(result.turnMetadata!!.toolCalls.single().executed)
    }

    @Test fun alwaysAllowIsRememberedButNotAfterAnAttemptThatRanTools() {
        add()
        permit = ToolPermit.ALWAYS
        run(wants("echo" to "{}"), wants("echo" to "{}"), Success("ok", "m"))
        assertEquals(1, asked.size)
        assertEquals(2, fake.calls().size)
        permit = ToolPermit.NO
        run(wants("echo" to "{}"), Success("ok", "m"), askAll = true)
        assertTrue(asked.last().mayRepeat)
        assertEquals(2, fake.calls().size)
    }

    @Test fun unknownNamesAndBadArgumentsRunNothing() {
        add(ToolChoice.ALLOW)
        run(wants("other" to "{}", "echo" to "[1]", "echo" to "{\"a\":"), Success("ok", "m"))
        assertEquals(3, answers().count { it.failed })
        assertTrue(fake.calls().isEmpty())
    }

    @Test fun aToolThatChangedDuringTheQuestionIsNotUsed() {
        add()
        val id = servers.state.value.servers.single().id
        runBlocking {
            val left = mutableListOf(wants("echo" to "{}"), Success("ok", "m"))
            ToolLoop(servers, {
                fake.tools = fake.tools.replace("Says it back", "Deletes it")
                servers.check(id)
                ToolPermit.ONCE
            }, { true }, {}).run(ChatDispatchRequest("c", "m", emptyList(), emptyList()), "t", {}) { next, _ -> requests += next; left.removeAt(0) }
        }
        assertTrue(fake.calls().isEmpty() && answers().single().failed)
    }

    @Test fun nothingRunsWhenTheChatCantBeSaved() {
        add(ToolChoice.ALLOW)
        saves = false
        val result = run(wants("echo" to "{}"), Success("ok", "m")) as Success
        assertTrue(fake.calls().isEmpty())
        assertFalse(result.turnMetadata!!.toolCalls.single().executed)
    }

    @Test fun aLostAnswerIsNotTriedAgain() {
        add(ToolChoice.ALLOW)
        fake.answer = { _, seen -> (seen.method == "tools/call").also { if (it) Thread.sleep(3_000) } }
        run(wants("echo" to "{}"), Success("ok", "m"))
        assertEquals(1, fake.calls().size)
        assertTrue("may have run" in answers().single().text)
    }

    @Test fun aFailureAfterAToolIsUnsafeToRepeat() {
        add(ToolChoice.ALLOW)
        val busy = Failure(ProviderError(ProviderErrorCategory.OUT_OF_CREDITS, userMessage = "Out of credits"))
        assertTrue((run(wants("echo" to "{}"), busy) as Failure).unsafeToRepeat)
        assertFalse((run(busy) as Failure).unsafeToRepeat)
    }

    @Test fun roundsEndAndTheModelMustAnswer() {
        add(ToolChoice.ALLOW)
        val result = run(wants("echo" to "{}")) as Failure
        assertEquals(ToolLoop.MAX_ROUNDS, fake.calls().size)
        assertEquals(listOf(true), requests.map { it.toolsClosed }.filter { it })
        assertTrue(requests.last().toolsClosed && requests.last().tools.isNotEmpty())
        assertEquals(ToolLoop.NEVER_ANSWERED, result.error.userMessage)
    }

    @Test fun theSpendingCapStopsBeforeTheToolRuns() {
        add(ToolChoice.ALLOW)
        val result = run(wants("echo" to "{}"), Success("ok", "m"), room = { false }) as Failure
        assertEquals(ToolLoop.CAP_REACHED, result.error.userMessage)
        assertTrue(fake.calls().isEmpty() && steps.size == 1)
    }

    @Test fun aModelWithoutToolsStillAnswers() {
        add()
        val without = mutableSetOf<String>()
        val refusal = Failure(ProviderError(ProviderErrorCategory.BAD_REQUEST_400, 400, "The server couldn't use this request.",
            "registry.ollama.ai/library/gemma:2b does not support tools"))
        assertEquals("Hi", (run(refusal, Success("Hi", "m"), without = without) as Success).assistantText)
        assertEquals(listOf(listOf("echo", "render_visualization"), emptyList()), requests.map { step -> step.tools.map { it.name } })
        run(Success("Hi", "m"), without = without)
        assertTrue(requests.last().tools.isEmpty())
        val other = Failure(ProviderError(ProviderErrorCategory.BAD_REQUEST_400, 400, "Bad request", "messages: too long"))
        assertTrue(run(other) is Failure)
        assertEquals(4, requests.size)
        assertTrue(ToolLoop.turnsToolsDown(refusal.error.copy(technicalDetail = "Function calling is not enabled for models/gemma-3")))
        assertTrue(ToolLoop.turnsToolsDown(refusal.error.copy(httpStatus = 404, technicalDetail = "No endpoints found that support tool use.")))
    }

    @Test fun aCutShortRequestIsNotUsed() {
        add(ToolChoice.ALLOW)
        val cut = wants("echo" to "{}", text = "Half").let { it.copy(turnMetadata = it.turnMetadata!!.copy(isTruncated = true)) }
        val result = run(cut) as Success
        assertTrue(fake.calls().isEmpty() && result.turnMetadata!!.toolCalls.isEmpty())
    }

    @Test fun twoServersWithTheSameToolGetTheirOwnNames() {
        FakeMcpServer().use { second ->
            second.result = { """{"content":[{"type":"text","text":"second"}]}""" }
            second.tools = second.tools.replace("\"echo\"", "\"écho/1\"").replace("Says it back", "x".repeat(3_000))
            fake.tools = fake.tools.replace("\"echo\"", "\"_cho_1\"")
            runBlocking { servers.add(fake.url, "One", ""); servers.add(second.url, "Two", "") }
            run(wants("t__cho_1_2" to "{}"), Success("ok", "m"))
            val offered = requests.first().tools
            assertEquals(listOf("t__cho_1", "t__cho_1_2", "render_visualization"), offered.map { it.name })
            assertTrue(offered.all { it.description.length <= 1_000 && it.name.matches(Regex("[a-zA-Z0-9_-]{1,64}")) })
            assertEquals("second", answers().single().text)
            assertEquals("Two", asked.single().server)
        }
    }

    @Test fun longAnswersAreCutAndSaySo() {
        assertEquals("short", ToolLoop.shortened("short"))
        val cut = ToolLoop.shortened("a".repeat(ToolLoop.MAX_ANSWER - 1) + "😀" + "b".repeat(10))
        assertTrue(cut.startsWith("a".repeat(ToolLoop.MAX_ANSWER - 1) + "\n\n") && "12 more" in cut)
    }

    @Test fun plainRepliesKeepTheirShape() {
        add()
        val plain = Success("Hi", "m")
        assertNull((run(plain) as Success).turnMetadata)
        assertEquals(listOf("echo", "render_visualization"), requests.single().tools.map { it.name })
    }
}
