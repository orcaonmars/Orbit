package com.hydrogen.ai.model

import android.content.res.Resources
import com.hydrogen.ai.model.PrivacyPhrase.*
import java.net.URI

/** Everything the Privacy & data page needs to describe what Pagoda keeps and what it sends. */
data class PrivacyFacts(
    val route: ProviderRoute,
    /** The base URL Pagoda actually sends chats to (RelayConfig.effectiveBaseUrl). */
    val endpointUrl: String,
    val companionPaired: Boolean,
    val chatCount: Int,
    val memoryCount: Int,
    val memoryEnabled: Boolean,
    val savedPromptCount: Int,
    /** Whether Personal has saved details to disclose, not this chat’s sharing choice. */
    val hasPersonalProfile: Boolean = false,
    /** A Pagoda Desktop pairing is saved on this phone (the newer link, separate from [companionPaired]). */
    val desktopPaired: Boolean = false,
    val toolServers: Int = 0,
    /** Chosen chats are kept the same on the paired PC. */
    val chatSync: Boolean = false,
    /** A folder for online backups is set up. */
    val onlineBackup: Boolean = false,
    /** At least one scheduled prompt is on. */
    val scheduledPrompts: Boolean = false,
    val onDeviceModelChosen: Boolean = false
)

data class PrivacySection(val title: String, val lines: List<String>)

/** Where chat messages end up, from most private to least. */
enum class MessageDestination { NOWHERE, THIS_DEVICE, PAIRED_PC, EMULATOR_HOST, LOCAL_NETWORK, INTERNET }

/**
 * Plain-language text for the Privacy & data page. Pure Kotlin so every sentence is unit-tested: the page must
 * never say messages stay on the phone: a loopback address can be a USB port forward to the PC.
 */
object PrivacySummary {

    /** Lower-case host of [url], without IPv6 brackets, or null when it can't be parsed. */
    fun hostOf(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null
        val withScheme = if ("://" in trimmed) trimmed else "http://$trimmed"
        val host = runCatching { URI(withScheme).host }.getOrNull() ?: return null
        return host.lowercase().trim('[', ']').ifBlank { null }
    }

    fun destinationOf(route: ProviderRoute, endpointUrl: String): MessageDestination {
        if (route == ProviderRoute.LOCAL_OFFLINE) return MessageDestination.NOWHERE
        if (route == ProviderRoute.PC_MODEL) return if (PcServer.ofUrl(endpointUrl) == null) MessageDestination.NOWHERE else MessageDestination.PAIRED_PC
        val host = hostOf(endpointUrl) ?: return MessageDestination.NOWHERE
        return when {
            isLoopback(host) -> MessageDestination.THIS_DEVICE
            host == LocalServerPresets.EMULATOR_HOST && LocalServerPresets.isLocalHost(host) -> MessageDestination.EMULATOR_HOST
            isPrivateNetwork(host) -> MessageDestination.LOCAL_NETWORK
            else -> MessageDestination.INTERNET
        }
    }

    fun sections(facts: PrivacyFacts, resources: Resources? = null): List<PrivacySection> {
        val text = PrivacyCardText(resources)
        return listOf(
            PrivacySection(text(DEST_TITLE), messageLines(facts, text)),
            PrivacySection(text(STORE_TITLE), storedLines(facts, text)),
            PrivacySection(text(PC_TITLE), pcLines(facts, text)),
            PrivacySection(text(MIC_TITLE), listOf(text(MIC_VISIBLE), text(MIC_RECOGNIZER), text(MIC_LIVE), text(MIC_DRAFT))),
            PrivacySection(text(TRACKING_TITLE), listOfNotNull(
                text(NO_TRACKING), text(UPDATES), text(MODEL_BROWSER), text(NO_BACKUP),
                if (facts.onlineBackup) text(ONLINE_BACKUP) else null
            ))
        )
    }

    /** Plain text of the same sections. */
    fun asText(facts: PrivacyFacts, resources: Resources? = null): String =
        sections(facts, resources).joinToString("\n\n") { section ->
            section.title + "\n" + section.lines.joinToString("\n") { "- $it" }
        }

