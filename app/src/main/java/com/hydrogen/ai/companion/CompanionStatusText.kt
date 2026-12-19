package com.hydrogen.ai.companion

import android.content.res.Resources
import com.hydrogen.ai.R
import java.util.Locale

/**
 * Plain-language wording for the PC file sharing status card, kept pure so it can be unit-tested.
 *
 * The raw health and session fields stay available through [technicalLines], which the sheet shows under
 * "Technical details" for support. Nothing here ever includes key material.
 */
object CompanionStatusText {

    fun headline(paired: Boolean, resources: Resources? = null): String = if (paired) copy(resources, R.string.locale_paired_with_your_pc, "Paired with your PC") else copy(resources, R.string.locale_not_paired_yet, "Not paired yet")

    /**
     * Shown when the PC can't be reached at all, instead of the raw socket error. A loopback address only reaches the
     * PC from the emulator or over USB (adb reverse), so a phone gets pointed at Wi-Fi mode.
     */
    fun unreachable(loopback: Boolean): String = if (loopback) {
        "Can't reach your PC. This address only works over USB. To connect over Wi-Fi, turn on Wi-Fi mode on your PC " +
            "and tap Pair again."
    } else {
        "Can't reach your PC. Check that your PC is sharing files and the address is right, then tap Check connection."
    }

    /**
     * Short sentences about the connection. Empty before the first check of an unpaired phone, and when the PC
     * no longer knows a paired phone (the error message explains that case).
     */
    fun summary(paired: Boolean, health: CompanionHealthSnapshot?, resources: Resources? = null): List<String> {
        if (health == null) {
            return if (paired) listOf(copy(resources, R.string.locale_not_checked_yet_tap_check_connection, "Not checked yet. Tap Check connection.")) else emptyList()
        }
        if (!paired) return listOf(copy(resources, R.string.locale_your_pc_is_reachable_pair_it_below_to, "Your PC is reachable. Pair it below to connect."))
        if (!health.status.equals("paired", ignoreCase = true)) return emptyList()
        return listOf(
            copy(resources, R.string.locale_connected_to_your_pc, "Connected to your PC."),
            if (health.workEnabled) {
                if (health.allowlistRootCount == 1) copy(resources, R.string.locale_orbit_can_ask_to_look_inside_1_shared, "Orbit can ask to look inside 1 shared folder, read-only.")
                else copy(resources, R.string.locale_orbit_can_ask_to_look_inside_shared_folders, "Orbit can ask to look inside %1\$d shared folders, read-only.", health.allowlistRootCount)
            } else if (health.allowlistRootCount > 0) {
                copy(resources, R.string.locale_file_sharing_is_off_on_your_pc_turn, "File sharing is off on your PC. Turn it on there.")
            } else {
                copy(resources, R.string.locale_no_folders_are_shared_yet_share_one_on, "No folders are shared yet. Share one on your PC.")
            }
        )
    }

    /** What the PC promises, or null when it does not report the protections Orbit relies on (see [safetyWarning]). */
    fun safetyNote(health: CompanionHealthSnapshot?, resources: Resources? = null): String? =
        if (health != null && isProtected(health)) {
            copy(resources, R.string.locale_encrypted_end_to_end_every_request_needs_your, "Encrypted end to end. Every request needs your approval on the PC.")
        } else {
            null
        }

    /** A warning when a reachable PC does not report encryption and per-request approval; null otherwise. */
    fun safetyWarning(health: CompanionHealthSnapshot?, resources: Resources? = null): String? =
        if (health != null && !isProtected(health)) {
            copy(resources, R.string.locale_this_pc_doesn_t_report_encryption_and_per, "This PC doesn't report encryption and per-request approval. Only pair with your own PC.")
        } else {
            null
        }

