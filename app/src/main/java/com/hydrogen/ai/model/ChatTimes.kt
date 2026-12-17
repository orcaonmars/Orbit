package com.hydrogen.ai.model

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** "Started" and "Last continued" for chat info and the chat list. Missing or impossible times are left out. */
object ChatTimes {
    private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
    private val weekday = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.ENGLISH)
    private val full = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH)

    /** "Today 09:05", "Yesterday 21:30", "Mon 09:05" within the week, else "3 Dec 2026, 09:05". */
    fun time(atEpochMs: Long, nowEpochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val at = Instant.ofEpochMilli(atEpochMs).atZone(zone)
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(at.toLocalDate(), today)
        return when {
            days == 0L -> "Today " + clock.format(at)
            days == 1L -> "Yesterday " + clock.format(at)
            days in 2..5 -> weekday.format(at)
            else -> full.format(at)
        }
    }

    fun lines(createdAtEpochMs: Long, updatedAtEpochMs: Long, nowEpochMs: Long, zone: ZoneId = ZoneId.systemDefault()): List<String> =
        buildList {
            val started = createdAtEpochMs > 0
            if (started) add("Started " + time(createdAtEpochMs, nowEpochMs, zone))
            if (updatedAtEpochMs > 0 && (!started || updatedAtEpochMs - createdAtEpochMs >= 60_000)) {
                add("Last continued " + time(updatedAtEpochMs, nowEpochMs, zone))
            }
        }

    fun lines(chat: Conversation, nowEpochMs: Long, zone: ZoneId = ZoneId.systemDefault()): List<String> =
        lines(chat.createdAtEpochMs, chat.updatedAtEpochMs, nowEpochMs, zone)
}
