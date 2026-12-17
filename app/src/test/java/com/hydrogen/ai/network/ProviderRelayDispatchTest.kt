package com.hydrogen.ai.network

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.ToolCallRecord
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ProviderRelayDispatchTest {
    private fun target(name: String, tokens: Int = 8000) = RelayTarget(
        ChatConnectionPreference(ProviderRoute.GEMINI_HYDROGEN_RELAY, "https://$name.example", name), tokens)
    private val first = target("first")
    private val second = target("second")
    private val third = target("third", 16000)
    private val question = ChatMessage("q", "old", MessageRole.USER, "Where were we?", 1L)
    private val normal = Conversation("chat", "Local title", 1L, 1L, messages = listOf(question))
    private var elapsed = 0L
    private val engine = ProviderRelayDispatch(RelayCooldowns { elapsed })
    private var plan: RelayPlan? = RelayPlan(listOf(first, second, third), RelayCarry.LIGHT)
    private var primaries = 0
    private val reviews = mutableListOf<RelayPreview>()
    private val sends = mutableListOf<ChatDispatchRequest>()
    private val visible = StringBuilder()
    private val busy = ChatDispatchResult.Failure(RelayErrorClassifier.classifyHttpError(503, ""))
    private fun answer(text: String) = ChatDispatchResult.Success(text, "second")

    private suspend fun send(
        chat: Conversation = normal,
        rejected: ChatDispatchResult = busy,
        before: suspend (suspend (StreamDelta) -> Unit) -> Unit = {},
        approve: suspend (RelayPreview) -> Boolean = { true },
        after: suspend (suspend (StreamDelta) -> Unit) -> ChatDispatchResult = { answer("OK") }
    ) = engine.send(first.config()!!, chat, { plan },
        primary = { _, receive ->
            primaries++
            before(receive)
            rejected
        },
        review = { reviews += it; approve(it) },
        alternate = { preview, request, config, receive ->
            assertSame(preview, reviews.last())
            assertSame(preview.payload.messages, request.messages)
            assertTrue(request.attachments.isEmpty())
            assertEquals(preview.offer.to.config(), config)
            assertEquals(config.modelId, request.modelId)
            sends += request
            after(receive)
        },
        onDelta = { visible.append(it.textDelta) }
    )

    @Test fun privateChatsAndUnconfiguredOrMismatchedOrdersNeverEnterTheRelay() = runTest {
        assertNull(send(normal.copy(temporary = true)))
        assertNull(send(normal.copy(projectId = "project")))
        plan = RelayPlan(listOf(second, first), RelayCarry.FULL)
        assertNull(send())
        plan = null
        assertNull(send())
        assertEquals(0, primaries)
        assertTrue(reviews.isEmpty() && sends.isEmpty())
    }

    @Test fun everyDestinationGetsItsOwnDecisionAndFreshRequestAndPrimaryReturnsAfterCooldown() = runTest {
        val outcome = send(after = { if (sends.size == 1) busy else answer("from third") })!!
        assertEquals(third.config(), outcome.config)
        assertEquals(listOf(second, third), reviews.map { it.offer.to })
        assertEquals(listOf("second", "third"), sends.map { it.modelId })
        assertEquals(2, sends.map { it.correlationId }.distinct().size)
        assertTrue(sends.none { it.correlationId == "old" })
        assertEquals(1, primaries)
        send(approve = { false })
        assertEquals(1, primaries)
        assertEquals(third, reviews.last().offer.to)
        assertEquals(2, sends.size)
        elapsed = 60_000
        val original = answer("primary")
        assertSame(original, send(rejected = original)!!.result)
        assertEquals(2, primaries)
        assertEquals(3, reviews.size)
    }

    @Test fun everyEligibleTriggerReachesReviewOnlyAfterTheExistingRetryBudget() = runTest {
        val cases = listOf(
            Triple(ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429, 429, RelayReason.RATE),
            Triple(ProviderErrorCategory.QUOTA_DAILY_429, 429, RelayReason.QUOTA),
            Triple(ProviderErrorCategory.OUT_OF_CREDITS, 402, RelayReason.CREDITS),
            Triple(ProviderErrorCategory.OVERLOADED, 529, RelayReason.OUTAGE),
            Triple(ProviderErrorCategory.SERVER_5XX, 503, RelayReason.OUTAGE),
            Triple(ProviderErrorCategory.CONTEXT_TOO_LONG, 400, RelayReason.CONTEXT)
        )
        for ((category, status, reason) in cases) {
            elapsed += 86_400_000
            var attempts = 0
            var decisions = 0
            val failure = ChatDispatchResult.Failure(ProviderError(category, status, "Rejected"))
            val sent = engine.send(first.config()!!, normal, { plan },
                primary = { _, receive ->
                    sendWithOverloadRetry(receive, pause = {}) {
                        attempts++
                        failure
                    }
                },
                review = {
                    decisions++
                    assertEquals(reason, it.offer.reason)
                    assertEquals(if (reason in setOf(RelayReason.RATE, RelayReason.OUTAGE)) 2 else 1, attempts)
                    true
                },
                alternate = { _, _, _, _ -> answer("Done") }, onDelta = {})!!
            assertEquals(1, decisions)
            assertEquals(if (reason == RelayReason.CONTEXT) third.config() else second.config(), sent.config)
        }
    }

    @Test fun anUncertainServerOrGatewayFailureCannotMoveEvenAnInterruptedReply() = runTest {
        for (code in listOf(500, 502, 504)) {
            val failure = ChatDispatchResult.Failure(RelayErrorClassifier.classifyHttpError(code, ""))
            assertSame(failure, send(rejected = failure)!!.result)
            assertSame(failure, send(rejected = failure, before = { it(StreamDelta(textDelta = "Start")) })!!.result)
        }
        assertTrue(reviews.isEmpty() && sends.isEmpty())
        assertEquals(6, primaries)
    }

    @Test fun allConnectionsCoolingNeverFallsThroughToAnUnreviewedSend() = runTest {
        send(after = { busy })
        val blocked = send()!!.result
        assertTrue(blocked is ChatDispatchResult.Failure)
        assertEquals(1, primaries)
        assertEquals(2, sends.size)
        assertEquals(2, reviews.size)
    }

    @Test fun aChangedOrderOrRevokedDecisionCannotDispatchEvenAfterChangingBack() = runTest {
        val result = send(approve = { review ->
            assertTrue(sends.isEmpty())
            assertEquals(first, review.offer.from)
            assertEquals(second, review.offer.to)
            plan = RelayPlan(plan!!.order, plan!!.carry)
            true
        })!!
        assertSame(busy, result.result)
        assertTrue(sends.isEmpty())
        send(approve = { plan = null; true })
        assertTrue(sends.isEmpty())
    }

    @Test fun stoppingInReviewNeverSendsOrAcceptsALatePrimaryDelta() = runTest {
        val opened = CompletableDeferred<Unit>()
        var stale: (suspend (StreamDelta) -> Unit)? = null
        val job = launch { send(before = { stale = it }, approve = { opened.complete(Unit); awaitCancellation() }) }
        opened.await()
        job.cancelAndJoin()
        stale!!(StreamDelta(textDelta = "late"))
        assertEquals("", visible.toString())
        assertTrue(sends.isEmpty())
    }

    @Test fun aLargerContextFailureSkipsEqualWindowsButAnOversizeHandoffNeverTrims() = runTest {
        val tooLong = ChatDispatchResult.Failure(ProviderError(ProviderErrorCategory.CONTEXT_TOO_LONG, 400, "Too long"))
        assertEquals(third.config(), send(rejected = tooLong)!!.config)
        assertEquals(third, reviews.single().offer.to)
        plan = RelayPlan(listOf(first, second.copy(windowTokens = 2)), RelayCarry.FULL)
        val blocked = send()!!.result as ChatDispatchResult.Failure
        assertEquals(ProviderErrorCategory.PREFLIGHT_BLOCKED, blocked.error.category)
        assertEquals(1, reviews.size)
        assertEquals(1, sends.size)
    }

    @Test fun refusalActionThinkingOversizeAndTransportUncertaintyEndTheTurnWithoutReview() = runTest {
        val unsafe = listOf(
            StreamDelta(throwawayText()), StreamDelta(thinkingDelta = "thought"),
            StreamDelta(thoughtSignature = "signature"), StreamDelta(toolCalls = listOf(ToolCallRecord("id", "name"))),
            StreamDelta(finishReason = "blocked")
        )
        for (delta in unsafe) assertSame(busy, send(before = { it(delta) })!!.result)
        assertTrue((send(rejected = busy.copy(unsafeToRepeat = true))!!.result as ChatDispatchResult.Failure).unsafeToRepeat)
        val lost = ChatDispatchResult.Failure(ProviderError(ProviderErrorCategory.NETWORK_TIMEOUT, userMessage = "Lost"))
        assertSame(lost, send(rejected = lost)!!.result)
        assertSame(busy, send(normal.copy(messages = listOf(question.copy(attachments = listOf(
            AttachmentManifestItem("id", "photo", "image/jpeg", 20, "private")
        )))))!!.result)
        assertTrue(sends.isEmpty() && reviews.isEmpty())
    }

    private fun throwawayText() = "a".repeat(RelayPayload.MAX_PARTIAL_CHARS + 1)

    @Test fun overlappingContinuationsAreJoinedExactlyOnceWithoutASecondStream() = runTest {
        val prefix = "The final section starts here"
        for (continuation in listOf("$prefix.", "section starts here.", ".")) {
            elapsed += 60_000
            visible.clear()
            val outcome = send(before = { it(StreamDelta(textDelta = prefix)) }, after = {
                it(StreamDelta(textDelta = "do not speak twice"))
                answer(continuation)
            })!!
            assertEquals("$prefix.", (outcome.result as ChatDispatchResult.Success).assistantText)
            assertEquals(prefix, visible.toString())
            assertFalse(sends.last().stream)
            assertTrue(reviews.last().payload.continuing)
        }
    }

    @Test fun anUnexpectedHiddenDeltaCannotBeJoinedEvenIfTheFinalMetadataLooksPlain() = runTest {
        val result = send(before = { it(StreamDelta(textDelta = "Beginning")) }, after = {
            it(StreamDelta(toolCalls = listOf(ToolCallRecord("id", "action"))))
            answer("end")
        })!!.result
        assertTrue(result is ChatDispatchResult.Failure)
        assertEquals("Beginning", visible.toString())
        assertEquals(1, sends.size)
    }

    @Test fun onlyAnOrdinaryTextFinishCanCompleteAPartialEvenWithoutToolMetadata() = runTest {
        val safe = listOf("stop", "STOP", "end_turn", "stop_sequence")
        for (finish in safe + listOf("tool_calls", "SAFETY", "content_filter", "max_tokens", "unknown")) {
            elapsed += 60_000
            visible.clear()
            val result = send(before = { it(StreamDelta(textDelta = "Start")) }, after = {
                answer(" here").copy(turnMetadata = GeminiTurnMetadata(finishReason = finish))
            })!!.result
            assertEquals(finish, finish in safe, result is ChatDispatchResult.Success)
            assertEquals("Start", visible.toString())
        }
    }

    @Test fun aFailedOrAmbiguousContinuationLeavesTheOriginalPartialVisibleAndStops() = runTest {
        for (failed in listOf(busy, answer("Start"), answer("More").copy(
            turnMetadata = GeminiTurnMetadata(isTruncated = true)))) {
            elapsed += 60_000
            visible.clear()
            val count = sends.size
            val result = send(before = { it(StreamDelta(textDelta = "Start")) }, after = { failed })!!.result
            assertTrue(result is ChatDispatchResult.Failure)
            assertEquals("Start", visible.toString())
            assertEquals(count + 1, sends.size)
        }
    }
}
