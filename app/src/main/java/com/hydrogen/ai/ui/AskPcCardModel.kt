package com.hydrogen.ai.ui

import android.content.res.Resources
import com.hydrogen.ai.R
import com.hydrogen.ai.companion.CompanionPathHelper
import com.hydrogen.ai.companion.AskPcProposals

/** The one button an "Ask your PC" card can show. None of them approves anything: that only happens on the PC. */
enum class AskPcCardAction { OPEN_COMPANION, SEND, SEND_AGAIN, CHECK_APPROVAL, RUN, CHECK_TASK, ADD_RESULT }

internal sealed interface PcCardText {
    fun text(resources: Resources): String

    data class Resource(val id: Int, val detail: String? = null) : PcCardText {
        override fun text(resources: Resources): String =
            if (detail == null) resources.getString(id) else resources.getString(id, detail)
    }

    /** The paired computer’s diagnostic is opaque; it is never matched or reinterpreted. */
    data class Raw(val value: String) : PcCardText {
        override fun text(resources: Resources): String = value
    }
}

internal fun pcErrorCopy(text: String): PcCardText = when (AskPcProposals.ownedRefusal(text)) {
    AskPcProposals.Refusal.SUGGESTIONS_FULL -> PcCardText.Resource(R.string.ui_3_suggestions_are_already_waiting_on_your_pc_approve)
    AskPcProposals.Refusal.REQUESTS_FULL -> PcCardText.Resource(R.string.ui_5_requests_are_already_waiting_on_your_pc_approve)
    AskPcProposals.Refusal.ACTION_NOT_ALLOWED -> PcCardText.Resource(R.string.ui_your_pc_only_lets_ai_suggestions_preview_a_file)
    AskPcProposals.Refusal.PAUSED -> PcCardText.Resource(R.string.ui_your_pc_has_paused_new_requests_resume_them_from)
    AskPcProposals.Refusal.OFFLINE -> PcCardText.Resource(R.string.ui_couldn_t_reach_your_pc_check_that_your_pc)
    null -> PcCardText.Raw(text)
}

/** What the "Ask your PC" card under one assistant reply says and offers. */
internal data class AskPcCardModel(
    val status: PcCardText,
    val isError: Boolean = false,
    val showProgress: Boolean = false,
    val action: AskPcCardAction? = null,
    val actionLabel: Int? = null,
    val actionEnabled: Boolean = true
)

/** Pure state for the card, derived from the PC file sharing state so it can be unit-tested. */
internal object AskPcCard {

    val title = R.string.ui_orbit_suggests_asking_your_pc

    fun model(companion: CompanionUiState, messageId: String): AskPcCardModel {
        val send = companion.askPcSends[messageId]
        val sentId = send?.approvalId
        if (!companion.isPaired) {
            return AskPcCardModel(
                status = if (sentId != null) {
                    PcCardText.Resource(R.string.ui_this_phone_is_no_longer_paired_with_your_pc)
                } else {
                    PcCardText.Resource(R.string.ui_this_request_needs_pc_files_under_orbit_desktop_desktop)
                },
                action = AskPcCardAction.OPEN_COMPANION,
                actionLabel = if (companion.filePairingRejected) R.string.ui_reconnect_pc_files else R.string.ui_open_orbit_desktop
            )
        }
        if (companion.isCheckingHealth) return AskPcCardModel(PcCardText.Resource(R.string.ui_checking_file_access), showProgress = true)
        if (companion.health?.status.equals("unpaired", ignoreCase = true)) {
            return AskPcCardModel(PcCardText.Resource(R.string.ui_your_pc_no_longer_accepts_file_requests_from_this),
                action = AskPcCardAction.OPEN_COMPANION, actionLabel = R.string.ui_reconnect_pc_files)
        }
        if (!companion.allowFileRequests) {
            return AskPcCardModel(PcCardText.Resource(R.string.ui_file_access_is_off_check_shared_folders_on_your),
                action = AskPcCardAction.OPEN_COMPANION, actionLabel = R.string.ui_open_pc_files)
        }
        if (send?.sending == true) return AskPcCardModel(PcCardText.Resource(R.string.ui_sending_to_your_pc), showProgress = true)
        val busy = companion.isWorkBusy || companion.isRevoking || companion.isPairing
        if (sentId != null) return sentModel(companion, sentId, busy)
        send?.errorMessage?.let { error ->
            return AskPcCardModel(
                status = pcErrorCopy(error),
                isError = true,
                action = AskPcCardAction.SEND,
                actionLabel = R.string.reply_try_again,
                actionEnabled = !busy
            )
        }
        return AskPcCardModel(
            status = if (busy) {
                PcCardText.Resource(R.string.ui_your_pc_is_busy_with_another_request_try_again)
            } else {
                PcCardText.Resource(R.string.ui_nothing_is_sent_until_you_tap_send_then_you)
            },
            action = AskPcCardAction.SEND,
            actionLabel = R.string.ui_send_to_pc,
            actionEnabled = !busy
        )
    }

