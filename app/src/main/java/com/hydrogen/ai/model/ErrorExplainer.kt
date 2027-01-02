package com.hydrogen.ai.model

import android.content.res.Resources
import com.hydrogen.ai.R
import com.hydrogen.ai.network.NetworkErrorClassifier
import com.hydrogen.ai.network.RetryAfterPolicy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Plain, numbered "what to do" steps for a failed request, and the text behind "Copy details". The message on the
 * failed card says what happened; these steps say how to fix it, in the order most likely to work.
 */
object ErrorExplainer {

    /**
     * [serviceName] is the hosted service ("OpenAI"), or null for your own server. [keyPage] is where that service
     * hands out keys, if Pagoda knows it. [ownServer] is true for LM Studio, Ollama or another server on your network.
     */
    fun steps(
        error: ProviderError,
        serviceName: String? = null,
        keyPage: String? = null,
        ownServer: Boolean = false,
        resources: Resources? = null
    ): List<String> {
        val svc = serviceName ?: wording(resources, R.string.ui_the_service, "the provider")
        val site = serviceName?.let { wording(resources, R.string.ui_the_website, "the %1\$s website", it) } ?: wording(resources, R.string.ui_the_service_s_website, "the provider's website")
        val keyStep = keyPage?.let { wording(resources, R.string.ui_you_can_make_a_new_key_at, "You can make a new key at %1\$s.", hostOf(it)) }
        if (error.sourceLayer == ProviderError.PC_LINK) return listOf(
            wording(resources, R.string.pc_models_step_awake, "Check that the PC is awake with Pagoda and LM Studio or Ollama open."),
            wording(resources, R.string.pc_models_step_switch, "In Pagoda on the PC, open Phone and check that “Let paired phones chat with these models” is on."),
            wording(resources, R.string.pc_models_step_away, "Away from home, connect both devices to Tailscale and pair with the PC’s Tailscale address.")
        )
        return when (error.category) {
            ProviderErrorCategory.UNCONFIGURED -> listOf(
                wording(resources, R.string.ui_open_models_and_providers, "Open Models and providers."),
                wording(resources, R.string.ui_pick_a_service_and_paste_its_key_or_connect, "Pick a provider and paste its key, or connect a model on your PC.")
            )
            ProviderErrorCategory.PREFLIGHT_BLOCKED -> listOf(
                wording(resources, R.string.ui_remove_the_file_or_image_the_message_names, "Remove the file or image the message names."),
                wording(resources, R.string.ui_send_the_message_again, "Send the message again.")
            )
            ProviderErrorCategory.UNSUPPORTED_CAPABILITY -> listOf(
                wording(resources, R.string.ui_pick_a_model_that_can_do_this_for_images, "Pick a model that can do this. For images, pick one that can see images."),
                wording(resources, R.string.ui_or_remove_the_attachment_and_send_text_only, "Or remove the attachment and send text only.")
            )
            ProviderErrorCategory.BAD_REQUEST_400 -> if (error.sourceLayer == "provider_reasoning") {
                listOf(
                    wording(resources, R.string.ui_open_the_reasoning_menu_in_the_composer_or_models, "Open the reasoning menu in the composer, or Models and providers, and select Automatic."),
                    wording(resources, R.string.ui_or_pick_a_model_that_supports_the_reasoning_setting, "Or pick a model that supports the reasoning setting you chose."),
                    wording(resources, R.string.ui_if_it_keeps_happening_tap_copy_details_and_keep, "If it keeps happening, tap Copy details and keep it for help.")
                )
            } else {
                // The card says retrying unchanged won't help, so every step changes something first.
                listOf(
                    wording(resources, R.string.ui_shorten_the_message_or_remove_attachments, "Shorten the message or remove attachments."),
                    wording(resources, R.string.ui_or_pick_another_model_or_start_a_new_chat, "Or pick another model, or start a new chat."),
                    wording(resources, R.string.ui_if_it_keeps_happening_tap_copy_details_and_keep, "If it keeps happening, tap Copy details and keep it for help.")
                )
            }
            ProviderErrorCategory.UNAUTHORIZED_RELAY_401 -> listOf(
                wording(resources, R.string.ui_open_models_and_providers, "Open Models and providers."),
                wording(resources, R.string.ui_paste_the_key_your_server_expects_if_your_server, "Paste the key your server expects. If your server doesn't use a key, clear it.")
            )
            ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401 -> listOfNotNull(
                wording(resources, R.string.ui_open_models_and_providers_and_paste_your_key_again, "Open Models and providers and paste your key again, with nothing before or after it."),
                wording(resources, R.string.ui_check_that_the_key_is_for_and_that_it, "Check that the key is for %1\$s and that it hasn't been deleted.", svc),
                keyStep
            )
            ProviderErrorCategory.FORBIDDEN_403 -> listOfNotNull(
                wording(resources, R.string.ui_check_that_your_key_can_use_this_model_some, "Check that your key can use this model. Some models need a paid plan or a verified account."),
                wording(resources, R.string.ui_pick_another_model_or_tap_find_models_to_see, "Pick another model, or tap Find models to see what your key can use."),
                keyStep
            )
            ProviderErrorCategory.CONTENT_FILTERED -> listOf(
                wording(resources, R.string.ui_reword_the_message_and_send_it_again, "Reword the message and send it again."),
                wording(resources, R.string.ui_or_pick_another_model, "Or pick another model.")
            )
            ProviderErrorCategory.QUOTA_DAILY_429 -> listOf(
                wording(resources, R.string.ui_wait_until_the_daily_limit_resets_usually_the_next, "Wait until the daily limit resets, usually the next day."),
                wording(resources, R.string.ui_or_switch_to_another_service_or_a_model_on, "Or switch to another provider or a model on your PC. Pagoda never switches to a paid provider by itself.")
            )
            ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429 -> listOf(
                waitStep(error.retryAfterSeconds, resources, wording(resources, R.string.ui_wait_a_minute_then_tap_try_again, "Wait a minute, then tap Try again.")),
                wording(resources, R.string.ui_shorter_messages_and_fewer_images_use_less_of_the, "Shorter messages and fewer images use less of the limit.")
            )
            ProviderErrorCategory.SERVER_5XX -> listOf(
                waitStep(error.retryAfterSeconds, resources, wording(resources, R.string.ui_wait_a_moment_then_tap_try_again, "Wait a moment, then tap Try again.")),
                wording(resources, R.string.ui_if_it_keeps_failing_pick_another_model, "If it keeps failing, pick another model.")
            )
            ProviderErrorCategory.NETWORK_TIMEOUT -> if (NetworkErrorClassifier.lostAfterSending(error) && ownServer) {
                listOf(
                    wording(resources, R.string.ui_wait_a_moment_then_tap_try_again, "Wait a moment, then tap Try again."),
                    // A server that had started to reply was running. One that got no further may have just stopped.
                    if (error.lastStep == RequestStep.REPLY_STARTED) wording(resources, R.string.ui_or_pick_a_smaller_model, "Or pick a smaller model.")
                    else wording(resources, R.string.error_step_server_still_running, "If it keeps failing, check that the server is still running.")
                )
            } else if (NetworkErrorClassifier.lostAfterSending(error)) {
                networkSteps(NetworkErrorClassifier.OTHER, ownServer = false, resources)
            } else {
                networkSteps(error.sourceLayer, ownServer, resources)
            }
            ProviderErrorCategory.CANCELLED -> listOf(wording(resources, R.string.ui_tap_try_again_to_send_it_again, "Tap Try again to send it again."))
            ProviderErrorCategory.UNKNOWN_PROTOCOL -> listOf(
                wording(resources, R.string.ui_check_the_server_address_in_models_and_providers, "Check the server address in Models and providers."),
                wording(resources, R.string.ui_check_the_format_most_services_use_openai_claude_models, "Check the format: most providers use OpenAI, Claude models use Anthropic."),
                wording(resources, R.string.ui_if_it_keeps_happening_tap_copy_details_and_keep, "If it keeps happening, tap Copy details and keep it for help.")
            )
            ProviderErrorCategory.OUT_OF_CREDITS -> listOf(
                wording(resources, R.string.ui_add_credits_or_turn_on_billing_on, "Add credits or turn on billing on %1\$s.", site),
                wording(resources, R.string.error_step_subscription, "A paid chat subscription usually doesn’t include API use, which the provider bills separately."),
                wording(resources, R.string.ui_or_pick_a_service_with_a_free_tier_or, "Or pick a provider with a free tier, or a model on your PC."),
                wording(resources, R.string.ui_orbit_never_pays_for_anything_and_never_switches_services, "Pagoda never pays for anything and never switches providers by itself.")
            )
            ProviderErrorCategory.PAYMENT_REQUIRED_402 -> listOf(
                wording(resources, R.string.ui_check_the_plan_balance_and_billing_status_on, "Check the plan, balance and billing status on %1\$s.", site),
                wording(resources, R.string.error_step_subscription, "A paid chat subscription usually doesn’t include API use, which the provider bills separately."),
                wording(resources, R.string.ui_if_you_have_credits_check_that_your_plan_includes, "If you have credits, check that your plan includes this model."),
                wording(resources, R.string.ui_if_the_account_looks_fine_there_contact_support_with, "If the account looks fine there, contact %1\$s support with the error details.", svc),
                wording(resources, R.string.ui_orbit_never_pays_for_anything_or_changes_plans_by, "Pagoda never pays for anything or changes plans by itself.")
            )
            ProviderErrorCategory.BILLING_NOT_VERIFIED -> listOf(
                wording(resources, R.string.ui_open_and_check_the_payment_method_or_account_verification, "Open %1\$s and check the payment method or account verification on its billing page.", site),
                wording(resources, R.string.ui_a_free_allowance_won_t_work_until_that_check, "A free allowance won't work until that check passes."),
                wording(resources, R.string.ui_if_the_account_looks_fine_there_contact_support_and, "If the account looks fine there, contact %1\$s support and include the text under Details.", svc),
                wording(resources, R.string.ui_orbit_never_pays_for_anything_and_never_switches_services, "Pagoda never pays for anything and never switches providers by itself.")
            )
            ProviderErrorCategory.MODEL_NOT_FOUND -> if (ownServer) {
                listOf(
                    wording(resources, R.string.ui_make_sure_the_model_is_downloaded_and_loaded_in, "Make sure the model is downloaded and loaded in LM Studio or Ollama."),
                    wording(resources, R.string.ui_then_open_models_and_providers_and_tap_find_models, "Then open Models and providers and tap Find models.")
                )
            } else {
                listOf(
                    wording(resources, R.string.ui_open_models_and_providers_and_tap_find_models_to, "Open Models and providers and tap Find models to see what your key can use."),
                    wording(resources, R.string.ui_pick_one_of_those_models_or_check_the_spelling, "Pick one of those models, or check the spelling of the model name.")
                )
            }
            ProviderErrorCategory.CONTEXT_TOO_LONG -> listOf(
                wording(resources, R.string.ui_start_a_new_chat_or_remove_large_files_from, "Start a new chat, or remove large files from this one."),
                wording(resources, R.string.ui_or_pick_a_model_that_can_read_more_at, "Or pick a model that can read more at once.")
            )
            ProviderErrorCategory.REQUEST_TOO_LARGE -> listOf(
                wording(resources, R.string.ui_remove_large_images_or_files, "Remove large images or files."),
                wording(resources, R.string.ui_or_split_the_message_into_smaller_parts, "Or split the message into smaller parts.")
            )
            ProviderErrorCategory.OVERLOADED -> listOf(
                waitStep(error.retryAfterSeconds, resources, wording(resources, R.string.ui_wait_a_minute_then_tap_try_again, "Wait a minute, then tap Try again.")),
                wording(resources, R.string.ui_or_pick_another_model_for_now, "Or pick another model for now.")
            )
            ProviderErrorCategory.REGION_UNAVAILABLE -> listOf(
                wording(resources, R.string.ui_this_service_isn_t_offered_where_you_are, "This provider isn't offered where you are."),
                wording(resources, R.string.ui_pick_another_service_or_a_model_on_your_pc, "Pick another provider, or a model on your PC.")
            )
            ProviderErrorCategory.INTERRUPTED -> listOf(
                wording(resources, R.string.ui_the_part_that_arrived_is_kept_but_it_may, "The part that arrived is kept, but it may stop mid-sentence."),
                wording(resources, R.string.ui_tap_try_again_for_a_full_answer, "Tap Try again for a full reply."),
                wording(resources, R.string.ui_if_it_keeps_happening_check_your_connection_or_pick, "If it keeps happening, check your network or pick another model.")
            )
        }
    }

