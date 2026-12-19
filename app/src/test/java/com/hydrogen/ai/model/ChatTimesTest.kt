package com.hydrogen.ai.model

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatTimesTest {
    private val zone = ZoneId.of("America/Denver")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()
    private val now = at(2026, 12, 16, 21, 30)

    @Test
    fun readsAsTodayYesterdayWeekdayOrFullDate() {
        assertEquals("Today 20:30", ChatTimes.time(at(2026, 12, 16, 20, 30), now, zone))
        assertEquals("Yesterday 23:59", ChatTimes.time(at(2026, 12, 15, 23, 59), now, zone))
        assertEquals("Sun 08:00", ChatTimes.time(at(2026, 12, 13, 8, 0), now, zone))
        assertEquals("3 Mar 2026, 09:05", ChatTimes.time(at(2026, 3, 3, 9, 5), now, zone))
    }

    @Test
    fun showsStartAndLastContinuationAndSkipsWhatItDoesNotKnow() {
        assertEquals(
            listOf("Started Today 19:30", "Last continued Today 20:30"),
            ChatTimes.lines(at(2026, 12, 16, 19, 30), at(2026, 12, 16, 20, 30), now, zone)
        )
        assertEquals(listOf("Started Today 19:30"), ChatTimes.lines(at(2026, 12, 16, 19, 30), at(2026, 12, 16, 19, 30) + 5_000, now, zone))
        assertEquals(listOf("Last continued Today 20:30"), ChatTimes.lines(0, at(2026, 12, 16, 20, 30), now, zone))
        assertEquals(emptyList<String>(), ChatTimes.lines(0, 0, now, zone))
    }

    @Test
    fun simplifiedChineseWordsKeepTheSameTimesAndRules() {
        val words = ChatTimes.Words(
            today = "今天 %1\$s", yesterday = "昨天 %1\$s", started = "开始于 %1\$s", lastContinued = "上次继续于 %1\$s",
            fullPattern = "yyyy年M月d日 HH:mm", locale = java.util.Locale.SIMPLIFIED_CHINESE
        )
        assertEquals("昨天 23:59", ChatTimes.time(at(2026, 12, 15, 23, 59), now, zone, words))
        assertEquals("周日 08:00", ChatTimes.time(at(2026, 12, 13, 8, 0), now, zone, words))
        assertEquals("2026年3月3日 09:05", ChatTimes.time(at(2026, 3, 3, 9, 5), now, zone, words))
        assertEquals(
            listOf("开始于 今天 19:30", "上次继续于 今天 20:30"),
            ChatTimes.lines(at(2026, 12, 16, 19, 30), at(2026, 12, 16, 20, 30), now, zone, words)
        )
    }
}
