package com.hydrogen.ai.model

import java.math.BigDecimal
import java.time.LocalDate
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
        for (parts in listOf(usage.chats, usage.models, usage.summary.providers)) {
            assertEquals(usage.total.estimated, parts.map { it.spend.estimated }.sum())
            assertEquals(usage.total.reported, parts.map { it.spend.reported }.sum())
            assertEquals(usage.total.rows.size, parts.sumOf { it.spend.rows.size })
        }
    }

    @Test fun providersAndModelsUseEachReceiptOnceIncludingPhotoReadsAndCachedInput() {
        val message = reply("a", null, model = "one").copy(spend = listOf(
            SpendReceipt("Pictures", photoRead = true, input = 10, output = 5, reportedNanoCredits = 7),
            SpendReceipt("Text", input = 30, output = 10, cacheRead = 7, cacheWrite = 2, estimatedNanoUsd = 13)
        ))
        val second = reply("b", null, model = "two").copy(spend = listOf(
            SpendReceipt("Text", input = 3, output = 2, estimatedNanoUsd = 4)
        ))
        val chats = listOf(chat("garden", message), chat("trip", second))
        val usage = Usage(chats, null, grouping = Usage.Grouping.DAY, zone = zone)
        assertEquals(60L, usage.total.reportedTokens)
        assertEquals(43L, usage.total.inputTokens)
        assertEquals(17L, usage.total.outputTokens)
        assertEquals(chats.sumOf { ChatSpend(it.messages).reportedTokens!! }, usage.total.reportedTokens)
        for (group in listOf(usage.summary, usage.periods.values.single())) {
            val providers = group.providers.associate { it.name to it.spend }
            assertEquals(15L, providers.getValue("Pictures").reportedTokens)
            assertEquals(BigDecimal.valueOf(7, 9), providers.getValue("Pictures").reported)
            assertEquals(45L, providers.getValue("Text").reportedTokens)
            assertEquals(BigDecimal.valueOf(17, 9), providers.getValue("Text").estimated)
            assertEquals(3, group.models.size)
            for (parts in listOf(group.providers, group.models, usage.chats)) {
                assertEquals(usage.total.reportedTokens, parts.sumOf { it.spend.reportedTokens!! })
                assertEquals(usage.total.estimated, parts.map { it.spend.estimated }.sum())
                assertEquals(usage.total.reported, parts.map { it.spend.reported }.sum())
            }
        }
    }

    @Test fun missingTokenCountsStayUnknownAndLargeCountsDoNotOverflow() {
        fun spend(vararg receipts: SpendReceipt) = ChatSpend(listOf(reply("a", null).copy(spend = receipts.toList())))
        assertNull(spend(SpendReceipt("Local")).reportedTokens)
        assertEquals(0L, spend(SpendReceipt("Local", input = 0)).reportedTokens)
        val partial = spend(SpendReceipt("Local", output = 14), SpendReceipt("Local", unfinished = true))
        assertTrue(partial.partialTokens)
        assertNull(partial.inputTokens)
        assertEquals(14L, partial.reportedTokens)
        val large = SpendReceipt("Local", input = Int.MAX_VALUE, output = Int.MAX_VALUE)
        assertEquals(4L * Int.MAX_VALUE, spend(large, large).reportedTokens)
    }

    @Test fun localDaysAndMonthsRespectClockChangesAndTheChosenRange() {
        val march = LocalDate.of(2026, 3, 29)
        val april = LocalDate.of(2026, 4, 1)
        fun start(date: LocalDate) = date.atStartOfDay(zone).toInstant().toEpochMilli()
        fun paid(id: String, at: Long, count: Int) = reply(id, null, at).copy(
            spend = listOf(SpendReceipt("Local", input = count, estimatedNanoUsd = count.toLong())))
        val chats = listOf(
            chat("a", paid("before", start(march) - 1, 1), paid("start", start(march), 2),
                paid("late", start(march.plusDays(1)) - 1, 4)),
            chat("b", paid("yesterday", start(april) - 1, 8), paid("today", start(april), 16)),
            chat("temp", paid("private", start(april), 32), temporary = true)
        )
        val days = Usage(chats, start(march), grouping = Usage.Grouping.DAY, zone = zone)
        val months = Usage(chats, start(march), grouping = Usage.Grouping.MONTH, zone = zone)
        assertEquals(listOf(april, april.minusDays(1), march), days.periods.keys.toList())
        assertEquals(listOf(16L, 8L, 6L), days.periods.values.map { it.spend.reportedTokens })
        assertEquals(listOf(april, march.withDayOfMonth(1)), months.periods.keys.toList())
        assertEquals(listOf(16L, 14L), months.periods.values.map { it.spend.reportedTokens })
        for (usage in listOf(days, months)) {
            assertEquals(30L, usage.periods.values.sumOf { it.spend.reportedTokens!! })
            assertEquals(usage.chats.map { it.spend.estimated }.sum(), usage.periods.values.map { it.spend.estimated }.sum())
            assertEquals(usage.total.rows.size, usage.periods.values.sumOf { it.spend.rows.size })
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
