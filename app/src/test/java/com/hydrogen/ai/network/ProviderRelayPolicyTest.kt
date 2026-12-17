package com.hydrogen.ai.network

import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.OpenAiProtocol
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import org.junit.Assert.*
import org.junit.Test

class ProviderRelayPolicyTest {
    private var now = 1_000L
    private val cooldowns = RelayCooldowns { now }
    private fun target(name: String, size: Int? = null) = RelayTarget(
        ChatConnectionPreference(ProviderRoute.GEMINI_HYDROGEN_RELAY, "https://$name.example", "model-$name"), size
    )
    private val first = target("one", 8_000)
    private val second = target("two", 4_000)
    private val third = target("three", 32_000)
    private val order = listOf(first, second, third)
    private fun create(
        approved: List<RelayTarget> = order,
        selected: RelayTarget = first,
        privateTurn: Boolean = false
    ) = ProviderRelayTurn.create(selected.connection, approved, cooldowns, privateTurn)

    private fun error(status: Int, body: String = "", wait: String? = null) =
        RelayErrorClassifier.classifyHttpError(status, body, wait)

    @Test fun onlyNamedFailuresFromTheProviderCanProposeASwitch() {
        val cases = listOf(
            error(429, "rate_limit_exceeded") to RelayReason.RATE,
            error(429, "free-models-per-day") to RelayReason.QUOTA,
            error(429, "insufficient_quota") to RelayReason.CREDITS,
            error(402, "insufficient_funds") to RelayReason.CREDITS,
            error(400, "credit balance is too low") to RelayReason.CREDITS,
            error(503, "capacity") to RelayReason.OUTAGE,
            error(529) to RelayReason.OUTAGE,
            error(503) to RelayReason.OUTAGE,
            error(400, "context_length_exceeded") to RelayReason.CONTEXT,
            error(413, "context window") to RelayReason.CONTEXT,
            error(422, "maximum context length") to RelayReason.CONTEXT
        )
        cases.forEach { (failure, expected) -> assertEquals(failure.toString(), expected, RelayReason.from(failure)) }
    }

    @Test fun ambiguousEventsAndAccessSafetyBillingOrNetworkFailuresNeverSwitch() {
        val uncertain = RelayErrorClassifier.classifySseErrorPayload("""{"error":{"message":"oops"}}""")!!
        assertNull(uncertain.httpStatus)
        assertEquals(RelayReason.OUTAGE, RelayReason.from(
            RelayErrorClassifier.classifySseErrorPayload("""{"error":{"status":"UNAVAILABLE"}}""")!!
        ))
        listOf(
            uncertain,
            error(401, "overloaded"),
            error(403, "no credits"),
            error(402, "verify your billing"),
            error(402, "payment required"),
            error(429, "limit: 0"),
            error(429, "not available in your region"),
            error(503, "content_filter"),
            error(413, "request_too_large"),
            error(500),
            error(501),
            error(502),
            error(504),
            RelayErrorClassifier.classifySseErrorPayload("""{"error":{"code":"server_error"}}""")!!,
            error(404, "model_not_found"),
            ProviderError(ProviderErrorCategory.NETWORK_TIMEOUT, 503, "overloaded"),
            ProviderError(ProviderErrorCategory.CANCELLED, 429, "rate limit"),
            ProviderError(ProviderErrorCategory.INTERRUPTED, null, "server is down")
        ).forEach { failure -> assertNull(failure.toString(), RelayReason.from(failure)) }
    }

    @Test fun offByDefaultAndBoundToTheExactOrdinaryTextConnection() {
        assertNull(create(emptyList()))
        assertNull(create(listOf(first)))
        assertNull(create(privateTurn = true))
        assertNull(create(selected = second))
        assertNull(create(selected = first.copy(connection = first.connection.copy(openAiProtocol = OpenAiProtocol.RESPONSES))))
        val invalid = listOf(
            second.copy(windowTokens = 0),
            second.copy(connection = second.connection.copy(webSearchEnabled = true)),
            second.copy(connection = second.connection.copy(baseUrl = "http://public.example")),
            second.copy(connection = second.connection.copy(baseUrl = "http://192.168.1.99:11434")),
            second.copy(connection = second.connection.copy(baseUrl = "https://two.example?x=1")),
            second.copy(connection = second.connection.copy(baseUrl = "https://one.EXAMPLE.:443/another-path")),
            second.copy(connection = second.connection.copy(baseUrl = "https://two.example:65536")),
            second.copy(connection = second.connection.copy(baseUrl = first.connection.baseUrl))
        )
        invalid.forEach { assertNull(create(listOf(first, it))) }
        assertNull(create(listOf(first) + (2..6).map { target("entry$it") }))
    }

    @Test fun cleartextIsLimitedToThisDeviceEvenForTheEmulatorHostAlias() {
        val alias = second.copy(connection = second.connection.copy(baseUrl = "http://10.0.2.2:11434"))
        val local = second.copy(connection = second.connection.copy(baseUrl = "http://127.0.0.1:11434"))
        assertNull(create(listOf(first, alias)))
        assertNull(create(listOf(alias, first), selected = alias))
        assertNotNull(create(listOf(first, local)))
    }