    private fun sentModel(companion: CompanionUiState, approvalId: String, busy: Boolean): AskPcCardModel {
        // Another request (from the PC file sharing sheet or another card) replaced this one as the active request.
        val approval = companion.activeApproval?.takeIf { it.approvalId == approvalId }
            ?: return AskPcCardModel(
                status = PcCardText.Resource(R.string.ui_sent_to_your_pc_you_can_see_its_status),
                action = AskPcCardAction.OPEN_COMPANION,
                actionLabel = R.string.ui_open_pc_files
            )
        return when (approval.status) {
            "PENDING" -> if (companion.isPollingApproval) {
                AskPcCardModel(PcCardText.Resource(R.string.ui_waiting_for_you_to_approve_it_on_your_pc), showProgress = true)
            } else {
                AskPcCardModel(
                    status = PcCardText.Resource(R.string.ui_still_waiting_for_approval_on_your_pc),
                    action = AskPcCardAction.CHECK_APPROVAL,
                    actionLabel = R.string.ui_check_again,
                    actionEnabled = !busy
                )
            }
            "APPROVED" -> if (companion.isRunningWorkTask) {
                AskPcCardModel(PcCardText.Resource(R.string.ui_starting_on_your_pc), showProgress = true)
            } else {
                AskPcCardModel(
                    status = PcCardText.Resource(R.string.ui_approved_on_your_pc),
                    action = AskPcCardAction.RUN,
                    actionLabel = R.string.ui_run_on_pc,
                    actionEnabled = !busy
                )
            }
            // An approval is used up once its task starts; the task carries the rest of the story.
            "CONSUMED" -> taskModel(companion, approvalId, busy)
            "DENIED" -> AskPcCardModel(PcCardText.Resource(R.string.ui_denied_on_your_pc))
            "EXPIRED" -> AskPcCardModel(
                status = PcCardText.Resource(R.string.ui_it_wasn_t_approved_in_time),
                action = AskPcCardAction.SEND_AGAIN,
                actionLabel = R.string.ui_send_again,
                actionEnabled = !busy
            )
            "REVOKED" -> AskPcCardModel(PcCardText.Resource(R.string.ui_this_request_was_withdrawn_on_your_pc))
            else -> AskPcCardModel(PcCardText.Resource(R.string.ui_status_on_your_pc, approval.status.lowercase()))
        }
    }

    private fun taskModel(companion: CompanionUiState, approvalId: String, busy: Boolean): AskPcCardModel {
        val task = companion.activeTask?.takeIf { it.approvalId == approvalId }
            ?: return if (companion.isRunningWorkTask) {
                AskPcCardModel(PcCardText.Resource(R.string.ui_starting_on_your_pc), showProgress = true)
            } else {
                AskPcCardModel(
                    status = PcCardText.Resource(R.string.ui_approved_and_used_you_can_see_the_result_in),
                    action = AskPcCardAction.OPEN_COMPANION,
                    actionLabel = R.string.ui_open_pc_files
                )
            }
        return when (task.status) {
            "QUEUED", "RUNNING" -> if (companion.isRunningWorkTask) {
                AskPcCardModel(PcCardText.Resource(R.string.ui_running_on_your_pc_b996ae9), showProgress = true)
            } else {
                AskPcCardModel(
                    status = PcCardText.Resource(R.string.ui_still_running_on_your_pc),
                    action = AskPcCardAction.CHECK_TASK,
                    actionLabel = R.string.ui_check_again,
                    actionEnabled = !busy
                )
            }
            "COMPLETED" -> if (CompanionPathHelper.formatWorkResultForDraft(task) != null) {
                AskPcCardModel(
                    status = PcCardText.Resource(R.string.ui_done_add_the_result_to_your_message_to_talk),
                    action = AskPcCardAction.ADD_RESULT,
                    actionLabel = R.string.ui_add_to_message
                )
            } else {
                AskPcCardModel(PcCardText.Resource(R.string.ui_done_but_there_s_no_plain_text_to_add))
            }
            "FAILED" -> AskPcCardModel(
                status = task.error?.trim()?.takeIf { it.isNotEmpty() }?.let { PcCardText.Resource(R.string.ui_it_didn_t_finish_on_your_pc, it) }
                    ?: PcCardText.Resource(R.string.ui_it_didn_t_finish_on_your_pc_fe6718c),
                isError = true
            )
            "CANCELLED" -> AskPcCardModel(PcCardText.Resource(R.string.ui_cancelled))
            else -> AskPcCardModel(PcCardText.Resource(R.string.ui_status_on_your_pc, task.status.lowercase()))
        }
    }
}
