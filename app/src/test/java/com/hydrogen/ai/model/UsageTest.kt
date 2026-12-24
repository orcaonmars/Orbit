package com.hydrogen.ai.model

import java.math.BigDecimal
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val now = ZonedDateTime.of(2026, 12, 23, 15, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val day = 24 * 60 * 60 * 1000L
    private fun reply(id: String, usd: Long?, at: Long = now, model: String = "gpt-5-mini", service: String = "OpenAI") =
        ChatMessage(id, id, MessageRole.ASSISTANT, "Answer", at, modelId = model, spend = listOf(SpendReceipt(service, estimatedNanoUsd = usd)))
    private fun chat(id: String, vararg messages: ChatMessage, temporary: Boolean = false) =
        Conversation(id, "Chat $id", 1, now, messages = messages.toList(), temporary = temporary)
    private fun List<BigDecimal?>.sum() = filterNotNull().fold(BigDecimal.ZERO, BigDecimal::add)

    @Test fun totalsMatchWhatEachChatShows() {
        val random = Random(26)
        val chats = List(40) { number ->
            chat("$number", *Array(random.nextInt(0, 12)) { index ->
                val message = reply("$number-$index", random.nextLong(0, 5_000_000_000).takeIf { random.nextInt(4) > 0 },
                    model = listOf("gpt-5-mini", "gpt-5.2", "z/glm").random(random), service = listOf("OpenAI", "OpenRouter").random(random))
                when (random.nextInt(6)) {
                    0 -> message.copy(role = MessageRole.USER, spend = emptyList())
                    1 -> message.copy(spend = message.spend + SpendReceipt("OpenRouter", photoRead = true, reportedNanoCredits = random.nextLong(9_000_000)))
                    2 -> message.copy(spend = emptyList())
                    3 -> message.copy(status = MessageStatus.FAILED, spend = listOf(SpendReceipt("OpenAI", unfinished = true)))
                    else -> message
                }
            })
        }
        val usage = Usage(chats, since = null)
        val shown = chats.map { ChatSpend(it.messages) }
        assertEquals(shown.map { it.estimated }.sum(), usage.total.estimated)
        assertEquals(shown.map { it.reported }.sum(), usage.total.reported)
        assertEquals(shown.sumOf { it.rows.size }, usage.total.rows.size)
        assertEquals(shown.sumOf { it.priced }, usage.total.priced)
        assertEquals(shown.sumOf { it.unfinished }, usage.total.unfinished)
        for (part in usage.chats) {
            val same = ChatSpend(chats.single { it.id == part.id }.messages)
            assertEquals(same.estimated, part.spend.estimated)
            assertEquals(same.reported, part.spend.reported)
            assertEquals(same.rows.size, part.spend.rows.size)
        }
        for (parts in listOf(usage.chats, usage.models)) {
            assertEquals(usage.total.estimated, parts.map { it.spend.estimated }.sum())
            assertEquals(usage.total.reported, parts.map { it.spend.reported }.sum())
            assertEquals(usage.total.rows.size, parts.sumOf { it.spend.rows.size })
        }
    }

    @Test fun aRangeStartsAtMidnightOnThisPhone() {
        val firstDay = ZonedDateTime.of(2026, 12, 17, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(firstDay, UsageRange.WEEK.since(now, zone))
        assertNull(UsageRange.ALL.since(now, zone))
        val chats = listOf(chat("a", reply("in", 5, firstDay), reply("out", 7, firstDay - 1)), chat("b", reply("old", 11, now - 29 * day)))
        assertEquals(BigDecimal.valueOf(5, 9), Usage(chats, UsageRange.WEEK.since(now, zone)).total.estimated)
        assertEquals(listOf("a"), Usage(chats, UsageRange.WEEK.since(now, zone)).chats.map { it.id })
        assertEquals(BigDecimal.valueOf(23, 9), Usage(chats, UsageRange.MONTH.since(now, zone)).total.estimated)
        // The clocks change inside this range, and midnight stays midnight.
        val spring = ZonedDateTime.of(2027, 3, 30, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(ZonedDateTime.of(2027, 3, 24, 0, 0, 0, 0, zone).toInstant().toEpochMilli(), UsageRange.WEEK.since(spring, zone))
    }

    @Test fun earlierVersionsAreCountedApartAndTemporaryChatsNever() {
        val older = reply("older", 100).copy(otherVersions = emptyList())
        val nested = reply("follow", 30)
        val shown = reply("shown", 1).copy(otherVersions = listOf(MessageBranch(listOf(older, nested))), versionIndex = 1)
        val usage = Usage(listOf(chat("a", shown), chat("t", reply("secret", 999), temporary = true)), since = null)
        assertEquals(BigDecimal.valueOf(1, 9), usage.total.estimated)
        assertEquals(BigDecimal.valueOf(130, 9), usage.earlier.estimated)
        assertEquals(listOf("a"), usage.chats.map { it.id })
    }

    @Test fun theMostExpensiveComesFirstAndServicesStayApart() {
        val usage = Usage(listOf(chat("cheap", reply("1", 5)), chat("dear", reply("2", 50, service = "Other")), chat("unknown", reply("3", null, model = "x")),
            chat("empty")), since = null)
        assertEquals(listOf("dear", "cheap", "unknown"), usage.chats.map { it.id })
        assertEquals(listOf("Other", "OpenAI", "OpenAI"), usage.models.map { it.service })
        assertNull(usage.models.last().spend.estimated)
        assertTrue(Usage(emptyList(), null).total.rows.isEmpty())
    }
}
