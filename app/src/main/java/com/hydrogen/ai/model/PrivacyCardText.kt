package com.hydrogen.ai.model

import android.content.res.Resources
import com.hydrogen.ai.R
import java.util.Locale

/** English fallbacks preserve the plain JVM model API; Android renders its selected resource catalog. */
internal enum class PrivacyPhrase(val id: Int, val english: String) {
    DEST_TITLE(R.string.privacy_card_dest_title, "Where your messages go"),
    STORE_TITLE(R.string.privacy_card_store_title, "What stays on this phone"),
    PC_TITLE(R.string.privacy_card_pc_title, "Your PC"),
    MIC_TITLE(R.string.privacy_card_mic_title, "Microphone"),
    TRACKING_TITLE(R.string.privacy_card_tracking_title, "No tracking"),
    NO_TRACKING(R.string.privacy_card_no_tracking, "Orbit has no analytics or ads, and sends its makers nothing by itself. Crash reports wait for you to send or delete."),
    UPDATES(R.string.privacy_card_updates, "If you turn on update checks, Orbit asks GitHub for the newest version number at most once a day."),
    NO_BACKUP(R.string.privacy_card_no_backup, "Android cloud backup is turned off for Orbit, so your chats aren't copied to a backup account."),
    ON_DEVICE_CHAT(R.string.offline_picker_privacy, "This chat runs on your phone. Orbit does not send these messages to an online provider."),
    NO_DEVICE(R.string.privacy_card_no_device, "The on-device model isn't installed, so no messages are sent anywhere."),
    NO_PROVIDER(R.string.privacy_card_no_provider, "No model provider is set up yet, so no messages are sent anywhere."),
    DEST_PHONE(R.string.privacy_card_dest_phone, "Your messages go to this phone’s own address (%1\$s), then on to your PC if it is linked, for example over USB."),
    DEST_EMULATOR(R.string.privacy_card_dest_emulator, "Your messages go to 10.0.2.2, the computer running this emulator. Its server may forward them."),
    DEST_LAN(R.string.privacy_card_dest_lan, "Your messages go to %1\$s on your local network. They stay there unless that server forwards them."),
    HTTP_NO_KEY(R.string.privacy_card_http_no_key, "Plain http is not encrypted, so others on the same Wi-Fi could read them. Orbit sends no access key there."),
    HTTP_WARNING(R.string.privacy_card_http_warning, "Plain http is not encrypted, so others on the same Wi-Fi could read them."),
    DEST_GOOGLE(R.string.privacy_card_dest_google, "Your messages, photos and files go to Google (%1\$s) with your own API key. Google's terms apply."),
    DEST_INTERNET(R.string.privacy_card_dest_internet, "Your messages, photos and files go over the internet to %1\$s. That provider's privacy terms apply."),
    MEMORY_OFF(R.string.privacy_card_memory_off, "Memory is off, so your memory notes aren't sent."),
    MEMORY_SINGLE(R.string.privacy_card_memory_single, "Your memory note is added to saved chats without web search."),
    MEMORY_MANY(R.string.privacy_card_memory_many, "Your %1\$d memory notes are added to saved chats without web search."),
    PROFILE_SENT(R.string.privacy_card_profile_sent, "Your profile goes there too in saved chats. Web search leaves it out, and so do temporary chats by default."),
    CURRENT_ONLY(R.string.privacy_card_current_only, "Only the conversation you're in is sent, never your other chats."),
    NO_CHATS(R.string.privacy_card_no_chats, "No chats yet."),
    CHAT_ONE(R.string.privacy_card_chat_one, "1 chat, including attached photos and files."),
    CHAT_MANY(R.string.privacy_card_chat_many, "%1\$d chats, including attached photos and files."),
    NO_NOTES(R.string.privacy_card_no_notes, "No memory notes"),
    ONE_NOTE(R.string.privacy_card_one_note, "1 memory note"),
    MANY_NOTES(R.string.privacy_card_many_notes, "%1\$d memory notes"),
    NOTE_ON(R.string.privacy_card_note_on, "%1\$s."),
    NOTE_OFF(R.string.privacy_card_note_off, "%1\$s (memory is off)."),
    NO_PROMPTS(R.string.privacy_card_no_prompts, "Assistants, appearance and model settings. No saved prompts."),
    ONE_PROMPT(R.string.privacy_card_one_prompt, "1 saved prompt, plus your assistants, appearance and model settings."),
    MANY_PROMPTS(R.string.privacy_card_many_prompts, "%1\$d saved prompts, plus your assistants, appearance and model settings."),
    PROFILE_LOCAL(R.string.privacy_card_profile_local, "Your personal profile, saved only on this phone."),
    DRAFTS(R.string.privacy_card_drafts, "Unsent drafts in normal chats are saved on this phone. Temporary drafts are not. Exports leave drafts out."),
    KEYS(R.string.privacy_card_keys, "API keys are encrypted with the Android Keystore and are never shown again after you save them."),
    ONLINE_BACKUP(R.string.privacy_card_online_backup, "Online backup sends encrypted chats to the folder you set up, only when you tap Back up now."),
    SCHEDULED(R.string.privacy_card_scheduled, "Scheduled prompts send their message at the times you set, also while Orbit is closed."),
    TOOLS_SENT(R.string.privacy_card_tools_sent, "Tool servers you added get what a model sends to their tools. What a tool answers goes to your model."),
    TOOLS_KEPT(R.string.privacy_card_tools_kept, "Tool server addresses, keys and sign-ins are encrypted here. Chats keep which tools ran and what they got."),
    MIC_VISIBLE(R.string.privacy_card_mic_visible, "Dictation and voice chat use the microphone only while the recording bar or voice chat is on screen."),
    MIC_RECOGNIZER(R.string.privacy_card_mic_recognizer, "Your phone's speech recognizer turns what you say into text, on the phone when it can."),
    MIC_DICTATION_AUDIO(R.string.privacy_card_mic_dictation_audio, "Orbit never saves the audio from dictation."),
    MIC_LECTURE_VISIBLE(R.string.privacy_card_mic_lecture_visible, "A lecture you start can continue in the background with a recording notification and Stop action."),
    MIC_LECTURE_LOCAL(R.string.privacy_card_mic_lecture_local, "Lecture audio, transcripts and study notes stay on this phone, are processed offline and can be deleted in Lectures."),
    MIC_LECTURE_MODEL(R.string.privacy_card_mic_lecture_model, "The speech model downloads only when you ask."),
    MIC_LIVE(R.string.privacy_card_mic_live, "Live voice is different: while it is on, your voice goes straight to OpenAI with your key."),
    MIC_DRAFT(R.string.privacy_card_mic_draft, "Dictated words stay in the message box until you send them."),
    PC_NONE(R.string.privacy_card_pc_none, "No PC is paired, so Orbit doesn't talk to any computer."),
    PC_DESKTOP(R.string.privacy_card_pc_desktop, "Orbit Desktop is paired. Orbit contacts it only while you have it open, over an encrypted session."),
    PC_SYNC(R.string.privacy_card_pc_sync, "While Orbit is open, the chats you chose are kept the same on your PC, encrypted on the way."),
    PC_FILE(R.string.privacy_card_pc_file, "Your PC is paired for file sharing. Orbit contacts it only when you ask, over an encrypted session."),
    PC_APPROVE(R.string.privacy_card_pc_approve, "Nothing happens on the PC until it's approved there.")
}

internal class PrivacyCardText(private val resources: Resources?) {
    operator fun invoke(phrase: PrivacyPhrase, vararg args: Any): String =
        resources?.getString(phrase.id, *args) ?: String.format(Locale.ROOT, phrase.english, *args)
}
