package com.hydrogen.ai.model

import java.time.Instant
import java.time.ZoneId

/** How far back the Usage page counts. [days] includes today; null means everything. */
internal enum class UsageRange(val days: Long?) {
    WEEK(7), MONTH(30), ALL(null);

    /** The first moment that counts, at midnight where the phone is, or null for everything. */
    fun since(nowEpochMs: Long, zone: ZoneId): Long? = days?.let {
        Instant.ofEpochMilli(nowEpochMs).atZone(zone).toLocalDate().minusDays(it - 1).atStartOfDay(zone).toInstant().toEpochMilli()
    }
}

/**
 * Spend across the saved chats. Every figure comes from [ChatSpend], the same rows that Chat info shows, so the whole
 * always equals its chats. Temporary chats are never saved, so they don't count.
 */
internal class Usage(chats: List<Conversation>, private val since: Long?, labels: ChatSpend.Labels = ChatSpend.Labels()) {
    /** [id] is a chat, or a service and model together. */
    class Part(val id: String, val name: String, val service: String?, val spend: ChatSpend)

    private val saved = chats.filterNot { it.temporary }
    private fun counts(message: ChatMessage) = message.role == MessageRole.ASSISTANT && (since == null || message.createdAtEpochMs >= since)
    private val replies = saved.associate { chat -> chat.id to chat.messages.filter(::counts) }

    val total = ChatSpend(replies.values.flatten(), labels)
    /** Replies that were edited away or regenerated. Chat info leaves them out, but they were paid for too. */
    val earlier = ChatSpend(saved.flatMap { chat ->
        chat.messages.flatMap { message -> message.otherVersions.flatMap { MessageVersions.everyMessage(it.messages) } }.filter(::counts)
    }, labels)

    val chats = saved.mapNotNull { chat ->
        Part(chat.id, chat.title, null, ChatSpend(replies.getValue(chat.id), labels)).takeIf { it.spend.rows.isNotEmpty() }
    }.sortedWith(mostFirst)

    val models = replies.values.flatten().groupBy { reply ->
        val service = ChatSpend(listOf(reply), labels).rows.firstOrNull()?.receipt?.service
        service to reply.modelId
    }.mapNotNull { (key, messages) ->
        val (service, model) = key
        if (service == null) null
        else Part("$service\n$model", ModelDisplayName.of(model), service, ChatSpend(messages, labels))
    }.sortedWith(mostFirst)

    private companion object {
        val mostFirst: Comparator<Part> = compareByDescending<Part> { it.spend.estimated ?: java.math.BigDecimal.ZERO }
            .thenByDescending { it.spend.reported ?: java.math.BigDecimal.ZERO }
            .thenByDescending { it.spend.rows.size }
            .thenBy { it.name }
    }
}
