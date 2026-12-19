package com.hydrogen.ai.ui

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import com.hydrogen.ai.R
import com.hydrogen.ai.model.ProviderErrorCategory
import java.util.Locale

/** Render only known Orbit messages. Raw provider responses and diagnostic payloads remain opaque. */
internal class ProviderCopy(context: Context, private val resources: Resources) {
    private val simplifiedChinese by lazy {
        val locales = resources.configuration.locales
        val supported = (0 until locales.size()).asSequence().map(locales::get)
            .firstOrNull { it.language == "en" || it.language == "zh" }
        supported?.language == "zh" &&
            (supported.script == "Hans" || (supported.script != "Hant" && supported.country !in setOf("TW", "HK", "MO"))) &&
            resources.getString(R.string.ui_thinking) != english.getString(R.string.ui_thinking)
    }
    private val english by lazy {
        context.createConfigurationContext(Configuration(resources.configuration).apply {
            setLocale(Locale.US)
        }).resources
    }
    private val literal by lazy { fixed.associateBy { english.getString(it) } }
    private val templates by lazy {
        shaped.map { id ->
            val parts = english.getString(id).split("%1\$s")
            id to if (parts.size == 2) Regex(Regex.escape(parts[0]) + "([^\\r\\n]{1,256})" + Regex.escape(parts[1])) else null
        }
    }

    fun message(original: String, temporary: Boolean = false): String {
        if (!simplifiedChinese) return temporaryFailureWording(original, temporary)
        val saved = english.getString(R.string.ui_your_message_is_saved)
        val savedReply = english.getString(R.string.ui_partial_reply_saved)
        val tail = listOf(saved, savedReply).firstOrNull { original.endsWith(" " + it) }
        val body = if (tail == null) original else original.removeSuffix(" " + tail)
        val text = literal[body]?.let { resources.getString(it) } ?: templates.firstNotNullOfOrNull { (id, regex) ->
            regex?.matchEntire(body)?.let { match -> resources.getString(id, match.groupValues[1]) }
        } ?: return temporaryFailureWording(original, temporary)
        return when (tail) {
            saved -> text + resources.getString(if (temporary) R.string.ui_your_message_stays_in_this_chat_until_you_leave else R.string.ui_your_message_is_saved)
            savedReply -> text + resources.getString(if (temporary) R.string.ui_partial_reply_kept_in_this_chat else R.string.ui_partial_reply_saved)
            else -> text
        }
    }

    fun restoreResult(original: String): String {
        if (!simplifiedChinese) return original
        val summary = restoreSummary.matchEntire(original) ?: return message(original)
        val added = summary.groupValues[1].toIntOrNull() ?: return original
        val skipped = summary.groupValues[2].toIntOrNull()
        return resources.getString(R.string.locale_restored_chats, added) +
            if (skipped == null) "" else resources.getString(R.string.locale_already_on_this_phone, skipped)
    }

