package com.hydrogen.ai.ui

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import com.hydrogen.ai.R
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.network.NetworkErrorClassifier
import com.hydrogen.ai.network.PhotoBatchReader
import java.util.Locale

/** Render only known Pagoda messages. Raw provider responses and diagnostic payloads remain opaque. */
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
    private val literal by lazy { (fixed + KnownMessages.whole).associateBy { english.getString(it).straight() } }
    private val templates by lazy {
        shaped.map { id ->
            val parts = english.getString(id).split("%1\$s")
            id to if (parts.size == 2) Regex(Regex.escape(parts[0]) + "([^\\r\\n]{1,256})" + Regex.escape(parts[1])) else null
        }
    }

    private val serviceTemplates by lazy {
        ((serviceCopy + KnownMessages.named).map { it to english.getString(it) } + OlderCopy.named.map { (wording, id) -> id to wording }).map { (id, wording) ->
            val groupBySlot = mutableMapOf<Int, Int>()
            val regex = buildString {
                var end = 0
                for (slot in slotPattern.findAll(wording)) {
                    append(Regex.escape(wording.substring(end, slot.range.first)))
                    val index = slot.groupValues[1].toInt()
                    val existing = groupBySlot[index]
                    if (existing != null) append('\\').append(existing)
                    else {
                        groupBySlot[index] = groupBySlot.size + 1
                        append("([^\\r\\n]{1,256}?)")
                    }
                    end = slot.range.last + 1
                }
                append(Regex.escape(wording.substring(end)))
            }
            Triple(id, Regex(regex), groupBySlot.toSortedMap().values.toList())
        }
    }

    private fun serviceName(name: String): String = when (name.lowercase(Locale.ROOT)) {
        "the provider", "this provider", "provider", "the service", "this service", "service" -> resources.getString(R.string.ui_the_service)
        "the server" -> resources.getString(R.string.locale_the_server)
        "the ai server" -> resources.getString(R.string.locale_the_ai_server)
        else -> name
    }

    private fun known(body: String): String? {
        (literal[body.straight()] ?: OlderCopy.messages[body])?.let { return resources.getString(it) }
        templates.firstNotNullOfOrNull { (id, regex) ->
            regex?.matchEntire(body)?.let { match -> resources.getString(id, match.groupValues[1]) }
        }?.let { return it }
        return serviceTemplates.firstNotNullOfOrNull { (id, regex, slots) ->
            regex.matchEntire(body)?.let { match ->
                resources.getString(id, *slots.map { serviceName(match.groupValues[it]) }.toTypedArray())
            }
        }
    }

    private fun connectionResult(body: String): String? {
        val (lead, count, note, model, listed, rest) = foundServer.matchEntire(body)?.destructured ?: return null
        val tail = connectionTails[rest] ?: return null
        val found = when (lead) {
            "Server found" -> R.string.connection_found_server
            "Model server found on your Wi-Fi" -> R.string.connection_found_wifi
            else -> R.string.connection_found_service
        }
        return resources.getString(found, count.toIntOrNull() ?: return null) + when {
            note == "model list is empty" -> ""
            note.startsWith("no model picked") -> resources.getString(R.string.connection_model_none)
            listed == "is listed" || listed == "is available" -> resources.getString(R.string.connection_model_listed, model)
            else -> resources.getString(R.string.connection_model_missing, model)
        } + tail.joinToString("") { resources.getString(it) }
    }

    private fun localNotice(body: String): String? {
        connectionResult(body)?.let { return it }
        partialRecovery.matchEntire(body)?.let { recovery ->
            val savedChats = recovery.groupValues[1].toIntOrNull()
            val chatMessages = recovery.groupValues[2].toIntOrNull() ?: recovery.groupValues[3].toIntOrNull()
            when {
                savedChats != null && chatMessages != null -> return resources.getString(R.string.locale_saved_chats_and_messages_couldn_t_be_read, savedChats, chatMessages)
                savedChats != null -> return resources.getString(R.string.locale_saved_chats_couldn_t_be_read_and_were, savedChats)
                chatMessages != null -> return resources.getString(R.string.locale_messages_couldn_t_be_read_and_were_left, chatMessages)
            }
        }
        busyWait.matchEntire(body)?.groupValues?.get(1)?.toIntOrNull()?.let {
            return resources.getString(R.string.locale_the_service_is_busy_trying_again_in_seconds, it)
        }
        longChat.matchEntire(body)?.let {
            val count = it.groupValues[1].toIntOrNull() ?: 1
            return if (count == 1) resources.getString(R.string.ui_long_chat_the_oldest_message_isn_t_sent_to) + "。"
            else resources.getString(R.string.ui_long_chat_the_oldest_1_d_messages_aren_t, count) + "。"
        }
        backupCount.matchEntire(body)?.groupValues?.get(1)?.toIntOrNull()?.let {
            return resources.getString(R.string.locale_saved_the_first_key_as_your_main_key, it)
        }
        for ((pattern, wording) in backupChange) {
            val match = pattern.matchEntire(body) ?: continue
            val number = match.groupValues[2].toIntOrNull() ?: continue
            return resources.getString(wording, serviceName(match.groupValues[1]), number)
        }
        if (body.startsWith(deletionPrefix) && body.endsWith(deletionSuffix)) {
            val names = body.removePrefix(deletionPrefix).removeSuffix(deletionSuffix)
            // One established category itself contains commas. Match it as one unit.
            val combined = "saved models, prompts, assistants or cached files"
            val parts = if (names.endsWith(combined)) {
                names.removeSuffix(combined).removeSuffix(", ").split(", ").filter(String::isNotEmpty) + combined
            } else names.split(", ")
            val translated = parts.map { label -> resources.getString(privacyCategories[label] ?: return null) }
            return resources.getString(R.string.locale_some_local_data_couldn_t_be_deleted_retry, translated.joinToString("、"))
        }
        if (body.startsWith("Shared: ") && body.endsWith('.')) {
            val parts = body.removePrefix("Shared: ").removeSuffix(".").split(", ")
            val translated = parts.map { part ->
                shareCategories[part]?.let { resources.getString(it) }
                    ?: omittedShare.matchEntire(part)?.groupValues?.get(1)?.toIntOrNull()?.let {
                        resources.getString(R.string.locale_unsupported_item_s_skipped, it)
                    } ?: repeatedShare.matchEntire(part)?.groupValues?.get(1)?.toIntOrNull()?.let {
                        resources.getString(R.string.share_photos_repeated, it)
                    } ?: overShare.matchEntire(part)?.groupValues?.let { (_, count, limit) ->
                        resources.getString(R.string.share_photos_over_limit, count.toInt(), limit.toInt())
                    } ?: return null
            }
            return resources.getString(R.string.locale_shared, translated.joinToString("，"))
        }
        return null
    }

    private fun explainKnown(body: String): String? {
        if (body.length > 2_048) return null
        known(body)?.let { return it }
        localNotice(body)?.let { return it }
        val mayCount = listOf(NetworkErrorClassifier.MAY_COUNT_IT, OlderCopy.MAY_COUNT_IT).firstOrNull(body::endsWith)
        if (mayCount != null) {
            return explainKnown(body.removeSuffix(mayCount))
                ?.let { it + resources.getString(R.string.error_may_count_it) }
        }
        triedBackup.find(body)?.let { retry ->
            val count = retry.groupValues[1].toIntOrNull()
            if (count != null) explainKnown(body.substring(0, retry.range.first))?.let { prior ->
                return prior + resources.getString(R.string.locale_orbit_also_tried_your_backup_keys, count)
            }
        }
        if (body.endsWith(waitMinute)) {
            known(body.removeSuffix(waitMinute))?.let { return it + resources.getString(R.string.locale_wait_a_minute_then_try_again) }
        }
        retrySentence.find(body)?.let { wait ->
            val seconds = wait.groupValues[1].toIntOrNull()
            if (seconds != null) known(body.substring(0, wait.range.first))?.let { prior ->
                return prior + resources.getString(R.string.locale_try_again_in_seconds, seconds)
            }
        }
        addedWait.find(body)?.let { wait ->
            val number = wait.groupValues[1].toLongOrNull() ?: return@let
            val amount = when (wait.groupValues[2]) {
                "hour", "hours" -> resources.getString(R.string.ui_about_1_d_hours, number)
                "minute", "minutes" -> resources.getString(R.string.ui_about_1_d_minutes, number)
                else -> resources.getString(R.string.ui_about_1_d_seconds, number)
            }
            // A wait can also follow the provider's exact quotation. Keep it unmodified.
            explainKnown(body.substring(0, wait.range.first))?.let { prior ->
                return prior + resources.getString(R.string.locale_the_server_asked_orbit_to_wait_before_trying, amount)
            }
        }
        for (period in sentenceEnd.findAll(body)) {
            val end = period.range.first + 1
            val quote = reportedQuote.matchEntire(body.substring(end)) ?: continue
            val lead = known(body.substring(0, end)) ?: continue
            return lead + resources.getString(R.string.locale_says, serviceName(quote.groupValues[1]), quote.groupValues[2])
        }
        return null
    }

    /** A failure while photos were read in parts: the usual message, then what may be counted and which photos. */
    private fun photoReadingFailure(body: String, temporary: Boolean): String? {
        val where = readingPhotos.find(body) ?: return null
        val before = body.substring(0, where.range.first)
        val cause = before.removeSuffix(" " + PhotoBatchReader.MAY_STILL_COUNT).removeSuffix(" " + OlderCopy.MAY_STILL_COUNT)
        val translated = message(cause, temporary)
        if (translated == temporaryFailureWording(cause, temporary)) return null
        val (all, first, last, total) = where.destructured
        return translated +
            (if (cause == before) "" else resources.getString(R.string.photo_may_still_count)) +
            if (all.isNotEmpty()) resources.getString(R.string.photo_failed_reading_all, all)
            else resources.getString(R.string.photo_failed_reading_part, first, last, total)
    }

    fun message(original: String, temporary: Boolean = false): String {
        if (!simplifiedChinese) return temporaryFailureWording(original, temporary)
        val saved = english.getString(R.string.ui_your_message_is_saved)
        val savedReply = english.getString(R.string.ui_partial_reply_saved)
        val tail = listOf(saved, savedReply).firstOrNull { original.endsWith(" " + it) }
        val body = if (tail == null) original else original.removeSuffix(" " + tail)
        val text = listOf(body, body.replace(oldName, "Pagoda")).distinct()
            .firstNotNullOfOrNull { photoReadingFailure(it, temporary) ?: explainKnown(it) }
            ?: return temporaryFailureWording(original, temporary)
        return when (tail) {
            saved -> text + resources.getString(if (temporary) R.string.ui_your_message_stays_in_this_chat_until_you_leave else R.string.ui_your_message_is_saved)
            savedReply -> text + resources.getString(if (temporary) R.string.ui_partial_reply_kept_in_this_chat else R.string.ui_partial_reply_saved)
            else -> text
        }
    }

    fun restoreResult(original: String): String {
        if (!simplifiedChinese) return original
        copiesSummary.matchEntire(original)?.let { return copiesAdded(it.groupValues[1]) ?: original }
        val summary = restoreSummary.matchEntire(original) ?: return message(original)
        val added = summary.groupValues[1].toIntOrNull() ?: return original
        val skipped = summary.groupValues[2].toIntOrNull()
        return resources.getString(R.string.locale_restored_chats, added) +
            (if (skipped == null) "" else resources.getString(R.string.locale_already_on_this_phone, skipped)) +
            copiesAdded(summary.groupValues[3]).orEmpty()
    }

    private fun copiesAdded(count: String): String? =
        count.toIntOrNull()?.let { resources.getQuantityString(R.plurals.restore_copies_added, it, it) }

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
        /** The code and the string files don't always use the same apostrophe. */
        fun String.straight() = replace('’', '\'')
        val restoreSummary = Regex("""Restored (\d+) chats?\.(?: (\d+) already on this phone\.)?(?: Added (\d+) cop(?:y|ies) from the backup\.)?""")
        val copiesSummary = Regex("""Added (\d+) cop(?:y|ies) from the backup\.""")
        /** What the app was called before. */
        private val oldName = Regex("""\bOrbit\b""")
        private const val waitMinute = " Wait a minute, then try again."
        private val slotPattern = Regex("""%(\d+)[$]s""")
        private val retrySentence = Regex(""" Try again in (\d+) seconds?\.$""")
        private val addedWait = Regex(""" The server asked Pagoda to wait about (\d+) (seconds?|minutes?|hours?) before trying again\.$""")
        private val sentenceEnd = Regex("""\. """)
        private val reportedQuote = Regex(""" ([^\r\n]{1,256}?) says: "([\s\S]{1,200})""" + '"')
        /** What a connection test found on a server that lists its models, as the relay backend words it. */
        private val foundServer = Regex("""(Server found|Model server found on your Wi-Fi|Connected\. The provider lists)(?: with)? (\d+) models?; (no model picked(?: yet)?|model list is empty|'([^\r\n]{1,256})' (is listed|is available|isn't listed|is not in its list))\. (.*)""")
        private val connectionTails = mapOf(
            "The key isn't checked here. Send a message to test a reply." to
                listOf(R.string.connection_key_unchecked, R.string.connection_send_test),
            "No key is sent over plain Wi-Fi. Send a message to test a reply." to
                listOf(R.string.connection_no_key_wifi, R.string.connection_send_test),
            "Your key is confirmed by your first chat." to listOf(R.string.connection_first_chat)
        )
        private val readingPhotos =
            Regex(" This happened while Pagoda was reading (?:all (\\d+) photos|photos (\\d+) to (\\d+) of (\\d+))\\.$")
        private val serviceCopy = intArrayOf(
            R.string.error_reply_cut_off,
            R.string.error_reply_no_answer,
            R.string.notice_photos_in_parts,
            R.string.notice_photos_in_grids,
            R.string.notice_photos_too_many,
            R.string.notice_photos_older,
            R.string.notice_photo_not_sendable,
            R.string.notice_request_too_large,
            R.string.import_photos_failed_named,
            R.string.import_not_an_image,
            R.string.import_over_limit,
            R.string.photo_no_notes,
            R.string.photo_none_opened,
            R.string.connection_google_ready,
            R.string.locale_couldn_t_verify_the_billing_or_payment_method,
            R.string.locale_reports_that_your_plan_allowance_and_your_balance,
            R.string.locale_your_account_is_out_of_credits_or_has,
            R.string.locale_returned_a_payment_required_response_but_it_didn,
            R.string.locale_gives_this_model_no_free_quota_on_your,
            R.string.locale_isn_t_available_in_your_country_or_region,
            R.string.locale_has_no_provider_for_this_model_that_your,
            R.string.locale_doesn_t_have_this_model_or_your_key,
            R.string.locale_this_message_is_too_large_for_attach_fewer,
            R.string.locale_is_busy_right_now_try_again_in_a,
            R.string.locale_didn_t_accept_your_api_key_check_or,
            R.string.locale_couldn_t_handle_this_request_so_retrying_it,
            R.string.locale_requires_a_verified_account_for_this_model_verify,
            R.string.locale_doesn_t_allow_orbit_to_connect_to_this,
            R.string.locale_your_key_doesn_t_have_permission_to_chat,
            R.string.locale_refused_access_to_this_model_or_feature_check,
            R.string.locale_the_model_provider_behind_failed_on_this_request,
            R.string.locale_had_a_temporary_problem_try_again_in_a,
            R.string.locale_sent_a_reply_orbit_didn_t_expect_try,
            R.string.locale_too_many_requests_to_in_a_short_time,
            R.string.locale_is_limiting_requests_right_now_it_has_not,
        )
        private val partialRecovery = Regex("""(?:(\d+) saved chats?(?: and (\d+) messages?)?|(\d+) messages?) couldn't be read and (?:was|were) left out\. A copy is kept on this phone\.""")
        private val triedBackup = Regex(""" Pagoda also tried your (\d+) backup keys?\.$""")
        private val busyWait = Regex("""The provider is busy\. Trying again in (\d+) seconds?\.""")
        private val longChat = Regex("""Long chat: the oldest (?:(\d+) messages aren't|message isn't) sent to this model\. (?:They stay|It stays) in the chat\.""")
        private val backupCount = Regex("""The first key is your main key\. The others \((\d+)\) are backup keys\. Turn on Use backup keys to try them\.""")
        private val backupChange = listOf(
            Regex("""Your main key for ([^\r\n]{1,256}) was briefly rate-limited, so Pagoda used backup key (\d+) for this message\. Your main key was kept\.""") to R.string.locale_your_main_key_for_was_briefly_rate_limited,
            Regex("""Your main key for ([^\r\n]{1,256}) hit a limit or stopped working, so Pagoda used backup key (\d+)\. It is now your main key\.""") to R.string.locale_your_main_key_for_hit_a_limit_or,
        )
        private const val deletionPrefix = "Some local data couldn't be deleted: "
        private const val deletionSuffix = ". Retry in Privacy and data."
        private val privacyCategories = mapOf(
            "PC pairing" to R.string.locale_pc_pairing,
            "API keys" to R.string.locale_api_keys,
            "model settings" to R.string.locale_connection_settings,
            "unsent drafts" to R.string.locale_unsent_drafts,
            "recovery copies" to R.string.locale_recovery_copies,
            "memory" to R.string.locale_memory,
            "personal profile" to R.string.locale_personal_profile,
            "projects" to R.string.locale_projects,
            "error log" to R.string.locale_error_log,
            "attachments" to R.string.locale_attachments,
            "saved models, prompts, assistants or cached files" to R.string.locale_saved_connections_prompts_personas_or_cached_files,
        )
        private val omittedShare = Regex("""(\d+) unsupported item\(s\) skipped""")
        private val repeatedShare = Regex("""(\d+) repeated photo\(s\) left out""")
        private val overShare = Regex("""(\d+) photo\(s\) over the (\d+)-photo limit skipped""")
        private val shareCategories = mapOf(
            "text added to your draft" to R.string.locale_text_added_to_your_draft,
            "text added to the message box" to R.string.locale_text_added_to_the_message_box,
            "adding photos to the draft" to R.string.locale_adding_photos_to_the_draft,
        )
        val fixed = intArrayOf(
            R.string.model_test_answered,
            R.string.model_test_slow,
            R.string.picture_refused,
            R.string.picture_none,
            R.string.picture_too_large,
            R.string.picture_not_offered,
            R.string.picture_not_saved,
            R.string.picture_no_service,
            R.string.picture_no_key,
            R.string.live_dropped,
            R.string.live_cap_first,
            R.string.connection_quota_caveat,
            R.string.connection_quota_only,
            R.string.connection_openrouter_free,
            R.string.connection_openrouter_paid,
            R.string.locale_couldn_t_save_your_chats_free_up_storage,
            R.string.locale_couldn_t_restore_unsent_drafts_restart_orbit_before,
            R.string.locale_couldn_t_save_unsent_drafts_free_up_storage,
            R.string.locale_an_unsaved_message_was_recovered_in_its_chat,
            R.string.queue_full,
            R.string.queue_needs_review,
            R.string.locale_your_saved_chats_came_from_a_newer_version,
            R.string.locale_orbit_couldn_t_read_all_of_your_saved,
            R.string.locale_orbit_couldn_t_back_up_the_damaged_chats,
            R.string.locale_orbit_couldn_t_read_your_saved_chats_so,
            R.string.locale_orbit_couldn_t_safely_read_your_unsent_drafts,
            R.string.locale_orbit_couldn_t_check_your_unsent_draft_file,
            R.string.locale_your_unsent_draft_file_is_too_large_to,
            R.string.locale_your_unsent_drafts_came_from_a_newer_orbit,
            R.string.locale_your_unsent_drafts_couldn_t_be_restored_a,
            R.string.locale_orbit_couldn_t_preserve_the_damaged_unsent_draft,
            R.string.locale_orbit_couldn_t_safely_preserve_your_unsent_drafts,
            R.string.locale_another_service_answered_this_message_your_chosen_model,
            R.string.locale_chat_archived_find_it_under_archived_chats,
            R.string.locale_chat_moved_back_to_your_list,
            R.string.locale_removed_from_the_project,
            R.string.locale_all_local_data_deleted,
            R.string.locale_couldn_t_delete_your_chats_because_they_couldn,
            R.string.locale_couldn_t_delete_your_chats_or_clear_all,
            R.string.locale_the_service_is_busy_trying_again,
            R.string.locale_the_ai_service_s_safety_filter_blocked_this,
            R.string.locale_the_provider_behind_this_model_is_rate_limited,
            R.string.locale_the_provider_behind_this_model_is_rate_limited_032548c,
            R.string.locale_this_chat_is_longer_than_the_model_can,
            R.string.locale_the_model_or_provider_rejected_this_reasoning_setting,
            R.string.locale_your_server_didn_t_accept_the_key_check,
            R.string.locale_orbit_couldn_t_find_a_chat_service_at,
            R.string.locale_the_server_sent_a_reply_orbit_didn_t,
            R.string.locale_the_service_reports_a_daily_quota_limit_for,
            R.string.locale_too_many_requests_in_a_short_time,
            R.string.locale_your_account_with_this_service_is_out_of,
            R.string.locale_the_chat_changed_check_your_draft_before_sending,
            R.string.locale_couldn_t_send_that_so_voice_chat_ended,
            R.string.locale_couldn_t_read_the_reply_aloud_so_voice,
            R.string.locale_no_reply_came_back,
            R.string.locale_the_reply_failed_so_voice_chat_stopped,
            R.string.locale_voice_chat_stopped,
            R.string.tools_voice,
            R.string.tools_turned_down,
            R.string.tools_cap_reached,
            R.string.tools_never_answered,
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
            // Chats saved by older versions still hold this wording.
            R.string.ui_orbit_closed_before_this_reply_finished_tap_try_again,
            R.string.reply_interrupted_outcome_unknown,
            R.string.reply_interrupted_partial,
            R.string.reply_interrupted_nothing,
            R.string.ui_enter_a_google_ai_studio_api_key_before_verifying,
            R.string.ui_add_your_google_ai_studio_api_key_in_set,
            R.string.ui_this_model_couldn_t_use_web_search_turn_off,
            R.string.ui_the_service_took_too_long_to_finish_tap_try,
            R.string.ui_the_on_device_model_isn_t_installed_yet_pick,
            R.string.ui_the_second_model_didn_t_finish_this_reply_the,
            R.string.ui_this_phone_is_offline_connect_to_wi_fi_or,
            R.string.ui_some_photos_couldn_t_be_added_to_the_original,
            R.string.import_photo_not_opened,
            R.string.import_no_room,
            R.string.import_too_large_or_unreadable,
            R.string.import_screenshot_gone,
            R.string.ui_couldn_t_open_your_notes_try_again_in_settings,
            R.string.ui_switch_back_to_the_service_used_for_this_comparison,
            R.string.chat_connection_choose_first,
            R.string.error_lost_sent,
            R.string.error_lost_reply_started,
            R.string.ui_the_photos_or_files_in_this_question_aren_t_on,
        )
        val shaped = intArrayOf(
            R.string.connection_relay_up,
            R.string.locale_moved_to,
            R.string.tools_running,
            R.string.locale_answered_this_message_your_chosen_model_is_unchanged,
            R.string.import_failed,
            R.string.import_photos_failed,
            R.string.import_not_opened,
            R.string.import_old_word,
            R.string.import_word_again,
            R.string.import_pdf_again,
            R.string.import_unsupported,
            R.string.import_word_locked,
            R.string.import_word_no_text,
            R.string.import_word_too_long,
            R.string.import_word_unreadable,
            R.string.import_project_no_text,
            R.string.import_project_word_too_big,
            R.string.import_project_unsupported,
            R.string.import_read_failed,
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