    @Test fun localHostSpellingsCannotDuplicateAServiceOrForgetItsWait() {
        val local = first.copy(connection = first.connection.copy(baseUrl = "http://127.0.0.1:11434"))
        val alias = second.copy(connection = second.connection.copy(baseUrl = "https://localhost:1234"))
        assertTrue(local.valid() && alias.valid())
        assertNull(create(listOf(local, alias), selected = local))
        cooldowns.record(local, RelayReason.RATE, error(429))
        assertEquals(RelayReason.RATE, cooldowns.reason(alias))
    }

    @Test fun approvalIsForOneSpecificTurnAndCannotBeReusedOrAppliedAfterAnEdit() {
        val a = create()!!
        val b = create()!!
        assertTrue(a.begin())
        assertTrue(b.begin())
        val offer = a.rejected(error(429), false)!!
        val other = b.rejected(error(429), false)!!
        assertEquals(first, a.current)
        assertEquals(second, offer.to)
        assertNull(a.accept(other, order))
        assertEquals(second, a.accept(offer, order))
        assertNull(a.accept(offer, order))
        assertNull(b.accept(other, order.reversed()))
        assertNull(b.accept(other, order))
    }

    @Test fun stopOrAnyUnsuitableOutputTerminatesEvenIfALateFailureArrives() {
        val stopped = create()!!
        stopped.stop()
        assertFalse(stopped.begin())
        val unsafe = create()!!
        assertTrue(unsafe.begin())
        assertNull(unsafe.rejected(error(503), unsafeToContinue = true))
        assertNull(unsafe.rejected(error(503), false))
        val pending = create()!!
        assertTrue(pending.begin())
        val offer = pending.rejected(error(503), false)!!
        pending.stop()
        assertNull(pending.accept(offer, order))
        assertNull(pending.proposal())
        assertNull(pending.rejected(error(429), false))
    }

    @Test fun aFiniteOrderCannotLoopOrRepeatAfterExhaustion() {
        val full = order + target("four") + target("five")
        val turn = create(full)!!
        assertTrue(turn.begin())
        assertFalse(turn.begin())
        full.drop(1).forEach { expected ->
            val pending = turn.rejected(error(503), false)!!
            assertNull(turn.rejected(error(503), false))
            assertEquals(expected, turn.accept(pending, full))
        }
        assertNull(turn.rejected(error(503), false))
        assertNull(turn.proposal())
        assertFalse(turn.begin())
        val next = create(full)!!
        assertFalse(next.begin())
        assertNull(next.proposal())
    }

    @Test fun aContextFailureRequiresAKnownLargerWindowEvenAfterASecondOutage() {
        val choices = order + target("unknown") + target("same", 8_000)
        val turn = create(choices)!!
        assertTrue(turn.begin())
        val pending = turn.rejected(error(400, "context_length_exceeded"), false)!!
        assertEquals(third, turn.accept(pending, choices))
        assertNull(turn.rejected(error(503), false))
        val unknown = create(listOf(first.copy(windowTokens = null), second))!!
        assertTrue(unknown.begin())
        assertNull(unknown.rejected(error(400, "too many tokens"), false))
    }

    @Test fun cooldownIsPerServiceIndependentOfPathAndRestoresFirstChoiceAtExpiry() {
        val turn = create()!!
        assertTrue(turn.begin())
        val offer = turn.rejected(error(429, "daily limit", "2700"), false)!!
        assertEquals(RelayReason.QUOTA, offer.reason)
        assertEquals(second, turn.accept(offer, order))
        turn.rejected(error(402, "insufficient_funds", "300"), false)
        now += 299_999
        val next = create()!!
        assertFalse(next.begin())
        assertEquals(third, next.proposal()?.to)
        val same = first.copy(connection = first.connection.copy(baseUrl = "https://ONE.example:8080/b"))
        assertEquals(RelayReason.QUOTA, cooldowns.reason(same))
        now++
        val cooling = create()!!
        assertFalse(cooling.begin())
        assertEquals(second, cooling.proposal()?.to)
        now += 2_400_000
        assertTrue(create()!!.begin())
    }

    @Test fun aLongServerWaitCannotBeShortenedOrOverflow() {
        cooldowns.record(first, RelayReason.RATE, error(429, wait = "99999999999999"))
        cooldowns.record(first, RelayReason.OUTAGE, error(503, wait = "60"))
        assertEquals("about 596524 hours", RetryAfterPolicy.describeWait(Int.MAX_VALUE))
        now += Int.MAX_VALUE * 1_000L - 1
        assertEquals(RelayReason.RATE, cooldowns.reason(first))
        now++
        assertNull(cooldowns.reason(first))
    }

    @Test fun coolingDownWhileTheOfferIsOpenInvalidatesTheTapWithoutSubstitutingAnotherService() {
        val turn = create()!!
        assertTrue(turn.begin())
        val offer = turn.rejected(error(503), false)!!
        cooldowns.record(second, RelayReason.RATE, error(429))
        assertNull(turn.accept(offer, order))
        assertNull(turn.proposal())
    }
}