    fun title(category: ProviderErrorCategory): String = resources.getString(when (category) {
        ProviderErrorCategory.UNCONFIGURED -> R.string.ui_not_connected_yet
        ProviderErrorCategory.PREFLIGHT_BLOCKED -> R.string.ui_can_t_send_this
        ProviderErrorCategory.UNSUPPORTED_CAPABILITY -> R.string.ui_not_supported_by_this_model
        ProviderErrorCategory.BAD_REQUEST_400 -> R.string.ui_request_not_accepted
        ProviderErrorCategory.UNAUTHORIZED_RELAY_401 -> R.string.ui_key_not_accepted
        ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401 -> R.string.ui_api_key_not_accepted
        ProviderErrorCategory.FORBIDDEN_403 -> R.string.ui_access_denied
        ProviderErrorCategory.CONTENT_FILTERED -> R.string.ui_blocked_by_a_safety_filter
        ProviderErrorCategory.QUOTA_DAILY_429 -> R.string.ui_daily_limit_reached
        ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429 -> R.string.ui_too_many_requests
        ProviderErrorCategory.SERVER_5XX -> R.string.ui_server_problem
        ProviderErrorCategory.NETWORK_TIMEOUT -> R.string.ui_can_t_reach_the_server
        ProviderErrorCategory.CANCELLED -> R.string.ui_stopped
        ProviderErrorCategory.UNKNOWN_PROTOCOL -> R.string.ui_unexpected_reply
        ProviderErrorCategory.OUT_OF_CREDITS -> R.string.ui_out_of_credits
        ProviderErrorCategory.PAYMENT_REQUIRED_402 -> R.string.ui_payment_required
        ProviderErrorCategory.BILLING_NOT_VERIFIED -> R.string.ui_billing_not_verified
        ProviderErrorCategory.MODEL_NOT_FOUND -> R.string.ui_model_not_found
        ProviderErrorCategory.CONTEXT_TOO_LONG -> R.string.ui_chat_too_long_for_this_model
        ProviderErrorCategory.REQUEST_TOO_LARGE -> R.string.ui_message_too_large
        ProviderErrorCategory.OVERLOADED -> R.string.ui_service_is_busy
        ProviderErrorCategory.REGION_UNAVAILABLE -> R.string.ui_not_available_in_your_region
        ProviderErrorCategory.INTERRUPTED -> R.string.ui_reply_cut_off
    })