    /**
     * Steps for a saved diagnostics entry, matching what the chat card showed for the same failure: "own server"
     * means no named service and a private (loopback or home Wi-Fi) address, as in the chat screen. A saved entry
     * keeps only host:port, and Pagoda reaches private servers over plain http, so that is how it is checked.
     */
    fun steps(entry: ErrorLogEntry, keyPage: String? = null, resources: Resources? = null): List<String> {
        val host = entry.serverHost.trim()
        val ownServer = entry.service == null && host.isNotEmpty() &&
            LocalServerPresets.isPrivateServer("http://$host")
        return steps(
            error = ProviderError(
                category = entry.category,
                httpStatus = entry.httpStatus,
                userMessage = entry.message,
                technicalDetail = entry.detail,
                retryAfterSeconds = entry.retryAfterSeconds,
                sourceLayer = entry.sourceLayer,
                lastStep = entry.lastStep
            ),
            serviceName = entry.service,
            keyPage = keyPage,
            ownServer = ownServer,
            resources = resources
        )
    }

    private fun networkSteps(layer: String, ownServer: Boolean, resources: Resources?): List<String> = when (layer) {
        // Pagoda itself closed. Nothing is known to be wrong with the connection.
        "local_lifecycle" -> emptyList()
        NetworkErrorClassifier.DNS -> listOf(
            wording(resources, R.string.ui_check_that_wi_fi_or_mobile_data_is_on, "Check that Wi-Fi or mobile data is on."),
            wording(resources, R.string.ui_if_you_typed_the_address_check_its_spelling_in, "If you typed the address, check its spelling in Models and providers.")
        )
        NetworkErrorClassifier.REFUSED -> if (ownServer) {
            listOf(
                wording(resources, R.string.ui_make_sure_the_server_is_running_on_your_pc, "Make sure the server is running on your PC, with its local server turned on."),
                wording(resources, R.string.ui_check_that_this_phone_is_on_the_same_wi, "Check that this phone is on the same Wi-Fi and that the PC address is right."),
                wording(resources, R.string.ui_then_tap_try_again, "Then tap Try again.")
            )
        } else {
            listOf(
                wording(resources, R.string.ui_check_the_address_in_models_and_providers, "Check the address in Models and providers."),
                wording(resources, R.string.ui_wait_a_moment_then_tap_try_again, "Wait a moment, then tap Try again.")
            )
        }
        NetworkErrorClassifier.TIMEOUT -> if (ownServer) {
            listOf(
                wording(resources, R.string.ui_big_models_can_take_a_while_to_load_on, "Big models can take a while to load on a PC. Wait for it to finish, then tap Try again."),
                wording(resources, R.string.ui_or_pick_a_smaller_model, "Or pick a smaller model.")
            )
        } else {
            listOf(
                wording(resources, R.string.ui_tap_try_again, "Tap Try again."),
                wording(resources, R.string.ui_if_it_keeps_timing_out_try_a_smaller_or, "If it keeps timing out, try a smaller or faster model.")
            )
        }
        NetworkErrorClassifier.TLS -> listOf(
            wording(resources, R.string.ui_check_that_the_phone_s_date_and_time_are, "Check that the phone's date and time are right."),
            wording(resources, R.string.ui_try_another_network_some_public_wi_fi_blocks_secure, "Try another network. Some public Wi-Fi blocks secure addresses.")
        )
        NetworkErrorClassifier.UNREACHABLE -> listOf(
            wording(resources, R.string.ui_check_that_this_phone_and_the_server_are_on, "Check that this phone and the server are on the same network."),
            wording(resources, R.string.ui_check_the_address_in_models_and_providers, "Check the address in Models and providers.")
        )
        else -> if (ownServer) {
            listOf(
                wording(resources, R.string.ui_make_sure_the_server_on_your_pc_is_running, "Make sure the server on your PC is running."),
                wording(resources, R.string.ui_check_that_this_phone_can_reach_it_then_tap, "Check that this phone can reach it, then tap Try again.")
            )
        } else {
            listOf(
                wording(resources, R.string.ui_check_your_connection, "Check your network."),
                wording(resources, R.string.ui_then_tap_try_again, "Then tap Try again.")
            )
        }
    }

