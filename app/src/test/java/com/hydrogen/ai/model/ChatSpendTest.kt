package com.hydrogen.ai.model

import com.hydrogen.ai.data.decode
import com.hydrogen.ai.data.ChatBackup
import com.hydrogen.ai.data.ChatBackupCodec
import com.hydrogen.ai.data.ChatBackupFile
import com.hydrogen.ai.network.PreflightValidator
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ChatSpendTest {
    private val ask = ChatMessage("q", "turn", MessageRole.USER, "Plan a trip", 1L)
    private val sample = SpendReceipt("OpenAI", input = 40, output = 30, estimatedNanoUsd = 50_020L,
        estimatedSavingNanoUsd = 300L)
    private val reply = ChatMessage("a", "turn", MessageRole.ASSISTANT, "Take the train.", 2L,
        spend = listOf(sample.copy(photoRead = true), sample))
    private val hidden = reply.copy(id = "prior", spend = listOf(SpendReceipt("OpenRouter", reportedNanoCredits = 1000)))
    private val active = reply.copy(otherVersions = listOf(MessageBranch(listOf(hidden))), versionIndex = 1)
    private val chat = Conversation("chat", "Trip", 1L, 2L, messages = listOf(ask, active))

    @Test fun currentPathOnlySeparatesUnitsAndNeverTreatsMissingAsZero() {
        val compare = hidden.copy(id = "compare", comparison = true)
        val legacy = reply.copy(id = "legacy", spend = emptyList())
        val spend = ChatSpend(chat.messages + listOf(compare, legacy))
        assertEquals(listOf("Reply 3", "Comparison 2", "Reply 1", "Photo read 1 for reply 1"), spend.rows.map { it.label })
        assertEquals(3, spend.priced)
        assertEquals(2, spend.savingsKnown)
        assertEquals("0.000100040", spend.estimated?.toPlainString())
        assertEquals("0.000001000", spend.reported?.toPlainString())
        assertEquals("0.000000600", spend.cacheDifference?.toPlainString())
        val old = ChatSpend(listOf(legacy))
        assertEquals("Provider not recorded", old.rows.single().receipt.service)
        assertNull(old.estimated)
        assertNull(old.reported)
        assertNull(old.cacheDifference)
        assertTrue(ChatSpend(listOf(ask, legacy.copy(status = MessageStatus.STREAMING))).rows.isEmpty())
    }

    @Test fun chineseLabelsKeepTheSameRowsAndNumbers() {
        val labels = ChatSpend.Labels("第 %2\$d 条回复的第 %1\$d 次读图", "对比回复 %1\$d", "回复 %1\$d", "未记录服务商",
            java.util.Locale.SIMPLIFIED_CHINESE)
        val compare = hidden.copy(id = "compare", comparison = true)
        val legacy = reply.copy(id = "legacy", spend = emptyList())
        val spend = ChatSpend(chat.messages + listOf(compare, legacy), labels)
        assertEquals(listOf("回复 3", "对比回复 2", "回复 1", "第 1 条回复的第 1 次读图"), spend.rows.map { it.label })
        assertEquals("未记录服务商", spend.rows.first().receipt.service)
        assertEquals(3, spend.priced)
    }

    @Test fun earlierRepliesUseOnlyFixedNamesNeverUntrustedLabels() {
        val old = ReplyRequestProfile.from(RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT))
        fun label(profile: ReplyRequestProfile) =
            ChatSpend(listOf(reply.copy(spend = emptyList(), requestProfile = profile))).rows.single().receipt.service
        assertEquals("Google Gemini", label(old))
        assertEquals("Provider not recorded", label(old.copy(providerLabel = "https://private.example")))
    }

    @Test fun totalsDoNotOverflowEvenInLongChats() {
        val entry = SpendReceipt("OpenRouter", reportedNanoCredits = 1_000_000_000_000_000L)
        val chat = ChatSpend(listOf(reply.copy(spend = List(10_000) { entry })))
        assertEquals("10000000000.000000000", chat.reported?.toPlainString())
    }

    @Test fun deviceRoundTripIsExactButNothingLeavesInBackupMarkdownOrRestoredBranches() {
        assertEquals(chat, Json.decodeFromString<Conversation>(Json.encodeToString(chat)))
        val plain = Json.encodeToString(ask)
        assertFalse(plain.contains("spend"))
        assertTrue(Json.decodeFromString<ChatMessage>(plain).spend.isEmpty())
        val backup = ChatBackupCodec.prepare(listOf(chat), 3L) as ChatBackupFile.Ready
        assertFalse(backup.open().bufferedReader().use { it.readText() }.contains("spend"))
        val injected = Json.encodeToString(ChatBackup(conversations = listOf(chat)))
        val restored = (ChatBackupCodec.decode(injected) as ChatBackupCodec.DecodeResult.Success).conversations.single()
        assertTrue(MessageVersions.everyMessage(restored.messages).all { it.spend.isEmpty() })
        assertNull(ChatSpend(restored.messages).estimated)
        assertFalse(ConversationMarkdownExporter.export(chat).contains(sample.service))
        assertTrue(ChatBackupCodec.prepare(listOf(chat.copy(temporary = true)), 3L) is ChatBackupFile.Failure)
    }

    @Test fun aFailedRequestHasNoCostAndStaysOnThePhone() {
        val lost = reply.copy(id = "lost", content = "", status = MessageStatus.FAILED,
            spend = listOf(SpendReceipt("OpenAI", unfinished = true)))
        val failed = chat.copy(messages = chat.messages + lost)
        val spend = ChatSpend(failed.messages)
        assertEquals(3, spend.rows.size)
        assertEquals(2, spend.priced)
        assertEquals(1, spend.unfinished)
        assertEquals("The known total is unchanged", ChatSpend(chat.messages).estimated, spend.estimated)
        assertEquals(failed, Json.decodeFromString<Conversation>(Json.encodeToString(failed)))

        val backup = (ChatBackupCodec.prepare(listOf(failed), 3L) as ChatBackupFile.Ready).open().bufferedReader().use { it.readText() }
        assertFalse(backup.contains("unfinished"))
        val restored = (ChatBackupCodec.decode(backup) as ChatBackupCodec.DecodeResult.Success).conversations.single()
        assertEquals(MessageStatus.FAILED, restored.messages.last().status)
        assertEquals(0, ChatSpend(restored.messages).unfinished)
    }

    @Test fun aChatSavedBeforeFailedRequestsWereKeptStillOpens() {
        val receipt = "{\"service\":\"OpenAI\",\"photoRead\":true,\"input\":5,\"estimatedNanoUsd\":7}"
        val old = Json.encodeToString(reply.copy(status = MessageStatus.FAILED, spend = emptyList(),
            error = ProviderError(ProviderErrorCategory.NETWORK_TIMEOUT, userMessage = "Lost", lastStep = RequestStep.SENT)))
            .dropLast(1) + ",\"spend\":[$receipt]}"
        val message = Json.decodeFromString<ChatMessage>(old)
        assertEquals(listOf(SpendReceipt("OpenAI", photoRead = true, input = 5, estimatedNanoUsd = 7L)), message.spend)
        assertEquals("Nothing is claimed about an old failure", 0, ChatSpend(listOf(message)).unfinished)
        assertEquals(0, PhotoJobCost.unpricedRequests(listOf(message)))
    }

    @Test fun neitherBranchNorDispatchInheritsReceiptsOrHiddenVersions() {
        var id = 0
        val branch = ConversationBranch.branchAt(chat, active.id, "branch", 4L) { (++id).toString() }!!
        assertTrue(branch.messages.all { it.spend.isEmpty() && it.otherVersions.isEmpty() })
        val next = ask.copy(id = "later", content = "Where?")
        val history = PreflightValidator.assess(chat.messages + next, RelayConfig()).dispatchMessages
        assertEquals(listOf(ask.content, active.content, next.content), history.map { it.content })
        assertTrue(history.all { it.spend.isEmpty() && it.otherVersions.isEmpty() })
        assertEquals(2, chat.messages.last().spend.size)
    }
}
