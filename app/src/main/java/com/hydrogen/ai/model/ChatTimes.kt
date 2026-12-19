package com.hydrogen.ai.model

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** "Started" and "Last continued" for chat info and the chat list. Missing or impossible times are left out. */
object ChatTimes {
    private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

    /** The words and date pattern for one interface language. The defaults are the English copy. */
    data class Words(
        val today: String = "Today %1\$s",
        val yesterday: String = "Yesterday %1\$s",
        val started: String = "Started %1\$s",
        val lastContinued: String = "Last continued %1\$s",
        val fullPattern: String = "d MMM yyyy, HH:mm",
        val locale: Locale = Locale.ENGLISH
    )

    /** "Today 09:05", "Yesterday 21:30", "Mon 09:05" within the week, else "3 Dec 2026, 09:05". */
    fun time(atEpochMs: Long, nowEpochMs: Long, zone: ZoneId = ZoneId.systemDefault(), words: Words = Words()): String {
        val at = Instant.ofEpochMilli(atEpochMs).atZone(zone)
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(at.toLocalDate(), today)
        return when {
            days == 0L -> String.format(words.locale, words.today, clock.format(at))
            days == 1L -> String.format(words.locale, words.yesterday, clock.format(at))
            days in 2..5 -> DateTimeFormatter.ofPattern("EEE HH:mm", words.locale).format(at)
            else -> DateTimeFormatter.ofPattern(words.fullPattern, words.locale).format(at)
        }
    }

    fun lines(
        createdAtEpochMs: Long,
        updatedAtEpochMs: Long,
        nowEpochMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        words: Words = Words()
    ): List<String> =
        buildList {
            val started = createdAtEpochMs > 0
            if (started) add(String.format(words.locale, words.started, time(createdAtEpochMs, nowEpochMs, zone, words)))
            if (updatedAtEpochMs > 0 && (!started || updatedAtEpochMs - createdAtEpochMs >= 60_000)) {
                add(String.format(words.locale, words.lastContinued, time(updatedAtEpochMs, nowEpochMs, zone, words)))
            }
        }

    fun lines(chat: Conversation, nowEpochMs: Long, zone: ZoneId = ZoneId.systemDefault(), words: Words = Words()): List<String> =
        lines(chat.createdAtEpochMs, chat.updatedAtEpochMs, nowEpochMs, zone, words)
}
