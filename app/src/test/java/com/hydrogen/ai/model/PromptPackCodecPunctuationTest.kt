package com.hydrogen.ai.model

import com.hydrogen.ai.model.PromptPackCodec.SharedPrompt
import org.junit.Assert.assertEquals
import org.junit.Test

class PromptPackCodecPunctuationTest {

    private val prompt = SharedPrompt("Fix", "Fix my grammar and keep my tone")
    private val code = PromptPackCodec.encode(listOf(prompt))

    @Test
    fun codeEndingASentenceStillDecodes() {
        assertEquals(listOf(prompt), PromptPackCodec.decode("Here are my prompts: $code.").getOrThrow())
    }

    @Test
    fun codeWrappedInBackticksOrParenthesesStillDecodes() {
        assertEquals(listOf(prompt), PromptPackCodec.decode("Try `$code` today").getOrThrow())
        assertEquals(listOf(prompt), PromptPackCodec.decode("(pack: $code)").getOrThrow())
        assertEquals(listOf(prompt), PromptPackCodec.decode("\"$code\",").getOrThrow())
    }

    @Test
    fun paddedCodeFollowedByPunctuationStillDecodes() {
        assertEquals(listOf(prompt), PromptPackCodec.decode("$code==!").getOrThrow())
    }

    @Test
    fun onlyPunctuationAfterThePrefixIsStillDamaged() {
        assertEquals(
            "The prompt pack is damaged.",
            PromptPackCodec.decode(PromptPackCodec.PREFIX + ").").exceptionOrNull()?.message
        )
    }
}
