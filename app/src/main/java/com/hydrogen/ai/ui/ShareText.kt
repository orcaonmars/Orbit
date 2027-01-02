package com.hydrogen.ai.ui

import android.content.res.Resources
import com.hydrogen.ai.R
import com.hydrogen.ai.model.Persona
import com.hydrogen.ai.model.PersonaShareCodec
import com.hydrogen.ai.model.PromptPackCodec
import com.hydrogen.ai.model.ShareWords

/** What Pagoda writes around shared chats and answers, in the phone's language. */
internal fun shareWords(resources: Resources) = ShareWords(
    question = resources.getString(R.string.share_question),
    answer = resources.getString(R.string.share_answer),
    shortened = resources.getString(R.string.share_shortened),
    untitled = resources.getString(R.string.share_untitled_chat),
    exported = resources.getString(R.string.share_exported),
    you = resources.getString(R.string.ui_you),
    assistant = resources.getString(R.string.share_assistant),
    attachments = resources.getString(R.string.share_attachments),
    attachment = resources.getString(R.string.share_attachment),
    separator = resources.getString(R.string.share_separator),
    failed = resources.getString(R.string.share_failed),
    cancelled = resources.getString(R.string.share_cancelled),
    inProgress = resources.getString(R.string.share_in_progress),
    sources = resources.getString(R.string.share_sources)
)

/** How to use a shared assistant, then its code; importing the whole message works. Null if it can't be shared. */
internal fun personaShareText(resources: Resources, persona: Persona): String? {
    val code = runCatching { PersonaShareCodec.encode(PersonaShareCodec.fromPersona(persona)) }.getOrNull() ?: return null
    return resources.getString(R.string.share_persona_text, persona.name) + "\n\n" + code
}

/** The same for up to [PromptPackCodec.MAX_PROMPTS] prompts. */
internal fun promptPackShareText(resources: Resources, prompts: List<PromptPackCodec.SharedPrompt>): String =
    resources.getQuantityString(R.plurals.share_prompts_text, prompts.size, prompts.size) + "\n\n" + PromptPackCodec.encode(prompts)
