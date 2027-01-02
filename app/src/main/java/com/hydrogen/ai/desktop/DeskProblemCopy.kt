package com.hydrogen.ai.desktop

import android.content.res.Resources
import com.hydrogen.ai.R

/** Render only known local notices. Unknown diagnostics and all remote task content stay unchanged. */
internal fun deskProblemCopy(resources: Resources, original: String): String {
    val note = "Your last action may have reached the PC. Check the task before sending again."
    if (original == note) return resources.getString(R.string.locale_your_last_action_may_have_reached_the_pc)
    val needsCheck = original.endsWith(" $note")
    val reason = if (needsCheck) original.removeSuffix(" $note") else original
    val id = when (reason) {
        FLEET_ASK_CHANGED -> R.string.fleet_ask_problem_changed
        FLEET_ASK_OLD -> R.string.fleet_ask_problem_old
        FLEET_ASK_UNCONFIRMED -> R.string.fleet_ask_problem_unconfirmed
        UPDATE_FLEET_SPEND -> R.string.fleet_spend_cap_update
        LEAD_CHANGED -> R.string.fleet_lead_problem_changed
        LEAD_DENIED -> R.string.fleet_lead_problem_denied
        LEAD_REVIEW_OLD -> R.string.fleet_lead_problem_review_old
        LEAD_REVIEW_OFF -> R.string.fleet_lead_problem_review_off
        LEAD_RETRY_DENIED -> R.string.fleet_lead_problem_retry
        LEAD_GONE -> R.string.fleet_lead_problem_gone
        SETTINGS_GONE -> R.string.pc_settings_gone
        SETTINGS_UNCONFIRMED -> R.string.pc_settings_unconfirmed
        PULL_CHANGED -> R.string.pc_pulls_changed
        PULL_GONE -> R.string.pc_pulls_gone
        PULL_UNCONFIRMED -> R.string.pc_pulls_unconfirmed
        FIX_UNSUPPORTED -> R.string.fleet_fix_unsupported
        GOAL_UNSURE -> R.string.fleet_goal_problem_unsure
        GOAL_UNREAD -> R.string.fleet_goal_problem_unread
        GOAL_REFUSED -> R.string.fleet_goal_problem_refused
        LEAD_UNCONFIRMED -> R.string.fleet_lead_problem_unconfirmed
        "Choose an image of just the QR code, up to 16 MB." -> R.string.locale_choose_an_image_of_just_the_qr_code
        "Paste the code from your PC instead." -> R.string.locale_paste_the_code_from_your_pc_instead
        "Couldn't read the QR code. Fill the photo with the whole square or paste the code." -> R.string.locale_couldn_t_read_the_qr_code_fill_the
        "Camera unavailable. Copy the code as text from your PC." -> R.string.locale_camera_unavailable_copy_the_code_as_text_from
        "That code is too long. Copy just the pairing code." -> R.string.locale_that_code_is_too_long_copy_just_the
        "This code expired. Show a new code on your computer." -> R.string.locale_this_code_expired_show_a_new_code_on
        "That code expired. Show a new code on your PC." -> R.string.locale_this_code_expired_show_a_new_code_on
        "Check the time on both devices and show a new code." -> R.string.locale_check_the_time_on_both_devices_and_show
        "Show a new pairing code on your PC and scan it again." -> R.string.locale_show_a_new_pairing_code_on_your_pc
        "No local address found. Connect the PC to your network and show a new code." -> R.string.locale_no_local_address_found_connect_the_pc_to
        "That code could not be read. Use the full pairing code from Orbit Desktop." -> R.string.locale_that_code_could_not_be_read_use_the
        "Couldn't open the saved pairing. Forget it and pair again." -> R.string.locale_couldn_t_open_the_saved_pairing_forget_it
        "Couldn't remove this pairing. Remove this phone on your PC instead." -> R.string.locale_couldn_t_remove_this_pairing_remove_this_phone
        "Orbit couldn't verify your PC. Check the pairing there." -> R.string.locale_couldn_t_verify_this_connection_check_the_pairing
        "This pairing changed. Reopen Orbit Desktop on your phone to check it." -> R.string.locale_this_pairing_changed_reopen_orbit_desktop_on_your
        "Can't reach your PC. Wake it, open Orbit Desktop and check Wi-Fi or Tailscale." -> R.string.locale_can_t_reach_your_pc_wake_it_open
        "This alert is from a different pairing. Open the task list to check your PC." -> R.string.locale_this_alert_is_from_a_different_pairing_open
        "Couldn't save this pairing. Remove this phone on your PC, then pair again." -> R.string.locale_couldn_t_save_this_pairing_remove_this_phone
        "That desktop task is no longer in Fleet." -> R.string.locale_that_desktop_task_is_no_longer_in_fleet
        "That desktop task is no longer shared with this phone." -> R.string.locale_that_desktop_task_is_no_longer_shared_with
        "Disconnected. Check the task on your PC before sending again." -> R.string.locale_disconnected_check_the_task_on_your_pc_before
        "Your PC didn’t share that item. Check that Orbit is open and the folder is still shared." -> R.string.locale_your_pc_didn_t_share_that_item_check
        "This request expired or sharing changed. Choose a folder again." -> R.string.locale_this_request_expired_or_sharing_changed_choose_a
        "Your PC is busy. Wait a few seconds and try again." -> R.string.locale_your_pc_is_busy_wait_a_few_seconds
        "Update Orbit Desktop to review files." -> R.string.locale_update_orbit_desktop_to_review_files
        "Your PC couldn’t return that item. Try a fresh request." -> R.string.locale_your_pc_couldn_t_return_that_item_try
        "This file response couldn’t be verified. Request a fresh list on your PC." -> R.string.locale_this_file_response_couldn_t_be_verified_request
        "This folder is no longer shared for browsing. Check sharing on your PC." -> R.string.locale_this_folder_is_no_longer_shared_for_browsing
        "This folder changed. Check sharing on your PC and choose a folder again." -> R.string.locale_this_folder_changed_check_sharing_on_your_pc
        "This task changed. Review its latest status." -> R.string.locale_this_task_changed_review_its_latest_status
        "This task can’t take guidance right now. Check its status." -> R.string.locale_this_task_can_t_take_guidance_right_now
        "This question changed. Review the latest task before answering." -> R.string.locale_this_question_changed_review_the_latest_task_before
        "The plan changed. Review the latest version." -> R.string.locale_the_plan_changed_review_the_latest_version
        "This step changed. Review the latest version on the PC." -> R.string.locale_this_step_changed_review_the_latest_version_on
        "Task updates fell behind. Reconnect for the latest version." -> R.string.locale_task_updates_fell_behind_reconnect_for_the_latest
        DESK_TURNED_AWAY -> R.string.desk_say_turned_away
        "That task is no longer available. Refresh the list." -> R.string.desk_say_gone
        "Open Phone on your PC and turn on fleet access, then refresh." -> R.string.desk_say_fleet_off
        "The PC refused this request. Check the folder or review the latest step." ->
            R.string.desk_say_refused
        "Your PC is still on the current step. Wait for it to finish." -> R.string.desk_say_busy
        "Too many requests. Wait a minute before trying again." -> R.string.desk_say_too_many
        "Update Orbit on both devices before continuing." -> R.string.desk_say_update_both
        "Your PC couldn't finish this request. Check the task there." -> R.string.desk_say_unfinished
        "Update Orbit on both devices so they can connect." -> R.string.desk_say_update_connect
        "Your PC took too long to answer. Reconnect and check the task there." -> R.string.desk_say_slow
        "Check that web pages are turned on in Settings on your PC." -> R.string.desk_say_pages_off
        "Check the public page address and choose a built-in provider." -> R.string.desk_say_page_address
        "Update Orbit Desktop to request a page from your phone." -> R.string.desk_say_page_update
        "The page request wasn’t confirmed. Check Fleet on your PC before trying again." ->
            R.string.desk_say_page_unsure
        "Check the folder on your PC. Remove it from sharing and share it again if needed." ->
            R.string.desk_say_folder
        "Start on your PC, or update Orbit Desktop to start in a shared folder." -> R.string.desk_say_start_on_pc
        "Your PC didn’t confirm the start. Check Fleet before starting another task." ->
            R.string.desk_say_start_unsure
        "Your PC can't take guidance for this task right now. It may have ended, be waiting for your answer, or still have unread notes." ->
            R.string.desk_say_no_guidance
        "Update Orbit Desktop on your PC to send guidance from your phone." -> R.string.desk_say_guidance_update
        "Your answer couldn’t be confirmed. Check the task on your PC before sending again." ->
            R.string.desk_say_answer_unsure
        "This code is from a newer Orbit Desktop. Update Orbit on this phone, then scan again." ->
            R.string.desk_say_newer_code
        "Your PC sent a message too long to receive. Try again." -> R.string.desk_say_too_long
        "The code expired or was already used. Show a new code." -> R.string.desk_say_code_expired
        "This phone is no longer paired. Forget the PC and pair again." -> R.string.desk_say_unpaired
        "Update Orbit on both devices before connecting." -> R.string.desk_say_update_first
        "Couldn't pair. Check the code and try again." -> R.string.desk_say_not_paired
        "Your PC didn't answer. Check your network and phone access on the PC." -> R.string.desk_say_no_answer
        "The PC didn’t accept this answer. Refresh the task or answer on your PC." ->
            R.string.desk_say_answer_refused
        else -> null
    }
    val localized = id?.let { resources.getString(it) } ?: reason
    return if (needsCheck) "$localized ${resources.getString(R.string.locale_your_last_action_may_have_reached_the_pc)}" else localized
}
