package com.hydrogen.ai.model

import kotlinx.serialization.Serializable

/** The exact saved chat and visible message from which this copy was made. */
@Serializable
data class ConversationForkOrigin(val chatId: String, val messageId: String)

/**
 * "Branch from here": a new chat that holds a copy of another chat up to one message, so you can take the
 * conversation in a different direction without losing the original. The copy never shares message ids with
 * the source and leaves out anything still in flight.
 */
object ConversationBranch {
    const val MAX_TITLE = 60

    private val IN_FLIGHT = setOf(MessageStatus.STAGED, MessageStatus.DISPATCHED, MessageStatus.STREAMING)
    private val NUMBERED = Regex("""^(.*) \(branch(?: (\d+))?\)$""")

    /** New chat holding [source]'s messages up to and including [messageId]; null when it is not in [source]. */
    fun branchAt(
        source: Conversation,
        messageId: String,
        newConversationId: String,
        nowMs: Long,
        newId: () -> String
    ): Conversation? {
        if (source.temporary) return null
        val index = source.messages.indexOfFirst { it.id == messageId }
        if (index < 0 || source.messages[index].comparison) return null
        return copyPrefix(source, source.messages.take(index + 1), messageId, newConversationId, nowMs, newId)
    }

    /** A visible, settled message with something to carry forward. Never start from a pending approval or empty error card. */
    fun canFork(message: ChatMessage): Boolean = message.role != MessageRole.SYSTEM &&
        !unsettled(message) && (!message.comparison || message.role == MessageRole.ASSISTANT && message.status == MessageStatus.COMPLETED) &&
        (message.content.isNotBlank() || message.attachments.isNotEmpty() || message.missingFiles.isNotEmpty() ||
            (message.status == MessageStatus.COMPLETED && message.turnMetadata?.toolCalls?.any { it.answered } == true))

    internal fun unsettled(message: ChatMessage): Boolean = message.status in IN_FLIGHT || message.hasSideEffectsInProgress ||
        // A request that was not answered can still be forwarded to a provider as a bare function call.
        message.turnMetadata?.toolCalls.orEmpty().any { !it.answered }

    /** Forking from the selected comparison makes that answer the conversation's answer. Other comparisons stay reading-only. */
    fun forkAt(
        source: Conversation,
        messageId: String,
        newConversationId: String,
        nowMs: Long,
        newId: () -> String
    ): Conversation? {
        if (source.temporary || source.id == newConversationId) return null
        val index = source.messages.indexOfFirst { it.id == messageId }
        val selected = source.messages.getOrNull(index) ?: return null
        if (!canFork(selected)) return null
        val prefix = if (selected.comparison) {
            if (selected.role != MessageRole.ASSISTANT || selected.status != MessageStatus.COMPLETED) return null
            val question = source.messages.take(index).indexOfLast { it.role == MessageRole.USER }
            if (question < 0 || !canFork(source.messages[question])) return null
            source.messages.take(question + 1) + selected.copy(comparison = false)
        } else source.messages.take(index + 1)
        // Don't turn a running or possibly incomplete side effect into a settled, reusable conversation.
        if (prefix.any(::unsettled)) return null
        return copyPrefix(source, prefix, messageId, newConversationId, nowMs, newId)
    }

    private fun copyPrefix(
        source: Conversation,
        prefix: List<ChatMessage>,
        messageId: String,
        newConversationId: String,
        nowMs: Long,
        newId: () -> String
    ): Conversation? {
        // Only the versions on screen come along; the new chat starts with one version of every turn.
        val messages = MessageVersions.shownOnly(prefix)
            .filterNot { it.status in IN_FLIGHT }
            .map { message ->
                message.copy(id = newId(), correlationId = newId(), hasSideEffectsInProgress = false,
                    spend = emptyList(), requestProfile = null, photoCoverage = null,
                    turnMetadata = message.turnMetadata?.let { metadata ->
                        metadata.copy(thoughtSignature = null, toolCalls = metadata.toolCalls.map {
                            it.copy(id = newId(), thoughtSignature = null, chatSignatures = emptyMap())
                        })
                    })
            }
        if (messages.isEmpty()) return null
        return Conversation(
            id = newConversationId,
            title = branchTitle(source.title),
            createdAtEpochMs = nowMs,
            updatedAtEpochMs = nowMs,
            modelId = source.modelId,
            route = source.route,
            messages = messages,
            systemPrompt = source.systemPrompt,
            pinned = false,
            // A branch stays in the same project, and starts out in the list even if its source was archived.
            projectId = source.projectId,
            preferredConnection = source.preferredConnection,
            costCapNanoUsd = source.costCapNanoUsd,
            forkOrigin = ConversationForkOrigin(source.id, messageId)
        )
    }

    /** Siblings use distinct starting titles, even when they were forked from the same message. */
    fun availableTitle(sourceTitle: String, titles: Set<String>): String {
        var title = branchTitle(sourceTitle)
        while (title in titles) title = branchTitle(title)
        return title
    }

    /** "Trip ideas" -> "Trip ideas (branch)" -> "Trip ideas (branch 2)" -> "Trip ideas (branch 3)". */
    fun branchTitle(title: String): String {
        val trimmed = title.trim()
        val match = NUMBERED.matchEntire(trimmed)
        val base = (match?.groupValues?.get(1) ?: trimmed).trim().ifEmpty { "New chat" }
        val suffix = when {
            match == null -> " (branch)"
            else -> " (branch ${match.groupValues[2].toBigIntegerOrNull()?.add(java.math.BigInteger.ONE)?.toString()?.takeIf { it.length <= 30 } ?: "2"})"
        }
        if (base.length + suffix.length <= MAX_TITLE) return base + suffix
        val limit = (MAX_TITLE - suffix.length - 1).coerceAtLeast(0)
        var cut = limit.coerceAtMost(base.length)
        if (cut > 0 && cut < base.length && Character.isHighSurrogate(base[cut - 1])) cut--
        return base.take(cut).trimEnd() + "\u2026" + suffix
    }
}