    private fun waitStep(retryAfterSeconds: Int?, resources: Resources?, fallback: String): String = when {
        retryAfterSeconds == null || retryAfterSeconds <= 0 -> fallback
        else -> wording(resources, R.string.ui_wait_then_tap_try_again, "Wait %1\$s, then tap Try again.",
            if (resources == null) RetryAfterPolicy.describeWait(retryAfterSeconds) else when {
                retryAfterSeconds <= 1 -> resources.getString(R.string.ui_about_1_second)
                retryAfterSeconds < 90 -> resources.getString(R.string.ui_about_1_d_seconds, retryAfterSeconds)
                retryAfterSeconds < 90 * 60 -> resources.getString(R.string.ui_about_1_d_minutes, (retryAfterSeconds + 59) / 60)
                else -> resources.getString(R.string.ui_about_1_d_hours, (retryAfterSeconds + 3599L) / 3600)
            })

    }

    private fun wording(resources: Resources?, label: Int, english: String, vararg values: Any): String =
        resources?.getString(label, *values) ?: if (values.isEmpty()) english
        else String.format(Locale.ROOT, english, *values)

    /**
     * The text behind "Copy details": enough to understand or report the problem, with no chat text and no keys.
     * [appVersion] is the version name shown in About.
     */
    fun report(entry: ErrorLogEntry, appVersion: String, timeZone: TimeZone = TimeZone.getDefault()): String =
        buildString {
            appendLine("Pagoda error report")
            appendLine("Time: ${formatTime(entry.atEpochMs, timeZone)}")
            appendLine("Problem: ${entry.title}")
            appendLine("Provider: ${entry.service ?: entry.serverHost.ifEmpty { "Your server" }}")
            if (entry.modelId.isNotBlank()) appendLine("Model: ${entry.modelId}")
            entry.httpStatus?.let { appendLine("Status: $it") }
            appendLine("Where: ${entry.sourceLayer}")
            entry.lastStep?.let { appendLine(lastStepText(it)) }
            entry.retryAfterSeconds?.let { appendLine("Retry after: $it s") }
            appendLine("Message: ${entry.message}")
            if (entry.detail.isNotBlank()) appendLine("Details: ${entry.detail}")
            appendLine("App: Pagoda $appVersion")
            append("Chat text and API keys are never included.")
        }