    private companion object {
        val restoreSummary = Regex("""Restored (\d+) chats?\.(?: (\d+) already on this phone\.)?""")
        val fixed = intArrayOf(
            R.string.locale_the_chat_changed_check_your_draft_before_sending,
            R.string.locale_couldn_t_send_that_so_voice_chat_ended,
            R.string.locale_couldn_t_read_the_reply_aloud_so_voice,
            R.string.locale_no_reply_came_back,
            R.string.locale_the_reply_failed_so_voice_chat_stopped,
            R.string.locale_voice_chat_stopped,
            R.string.locale_the_reply_had_nothing_to_read_aloud,
            R.string.locale_couldn_t_save_changes_to_your_notes,
            R.string.locale_couldn_t_save_changes_to_your_profile,
            R.string.locale_couldn_t_save_changes_to_your_projects,
            R.string.locale_couldn_t_save_changes_to_connection_reports,
            R.string.locale_orbit_isn_t_connected_to_an_ai_yet,
            R.string.locale_stopped_anything_already_written_is_kept,
            R.string.locale_couldn_t_load_models_check_your_connection_and,
            R.string.locale_this_service_didn_t_list_any_models_you,
            R.string.locale_this_code_can_t_be_read,
            R.string.locale_the_persona_code_is_empty,
            R.string.locale_the_persona_code_is_too_long,
            R.string.locale_the_persona_code_is_damaged,
            R.string.locale_the_persona_needs_a_name,
            R.string.locale_the_persona_needs_instructions,
            R.string.locale_every_starter_needs_a_title,
            R.string.locale_every_starter_needs_a_prompt,
            R.string.locale_two_starters_have_the_same_title,
            R.string.locale_the_prompt_pack_is_empty,
            R.string.locale_the_prompt_pack_is_too_long,
            R.string.locale_the_prompt_pack_is_damaged,
            R.string.locale_the_prompt_pack_has_no_prompts,
            R.string.locale_every_prompt_in_the_pack_needs_text,
            R.string.locale_orbit_was_not_given_access_to_that_file,
            R.string.locale_add_your_anthropic_compatible_api_key_to_start,
            R.string.locale_add_your_google_ai_studio_api_key_to,
            R.string.locale_orbit_isn_t_connected_to_a_model_yet,
            R.string.locale_server_address_saved_add_its_access_token_to,
            R.string.locale_wait_for_your_chats_to_finish_updating_then,
            R.string.locale_couldn_t_read_the_backup_choose_a_different,
            R.string.locale_your_chats_changed_check_your_history_before_restoring,
            R.string.locale_not_enough_memory_to_restore_close_other_apps,
            R.string.locale_no_saved_chats_in_this_file,
            R.string.locale_these_chats_are_already_on_this_phone,
            R.string.locale_couldn_t_save_the_restored_chats_check_your,
            R.string.locale_the_file_is_too_large_to_import,
            R.string.locale_import_failed_could_not_read_the_file,
            R.string.locale_the_file_is_empty,
            R.string.locale_this_file_isn_t_a_readable_orbit_chat,
            R.string.locale_this_file_isn_t_an_orbit_chat_backup,
            R.string.locale_this_backup_is_from_a_newer_version_of,
            R.string.locale_orbit_can_t_read_this_backup_version,
            R.string.locale_some_message_versions_in_this_backup_are_damaged,
            R.string.locale_some_message_versions_in_this_backup_are_nested,
            R.string.locale_connection_ended_early,
            R.string.ui_pick_a_model_in_models_and_providers_first,
            R.string.ui_there_s_nothing_to_send_yet_type_a_message,
            R.string.ui_enter_the_service_s_address_starting_with_https_in,
            R.string.ui_orbit_only_sends_your_key_to_a_secure_address,
            R.string.ui_enter_the_server_url_before_testing_health,
            R.string.ui_add_an_openrouter_api_key_to_test_authentication_browsing,
            R.string.ui_openrouter_returned_an_unexpected_key_check_response_your_key,
            R.string.ui_orbit_couldn_t_build_a_request_for_this_server,
            R.string.ui_orbit_closed_before_this_reply_finished_tap_try_again,
            R.string.ui_enter_a_google_ai_studio_api_key_before_verifying,
            R.string.ui_add_your_google_ai_studio_api_key_in_set,
            R.string.ui_this_model_couldn_t_use_web_search_turn_off,
            R.string.ui_the_service_took_too_long_to_finish_tap_try,
            R.string.ui_the_on_device_model_isn_t_installed_yet_pick,
            R.string.ui_the_second_model_didn_t_finish_this_reply_the,
            R.string.ui_this_phone_is_offline_connect_to_wi_fi_or,
            R.string.ui_some_photos_couldn_t_be_added_to_the_original,
            R.string.ui_couldn_t_open_your_notes_try_again_in_settings,
            R.string.ui_switch_back_to_the_service_used_for_this_comparison,
        )
        val shaped = intArrayOf(
            R.string.locale_cannot_open,
            R.string.locale_looks_like_a_binary_file_not_text,
            R.string.locale_is_empty,
            R.string.locale_is_too_big_attach_a_word_file_under,
            R.string.locale_has_no_pages,
            R.string.locale_is_password_protected_and_cannot_be_opened,
            R.string.locale_is_not_a_readable_pdf,
            R.string.locale_set_to_the_anthropic_format_connection_hasn_t,
            R.string.locale_set_to_with_google_ai_studio_the_connection,
            R.string.locale_set_to_on_your_own_computer_the_connection,
            R.string.locale_set_to_the_connection_hasn_t_been_tested,
            R.string.locale_saved_to_memory,
            R.string.locale_saved_to_memory_turn_memory_on_to_use,
            R.string.locale_already_in_memory,
            R.string.ui_orbit_couldn_t_look_up_check_that_this_phone,
            R.string.ui_orbit_couldn_t_find_check_that_this_phone_is,
            R.string.ui_took_too_long_to_answer_try_again_or_pick,
            R.string.ui_the_secure_connection_to_failed_check_the_phone_s,
            R.string.ui_this_phone_can_t_reach_from_this_network_check,
            R.string.ui_nothing_answered_at_check_that_the_server_is_running,
            R.string.ui_refused_the_connection_check_the_address_or_try_again,
            R.string.ui_orbit_couldn_t_reach_check_your_connection_then_try,
            R.string.ui_add_your_api_key_in_models_and_providers,
            R.string.ui_couldn_t_be_attached_remove_it_and_try_again,
        )
    }
}