    /**
     * One plain sentence for a Work request's approval state. Every state that did not run says so, and none
     * suggests the phone can approve: approval only ever happens in PC file sharing on the PC.
     */
    fun approvalLine(status: String, waiting: Boolean, resources: Resources? = null): String {
        val normalized = status.trim().uppercase()
        return when (normalized) {
            "PENDING" -> if (waiting) {
                copy(resources, R.string.locale_waiting_for_explicit_approval_on_your_pc_approve, "Waiting for explicit approval on your PC… Approve or deny it there; nothing runs yet.")
            } else {
                copy(resources, R.string.locale_waiting_for_explicit_approval_on_your_pc_nothing, "Waiting for explicit approval on your PC. Nothing runs until you approve it there.")
            }
            "APPROVED" -> copy(resources, R.string.locale_approved_on_your_pc_run_it_when_you, "Approved on your PC. Run it when you're ready.")
            "CONSUMED" -> copy(resources, R.string.locale_approved_and_used_the_task_below_has_the, "Approved and used. The task below has the result.")
            "DENIED" -> copy(resources, R.string.locale_denied_on_your_pc_nothing_ran_you_can, "Denied on your PC. Nothing ran. You can request it again above.")
            "EXPIRED" -> copy(resources, R.string.locale_request_expired_before_you_approved_it_on_your, "Request expired before you approved it on your PC. Nothing ran. You can request it again above.")
            "DISCONNECTED" -> copy(resources, R.string.locale_disconnected_from_your_pc_nothing_ran_reconnect_on, "Disconnected from your PC. Nothing ran. Reconnect on your PC and tap Check connection.")
            "REVOKED" -> copy(resources, R.string.locale_withdrawn_on_your_pc_nothing_ran_you_can, "Withdrawn on your PC. Nothing ran. You can request it again above.")
            "" -> copy(resources, R.string.locale_status_on_your_pc_is_unavailable_tap_check, "Status on your PC is unavailable. Tap Check connection.")
            else -> copy(resources, R.string.ui_status_on_your_pc, "Status on your PC: %1\$s.", normalized.lowercase())
        }
    }

    /** Short plain status for a Work task, e.g. "Running on your PC (40%)". */
    fun taskLine(status: String, progressPercent: Int, resources: Resources? = null): String {
        val normalized = status.trim().uppercase()
        return when (normalized) {
            "PENDING" -> copy(resources, R.string.locale_pending_on_your_pc, "Pending on your PC")
            "QUEUED" -> copy(resources, R.string.locale_queued_on_your_pc, "Queued on your PC")
            "RUNNING" -> copy(resources, R.string.locale_running_on_your_pc, "Running on your PC (%1\$d%%)", progressPercent.coerceIn(0, 100))
            "COMPLETED" -> copy(resources, R.string.studio_settings_done, "Done")
            "DENIED" -> copy(resources, R.string.locale_denied_on_your_pc_nothing_ran, "Denied on your PC. Nothing ran.")
            "EXPIRED" -> copy(resources, R.string.locale_expired_before_finishing, "Expired before finishing")
            "DISCONNECTED" -> copy(resources, R.string.locale_disconnected_from_your_pc_tap_check_connection, "Disconnected from your PC. Tap Check connection.")
            "FAILED" -> copy(resources, R.string.locale_didn_t_finish, "Didn't finish")
            "CANCELLED" -> copy(resources, R.string.locale_cancelled, "Cancelled")
            "" -> copy(resources, R.string.locale_status_unavailable, "Status unavailable")
            else -> normalized.lowercase().replaceFirstChar { it.uppercase() }
        }
    }

    /** Raw fields for "Technical details". */
    fun technicalLines(session: CompanionSession?, health: CompanionHealthSnapshot?): List<String> = buildList {
        if (health != null) {
            add("Service: ${health.service} v${health.version} (${health.status})")
            add(
                "Shared folders: ${health.allowlistRootCount}, PC work: ${if (health.workEnabled) "on" else "off"}" +
                    ", Paired phones: ${health.pairedDeviceCount}"
            )
            add("Approval required: ${health.approvalRequired}")
            val caps = health.capabilities
            val features = listOf(
                "pairing" to caps.devicePairing,
                "encryption" to caps.encryptedTransport,
                "approvals" to caps.explicitApprovals,
                "folder allowlist" to caps.pathAllowlist,
                "remote file read" to caps.remoteFileRead,
                "remote commands" to caps.remoteCommandExecution,
                "task management" to caps.remoteTaskManagement
            )
            add("Offers: " + features.filter { it.second }.joinToString { it.first }.ifEmpty { "none" })
            add("Turned off: " + features.filterNot { it.second }.joinToString { it.first }.ifEmpty { "none" })
        }
        if (session != null) {
            add("This phone: ${session.deviceName} (${session.deviceId})")
            add("Key ID: ${session.keyId}, ${session.encryptedTransport}")
            add("Address: ${session.baseUrl}")
        }
    }

    private fun isProtected(health: CompanionHealthSnapshot): Boolean =
        health.capabilities.encryptedTransport && health.capabilities.explicitApprovals && health.approvalRequired

    private fun copy(resources: Resources?, id: Int, english: String, vararg args: Any): String =
        resources?.getString(id, *args) ?: if (args.isEmpty()) english else String.format(Locale.ROOT, english, *args)
}
