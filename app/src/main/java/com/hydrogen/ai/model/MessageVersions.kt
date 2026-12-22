package com.hydrogen.ai.model

import kotlinx.serialization.Serializable

/** One version of a turn: the message at that spot and everything that followed it. */
@Serializable
data class MessageBranch(val messages: List<ChatMessage> = emptyList())

/**
 * Versions of a turn, behind the "< 2 / 3 >" control (docs/ORBIT_DESIGN.md, "Branches"). Editing a sent message or
 * regenerating the latest reply keeps what was there as an earlier version instead of throwing it away.
 *
 * A chat's message list is always the path being shown. The first message of a turn that has versions carries the
 * hidden ones in [ChatMessage.otherVersions] (each holds that message and everything after it) and its own place
 * among them in [ChatMessage.versionIndex], so the numbering never changes as you flip back and forth.
 */
object MessageVersions {

    /** How many versions the turn starting with [message] has; 1 when it was never edited or regenerated. */
    fun count(message: ChatMessage): Int = validOtherVersions(message).size + 1

    /** Which version [message] is, from 0, clamped so a damaged index can never point outside the list. */
    fun position(message: ChatMessage): Int = shownSlot(message)

    /**
     * [messages] up to [index], then [newFirst] as the newest version of that turn. What was shown from [index] on is
     * kept as an earlier version. The caller adds whatever follows [newFirst], such as the reply on its way.
     */
    fun addVersion(messages: List<ChatMessage>, index: Int, newFirst: ChatMessage): List<ChatMessage> {
        require(index in messages.indices) { "No message at $index" }
        val all = allVersions(messages, index)
        return messages.take(index) + newFirst.copy(otherVersions = all, versionIndex = all.size)
    }

    /**
     * Like [addVersion], but the messages after [index] stay with [newFirst]. The old message is kept alone, for a
     * retry in the middle of a chat that must not hide what was said later.
     */
    fun addVersionKeepingRest(messages: List<ChatMessage>, index: Int, newFirst: ChatMessage): List<ChatMessage> {
        require(index in messages.indices) { "No message at $index" }
        return addVersion(messages.take(index + 1), index, newFirst) + messages.drop(index + 1)
    }

    /** Shows version [target] (from 0) of the turn starting at [index]. Returns [messages] itself when nothing changes. */
    fun switchTo(messages: List<ChatMessage>, index: Int, target: Int): List<ChatMessage> {
        if (index !in messages.indices) return messages
        val first = messages[index]
        val valid = validOtherVersions(first)
        if (valid.isEmpty() || target !in 0..valid.size || target == shownSlot(first)) {
            return messages
        }
        val all = allVersions(messages, index)
        val chosen = all[target].messages
        if (chosen.isEmpty()) return messages
        val rest = all.filterIndexed { i, _ -> i != target }
        return messages.take(index) + chosen.first().copy(otherVersions = rest, versionIndex = target) + chosen.drop(1)
    }

    /**
     * [messages] switched to show a message that fits [wanted], preferring what is shown already and then newer turns.
     * Null when no version holds one.
     */
    fun revealing(messages: List<ChatMessage>, wanted: (ChatMessage) -> Boolean): List<ChatMessage>? {
        if (messages.any(wanted)) return messages
        for (index in messages.indices.reversed()) {
            for (target in count(messages[index]) - 1 downTo 0) {
                val switched = switchTo(messages, index, target)
                if (switched === messages) continue
                // A stored version is always a smaller tree than the one around it, so this ends.
                val stored = switched.drop(index).let { listOf(it.first().withoutVersions()) + it.drop(1) }
                val found = revealing(stored, wanted) ?: continue
                return switched.take(index + 1) + found.drop(1)
            }
        }
        return null
    }

    /** Every message, hidden versions included, for questions like "does any message still use this file". */
    fun everyMessage(messages: List<ChatMessage>): Sequence<ChatMessage> = sequence {
        for (message in messages) {
            yield(message)
            for (version in message.otherVersions) yieldAll(everyMessage(version.messages))
        }
    }

    /**
     * [transform] applied to every message, hidden versions included, keeping each turn's versions in place.
     * [transform] works on one message's own fields; its versions are rebuilt from the transformed copies.
     */
    fun mapEvery(messages: List<ChatMessage>, transform: (ChatMessage) -> ChatMessage): List<ChatMessage> =
        messages.map { message ->
            val mapped = transform(message)
            if (message.otherVersions.isEmpty()) {
                mapped
            } else {
                mapped.copy(
                    otherVersions = message.otherVersions.map { MessageBranch(mapEvery(it.messages, transform)) },
                    versionIndex = message.versionIndex
                )
            }
        }

    /** The path being shown with every hidden version left out, for copies that should hold only what you see. */
    fun shownOnly(messages: List<ChatMessage>): List<ChatMessage> = messages.map { it.withoutVersions() }

    /** All versions of the turn starting at [index], in order, with the shown one in its place. */
    private fun allVersions(messages: List<ChatMessage>, index: Int): List<MessageBranch> {
        val first = messages[index]
        val valid = validOtherVersions(first)
        val shown = MessageBranch(listOf(first.withoutVersions()) + messages.drop(index + 1))
        return valid.toMutableList().apply { add(shownSlot(first), shown) }
    }

    /** Hidden versions that still hold a message; an empty one (damaged storage) can't be shown, so it is skipped. */
    private fun validOtherVersions(message: ChatMessage): List<MessageBranch> =
        message.otherVersions.filter { it.messages.isNotEmpty() }

    /**
     * Where the shown version sits among [validOtherVersions]. [ChatMessage.versionIndex] counts every stored branch,
     * so empty ones before it are subtracted; otherwise skipping them would reorder the versions around the shown one.
     */
    private fun shownSlot(message: ChatMessage): Int {
        val stored = message.versionIndex.coerceIn(0, message.otherVersions.size)
        return stored - message.otherVersions.take(stored).count { it.messages.isEmpty() }
    }

    private fun ChatMessage.withoutVersions(): ChatMessage =
        if (otherVersions.isEmpty() && versionIndex == 0) this else copy(otherVersions = emptyList(), versionIndex = 0)
}