    private fun messageLines(facts: PrivacyFacts, text: PrivacyCardText): List<String> {
        if (facts.route == ProviderRoute.LOCAL_OFFLINE && facts.onDeviceModelChosen) return listOf(text(ON_DEVICE_CHAT))
        val host = hostOf(facts.endpointUrl)
        val destination = destinationOf(facts.route, facts.endpointUrl)
        val first = when (destination) {
            MessageDestination.NOWHERE -> text(if (facts.route == ProviderRoute.LOCAL_OFFLINE) NO_DEVICE else NO_PROVIDER)
            MessageDestination.THIS_DEVICE -> text(DEST_PHONE, host.orEmpty())
            MessageDestination.PAIRED_PC -> text(DEST_PC)
            MessageDestination.EMULATOR_HOST -> text(DEST_EMULATOR)
            MessageDestination.LOCAL_NETWORK -> {
                val warning = when {
                    LocalServerPresets.isWifiServer(facts.endpointUrl) -> text(HTTP_NO_KEY)
                    facts.endpointUrl.trim().lowercase().startsWith("http://") -> text(HTTP_WARNING)
                    else -> null
                }
                listOfNotNull(text(DEST_LAN, host.orEmpty()), warning).joinToString(" ")
            }
            MessageDestination.INTERNET -> text(
                if (facts.route == ProviderRoute.GOOGLE_AI_STUDIO_DIRECT) DEST_GOOGLE else DEST_INTERNET,
                host.orEmpty()
            )
        }
        if (destination == MessageDestination.NOWHERE) return listOf(first)
        val memory = when {
            facts.memoryCount == 0 -> null
            !facts.memoryEnabled -> text(MEMORY_OFF)
            facts.memoryCount == 1 -> text(MEMORY_SINGLE)
            else -> text(MEMORY_MANY, facts.memoryCount)
        }
        return listOfNotNull(first, text(CURRENT_ONLY), memory, if (facts.hasPersonalProfile) text(PROFILE_SENT) else null,
            if (facts.toolServers > 0) text(TOOLS_SENT) else null, if (facts.scheduledPrompts) text(SCHEDULED) else null)
    }

    private fun storedLines(facts: PrivacyFacts, text: PrivacyCardText): List<String> {
        val memory = when (facts.memoryCount) {
            0 -> text(NO_NOTES)
            1 -> text(ONE_NOTE)
            else -> text(MANY_NOTES, facts.memoryCount)
        }
        return listOfNotNull(
            when (facts.chatCount) {
                0 -> text(NO_CHATS)
                1 -> text(CHAT_ONE)
                else -> text(CHAT_MANY, facts.chatCount)
            },
            text(if (facts.memoryEnabled) NOTE_ON else NOTE_OFF, memory),
            when (facts.savedPromptCount) {
                0 -> text(NO_PROMPTS)
                1 -> text(ONE_PROMPT)
                else -> text(MANY_PROMPTS, facts.savedPromptCount)
            },
            if (facts.hasPersonalProfile) text(PROFILE_LOCAL) else null,
            text(DRAFTS), text(KEYS), if (facts.toolServers > 0) text(TOOLS_KEPT) else null
        )
    }

    private fun pcLines(facts: PrivacyFacts, text: PrivacyCardText): List<String> {
        if (!facts.companionPaired && !facts.desktopPaired) return listOf(text(PC_NONE))
        return listOfNotNull(if (facts.desktopPaired) text(if (facts.chatSync) PC_SYNC else PC_DESKTOP) else null,
            if (facts.companionPaired) text(PC_FILE) else null, text(PC_APPROVE))
    }

    private fun isLoopback(host: String): Boolean =
        host == "localhost" || host.endsWith(".localhost") || host == "::1" || host == "0:0:0:0:0:0:0:1" ||
            host.startsWith("127.")

    private fun isPrivateNetwork(host: String): Boolean {
        if (host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home.arpa")) return true
        val parts = host.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        return octets[0] == 10 ||
            (octets[0] == 192 && octets[1] == 168) ||
            (octets[0] == 172 && octets[1] in 16..31) ||
            (octets[0] == 169 && octets[1] == 254) ||
            // Pagoda also accepts plain http here (some routers and private networks between your devices use it).
            (octets[0] == 100 && octets[1] in 64..127)
    }
}
