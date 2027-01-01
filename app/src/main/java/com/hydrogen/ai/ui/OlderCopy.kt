package com.hydrogen.ai.ui

import com.hydrogen.ai.R

/**
 * Error messages as earlier versions worded them. A failed message keeps its English text in the saved chat, so without
 * these an older chat would switch to English on a phone set to Chinese. Nothing new is written with this wording.
 */
internal object OlderCopy {
    const val MAY_COUNT_IT = " The service may still count it."
    const val MAY_STILL_COUNT = "The service may still count requests that didn't finish."

    val messages: Map<String, Int> = mapOf(
        "Your message was sent, but the connection ended before a reply arrived." to R.string.error_lost_sent,
        "The reply started, but the connection ended before it was complete." to R.string.error_lost_reply_started,
        "Enter the service's address, starting with https://, in Models and providers." to R.string.ui_enter_the_service_s_address_starting_with_https_in,
        "Previous status was STREAMING; partial response preserved without fabrication." to R.string.reply_interrupted_partial,
        "Previous status was DISPATCHED; partial response preserved without fabrication." to R.string.reply_interrupted_nothing,
        "Orbit closed before this reply finished. The service may still have finished and counted it. Tap " +
            "Try again to send it again." to R.string.reply_interrupted_outcome_unknown,
        "The service took too long to finish. Tap Try again or try a smaller model." to R.string.ui_the_service_took_too_long_to_finish_tap_try,
        "Connection ended early." to R.string.locale_connection_ended_early,
        "Orbit couldn't find a chat service at this address. Check the server address in Models and " +
            "providers." to R.string.locale_orbit_couldn_t_find_a_chat_service_at,
        "The AI service's safety filter blocked this reply. Try rewording your message." to R.string.locale_the_ai_service_s_safety_filter_blocked_this,
        "The model or provider rejected this reasoning setting. Select Automatic in the composer or " +
            "Models and providers, then retry." to R.string.locale_the_model_or_provider_rejected_this_reasoning_setting,
        "The provider behind this model is rate-limited right now. That limit is shared by everyone using " +
            "the model, so it is not your key or your quota. Try again shortly, or pick openrouter/free, " +
            "which sends the chat to a free model that is available." to R.string.locale_the_provider_behind_this_model_is_rate_limited,
        "The provider behind this model is rate-limited right now. That limit is shared by everyone using " +
            "the model, so it is not your key or your quota. Try again shortly, or pick another model." to R.string.locale_the_provider_behind_this_model_is_rate_limited_032548c,
        "The service reports a daily quota limit for this model or account. Check its reset time. Orbit " +
            "never switches to a paid service on its own." to R.string.locale_the_service_reports_a_daily_quota_limit_for,
        "This chat is longer than the model can read at once. Start a new chat, remove large attachments, " +
            "or pick a model that reads more." to R.string.locale_this_chat_is_longer_than_the_model_can,
        "Your account with this service is out of credits or has no billing set up. Add credits on its " +
            "website, or pick another service. Orbit never pays for anything." to R.string.locale_your_account_with_this_service_is_out_of,
        "The service refused to make this picture. Describe it differently, then try again." to R.string.picture_refused,
        "The service answered without a picture. It may still charge for the request." to R.string.picture_none,
        "The picture was too large for Orbit to receive. The service may still charge for it." to R.string.picture_too_large,
        "This service doesn’t offer that image model. Choose another one." to R.string.picture_not_offered,
        "Add your API key for this service first. Nothing was sent." to R.string.picture_no_key,
    )

    /** The same with a provider's name in it. */
    val named: List<Pair<String, Int>> = listOf(
        "The reply from %1\$s was cut off before it finished. What arrived is kept above. Tap Try again for a " +
            "full answer." to R.string.error_reply_cut_off,
        "Orbit couldn't reach %1\$s. Check your connection, then try again." to R.string.ui_orbit_couldn_t_reach_check_your_connection_then_try,
        "%1\$s refused the connection. Check the address, or try again in a moment." to R.string.ui_refused_the_connection_check_the_address_or_try_again,
        "The secure connection to %1\$s failed. Check the phone's date and time, and try another network." to R.string.ui_the_secure_connection_to_failed_check_the_phone_s,
        "%1\$s couldn't handle this request, so retrying it unchanged won't help. Try a shorter message, " +
            "fewer attachments or another model." to R.string.locale_couldn_t_handle_this_request_so_retrying_it,
        "%1\$s couldn't verify the billing or payment method on your account, so it turned this request " +
            "away before it reached a model. This is not used-up usage, and free allowance can't be used " +
            "until the check passes. Check the payment method on the %2\$s website." to R.string.locale_couldn_t_verify_the_billing_or_payment_method,
        "%1\$s doesn't allow Orbit to connect to this endpoint (it requires a supported coding client). " +
            "Pick another service." to R.string.locale_doesn_t_allow_orbit_to_connect_to_this,
        "%1\$s doesn't have this model, or your key can't use it. Pick another model, or tap Find models " +
            "in Models and providers." to R.string.locale_doesn_t_have_this_model_or_your_key,
        "%1\$s gives this model no free quota on your plan (its limit is 0), so it is not that your quota " +
            "is used up. Pick a model the free tier includes, or turn on billing with %2\$s yourself." to R.string.locale_gives_this_model_no_free_quota_on_your,
        "%1\$s has no provider for this model that your account's privacy settings allow. This is not a " +
            "limit. Change the privacy or guardrail settings on the %2\$s website, or pick another model." to R.string.locale_has_no_provider_for_this_model_that_your,
        "%1\$s isn't available in your country or region. Pick another service." to R.string.locale_isn_t_available_in_your_country_or_region,
        "%1\$s reports that your plan allowance and your balance are both used up. A zero balance alone " +
            "doesn't cause this while allowance is left. Check usage on the %2\$s dashboard, wait for the " +
            "allowance to reset, or add balance there. Orbit never pays for anything." to R.string.locale_reports_that_your_plan_allowance_and_your_balance,
        "%1\$s returned a payment-required response, but it didn't confirm that your credits are " +
            "exhausted. Check your plan, balance and payment status on its dashboard, or pick another model." to R.string.locale_returned_a_payment_required_response_but_it_didn,
        "The model provider behind %1\$s failed on this request. That is not your key or your allowance. " +
            "Try again in a moment, or pick another model." to R.string.locale_the_model_provider_behind_failed_on_this_request,
        "Your %1\$s account is out of credits or has no billing set up. Add credits on the %1\$s website, " +
            "or pick another service. Orbit never pays for anything." to R.string.locale_your_account_is_out_of_credits_or_has,
        "Your %1\$s key doesn't have permission to chat. Make a key with the inference scope on the %1\$s " +
            "website and paste it in Models and providers." to R.string.locale_your_key_doesn_t_have_permission_to_chat,
        "The service sent back no notes for photos %1\$s to %2\$s." to R.string.photo_no_notes,
    )
}