    /** What the failed request had done, for "Details" and the copied report, which stays English. */
    fun lastStepText(step: RequestStep, resources: Resources? = null): String {
        val (id, english) = when (step) {
            RequestStep.CONNECTING -> R.string.error_step_connecting to "Last step: connecting. The request wasn't sent."
            RequestStep.CONNECTED -> R.string.error_step_connected to
                "Last step: connected. The request may not have been sent in full."
            RequestStep.SENT -> R.string.error_step_sent to "Last step: request sent. No reply had started."
            RequestStep.REPLY_STARTED -> R.string.error_step_reply_started to "Last step: the provider had started to answer."
        }
        return resources?.getString(id) ?: english
    }

    /** Every entry, newest first, for "Copy all" and "Share" in the error log. */
    fun reportAll(entries: List<ErrorLogEntry>, appVersion: String, timeZone: TimeZone = TimeZone.getDefault()): String =
        if (entries.isEmpty()) {
            "Pagoda error log is empty."
        } else {
            entries.joinToString("\n\n") { report(it, appVersion, timeZone) }
        }

    fun formatTime(epochMs: Long, timeZone: TimeZone = TimeZone.getDefault()): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { this.timeZone = timeZone }.format(Date(epochMs))

    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host }.getOrNull()?.removePrefix("www.") ?: url
}
