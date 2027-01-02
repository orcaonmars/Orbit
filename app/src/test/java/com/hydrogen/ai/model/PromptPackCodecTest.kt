package com.hydrogen.ai.model

import com.hydrogen.ai.model.PromptPackCodec.SharedPrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class PromptPackCodecTest {

    @Test
    fun libraryTextClippingPreservesEmojiBoundaries() {
        val emoji = "\uD83D\uDE00"
        val prefix = "x".repeat(PromptLibrary.MAX_TEXT_LENGTH - 1)
        val text = prefix + emoji
        val added = PromptLibrary.add(emptyList(), text, "emoji")
        assertEquals(prefix, added.single().text)
        assertEquals(added, PromptLibrary.decode(PromptLibrary.encode(added)))

        val stored = SavedPrompt("stored", "Body", text)
        assertEquals(
            listOf(stored.copy(text = prefix)),
            PromptLibrary.decode(PromptLibrary.encode(listOf(stored)))
        )

        val (merged, count) = PromptPackCodec.mergeInto(emptyList(), listOf(SharedPrompt("Body", text)), "imp")
        assertEquals(1, count)
        assertEquals(prefix, merged.single().text)

        val previewPrefix = "x".repeat(179)
        assertEquals(previewPrefix, PromptLibrary.preview(SavedPrompt("preview", "Body", previewPrefix + emoji)))
        val fitting = "x".repeat(PromptLibrary.MAX_TEXT_LENGTH - 2) + emoji
        assertEquals(fitting, PromptLibrary.add(emptyList(), fitting, "fits").single().text)
        val fittingPreview = "x".repeat(178) + emoji
        assertEquals(fittingPreview, PromptLibrary.preview(SavedPrompt("fits", "Body", fittingPreview)))
    }

    @Test
    fun templateEditsSurviveExamplesAndRepeatedPackImportsWithCollidingIds() {
        val original = "Use {{Topic}} / {{ topic }}\n{{empty}}|{{body}}|{{a.b}}"
        val edited = original + "\n末尾 😀"
        val other = "Other {{recipient}}\n{{_}}"
        val saved = PromptLibrary.add(PromptLibrary.add(emptyList(), original, "draft"), other, "other")
        val updated = PromptLibrary.add(PromptLibrary.remove(saved, "draft"), edited, "draft")
        assertEquals(listOf(edited, other), updated.map { it.text })

        val exported = PromptPackCodec.encode(PromptPackCodec.fromSaved(updated))
        val shared = PromptPackCodec.decode(exported).getOrThrow()
        val (imported, importedCount) = PromptPackCodec.mergeInto(emptyList(), shared, "ex")
        assertEquals(2, importedCount)
        assertEquals(listOf("ex-0", "ex-1"), imported.map { it.id })
        val expanded = PromptTemplate.withExamples(imported, "ex")
        val expectedTexts = PromptTemplate.EXAMPLES.reversed() + listOf(edited, other)
        assertEquals(expectedTexts, expanded.map { it.text })
        val reloaded = PromptLibrary.decode(PromptLibrary.encode(expanded))!!
        assertEquals(expectedTexts, reloaded.map { it.text })
        assertEquals(expanded, reloaded)
        assertEquals(expanded.size, expanded.map { it.id }.distinct().size)

        val reshared = PromptPackCodec.decode(
            PromptPackCodec.encode(PromptPackCodec.fromSaved(reloaded))
        ).getOrThrow()
        val existing = listOf(SavedPrompt("base", "Existing", "Keep existing"))
        val (merged, added) = PromptPackCodec.mergeInto(existing, reshared, "roundtrip")
        assertEquals(expanded.size, added)
        assertEquals(expectedTexts + "Keep existing", merged.map { it.text })
        val (again, addedAgain) = PromptPackCodec.mergeInto(merged, reshared, "roundtrip")
        assertEquals(0, addedAgain)
        assertEquals(merged, again)
        assertEquals(merged, PromptLibrary.decode(PromptLibrary.encode(merged)))

        val template = merged.first { it.text == edited }.text
        assertEquals(listOf("Topic", "empty", "body"), PromptTemplate.variables(template))
        assertEquals(
            "Use ___ / ___ ___|___|{{a.b}} 末尾 😀",
            PromptTemplate.blanked(template)
        )
        val filled = PromptTemplate.fill(
            template,
            linkedMapOf("topic" to "{{body}}", "empty" to "", "body" to "一行目 😀\n二行目 \$5 \\ end")
        )
        assertEquals(
            "Use {{body}} / {{body}}\n|一行目 😀\n二行目 \$5 \\ end|{{a.b}}\n末尾 😀",
            filled
        )
        assertEquals(template, PromptTemplate.fill(template, emptyMap()))
        assertEquals("notes\n\n$filled", PromptLibrary.insertIntoDraft("notes  \n", filled))
        assertEquals(listOf("recipient"), PromptTemplate.variables(merged.first { it.text == other }.text))
    }

    private fun rawCode(json: String): String =
        PromptPackCodec.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())

    private fun error(text: String): String =
        PromptPackCodec.decode(text).exceptionOrNull()?.message ?: "no error"

    @Test
    fun encodeDropsTrailingPromptsToFitUtf8TokenLimit() {
        val prompts = (1..8).map {
            SharedPrompt("P$it", "$it " + "日".repeat(3990))
        }
        val code = PromptPackCodec.encode(prompts)
        assertTrue(code.length - PromptPackCodec.PREFIX.length <= PromptPackCodec.MAX_TOKEN)
        assertEquals(prompts.take(7), PromptPackCodec.decode(code).getOrThrow())
    }

    @Test
    fun importedTitleDoesNotSplitEmojiWhenShortenedAndReshared() {
        val prompt = SharedPrompt("a".repeat(38) + "\uD83D\uDE00 tail", "Body")
        val imported = PromptPackCodec.decode(PromptPackCodec.encode(listOf(prompt))).getOrThrow()
        val (merged, added) = PromptPackCodec.mergeInto(emptyList(), imported, "imp")
        val expectedTitle = "a".repeat(38) + "…"
        assertEquals(1, added)
        assertEquals(expectedTitle, merged.single().title)
        val reshared = PromptPackCodec.decode(
            PromptPackCodec.encode(PromptPackCodec.fromSaved(merged))
        ).getOrThrow()
        assertEquals(listOf(SharedPrompt(expectedTitle, "Body")), reshared)
    }

    @Test
    fun roundTripsThreePrompts() {
        val prompts = listOf(
            SharedPrompt("Summarize", "Summarize in 5 bullets:"),
            SharedPrompt("Translate", "Translate into natural English:"),
            SharedPrompt("Review", "Review this code:\n- bugs\n- security")
        )
        val code = PromptPackCodec.encode(prompts)
        assertTrue(code.startsWith(PromptPackCodec.PREFIX))
        assertTrue(code.none { it.isWhitespace() })
        assertEquals(prompts, PromptPackCodec.decode(code).getOrThrow())
    }

    @Test
    fun decodesACodeInsideASentence() {
        val code = PromptPackCodec.encode(listOf(SharedPrompt("Fix", "Fix my grammar")))
        val decoded = PromptPackCodec.decode("try this: $code thanks").getOrThrow()
        assertEquals(listOf(SharedPrompt("Fix", "Fix my grammar")), decoded)
    }

    @Test
    fun missingPrefixFails() {
        assertEquals("No Pagoda prompt pack found.", error("just some text"))
        assertEquals("This prompt pack is from a newer Pagoda version.", error("orbit-prompts:v9:abc"))
    }

    @Test
    fun damagedCodesFail() {
        assertEquals("The prompt pack is damaged.", error(PromptPackCodec.PREFIX + "!!!not*base64"))
        assertEquals("The prompt pack is damaged.", error(rawCode("hello, not json")))
        assertEquals("The prompt pack is empty.", error(PromptPackCodec.PREFIX + " next"))
        assertEquals("The prompt pack has no prompts.", error(rawCode("{\"prompts\":[]}")))
        assertEquals("The prompt pack is too long.", error(PromptPackCodec.PREFIX + "A".repeat(PromptPackCodec.MAX_TOKEN + 1)))
    }

    @Test
    fun tooManyPromptsFailOnDecodeButAreCappedOnEncode() {
        val many = (1..21).map { SharedPrompt("P$it", "Prompt number $it") }
        val items = many.joinToString(",") { "{\"title\":\"${it.title}\",\"text\":\"${it.text}\"}" }
        assertEquals("A prompt pack can hold at most 20 prompts.", error(rawCode("{\"prompts\":[$items]}")))
        val decoded = PromptPackCodec.decode(PromptPackCodec.encode(many)).getOrThrow()
        assertEquals(PromptPackCodec.MAX_PROMPTS, decoded.size)
        assertEquals(many.take(20), decoded)
    }

    @Test
    fun overLongTitleOrTextFails() {
        val longTitle = "T".repeat(PromptPackCodec.MAX_TITLE + 1)
        assertEquals(
            "Prompt titles must be 60 characters or fewer.",
            error(rawCode("{\"prompts\":[{\"title\":\"$longTitle\",\"text\":\"ok\"}]}"))
        )
        val longText = "x".repeat(PromptPackCodec.MAX_TEXT + 1)
        assertEquals(
            "Prompt texts must be 4000 characters or fewer.",
            error(rawCode("{\"prompts\":[{\"title\":\"t\",\"text\":\"$longText\"}]}"))
        )
        assertEquals(
            "Every prompt in the pack needs text.",
            error(rawCode("{\"prompts\":[{\"title\":\"t\",\"text\":\"   \"}]}"))
        )
    }

    @Test
    fun encodeDropsBlankTextsAndNamesUntitledPrompts() {
        val code = PromptPackCodec.encode(
            listOf(
                SharedPrompt("Empty", "   "),
                SharedPrompt("  ", "\n  Write a haiku about the sea and the moon and the stars tonight\nsecond line")
            )
        )
        val decoded = PromptPackCodec.decode(code).getOrThrow()
        assertEquals(1, decoded.size)
        assertEquals("Write a haiku about the sea and the moon", decoded[0].title)
        assertTrue(decoded[0].title.length <= 40)
    }

    @Test
    fun duplicatesAreKeptOnce() {
        val item = "{\"title\":\"Same\",\"text\":\"Same text\"}"
        val decoded = PromptPackCodec.decode(rawCode("{\"prompts\":[$item,$item,{\"title\":\"Same\",\"text\":\"Other\"}]}"))
            .getOrThrow()
        assertEquals(listOf(SharedPrompt("Same", "Same text"), SharedPrompt("Same", "Other")), decoded)
    }

    @Test
    fun encodeDedupesAfterCleaningBeforeCappingAtMaxPrompts() {
        val unique = (1..PromptPackCodec.MAX_PROMPTS).map { SharedPrompt("P$it", "Prompt number $it") }
        val sameAsFirstAfterCleaning = SharedPrompt("  P1\u0007 ", "\r\n Prompt number 1 \t")
        val decoded = PromptPackCodec.decode(
            PromptPackCodec.encode(listOf(unique[0], sameAsFirstAfterCleaning) + unique.drop(1))
        ).getOrThrow()
        assertEquals(unique, decoded)
    }

    @Test
    fun templateBlanksAndUnicodeSurvive() {
        val prompt = SharedPrompt("Explain ✨", "Explain {{topic}} to a {{audience}} in 日本語")
        assertEquals(listOf(prompt), PromptPackCodec.decode(PromptPackCodec.encode(listOf(prompt))).getOrThrow())
    }

    @Test
    fun encodeClipsWithoutSplittingAnEmoji() {
        val emoji = "\uD83D\uDE00"
        val code = PromptPackCodec.encode(
            listOf(
                SharedPrompt("t".repeat(PromptPackCodec.MAX_TITLE - 1) + emoji, "x".repeat(PromptPackCodec.MAX_TEXT - 1) + emoji),
                SharedPrompt("", "a".repeat(39) + emoji + " more")
            )
        )
        val decoded = PromptPackCodec.decode(code).getOrThrow()
        assertEquals(SharedPrompt("t".repeat(59), "x".repeat(3999)), decoded[0])
        assertEquals("a".repeat(39), decoded[1].title)
    }

    @Test
    fun controlCharactersAreStripped() {
        val decoded = PromptPackCodec.decode(rawCode("{\"prompts\":[{\"title\":\"A\\u0007B\",\"text\":\"x\\r\\ny\"}]}"))
            .getOrThrow()
        assertEquals(SharedPrompt("AB", "x\ny"), decoded.single())
    }

    @Test
    fun mergeAddsNewPromptsOnTopAndSkipsKnownTexts() {
        val existing = listOf(SavedPrompt("a", "Summarize", "Summarize this"))
        val imported = listOf(
            SharedPrompt("Dup", "  Summarize this  "),
            SharedPrompt("A very long imported title that is far beyond the forty character library limit", "New one")
        )
        val (merged, added) = PromptPackCodec.mergeInto(existing, imported, idPrefix = "imp-1")
        assertEquals(1, added)
        assertEquals(listOf("imp-1-1", "a"), merged.map { it.id })
        assertTrue(merged[0].title.length <= PromptLibrary.MAX_TITLE_LENGTH)
        assertEquals("New one", merged[0].text)
        val (again, addedAgain) = PromptPackCodec.mergeInto(merged, imported, idPrefix = "imp-2")
        assertEquals(0, addedAgain)
        assertEquals(merged, again)
    }

    @Test
    fun fromSavedKeepsTitleAndText() {
        val saved = listOf(SavedPrompt("id-1", "Summarize", "Summarize this"))
        assertEquals(listOf(SharedPrompt("Summarize", "Summarize this")), PromptPackCodec.fromSaved(saved))
    }

    @Test
    fun mergeAvoidsDuplicateIdsAndPreservesExistingPromptsOnReload() {
        val existing = listOf(SavedPrompt("imp-1-0", "Existing", "Existing prompt"))
        val imported = listOf(SharedPrompt("Imported", "Imported prompt"))
        val (merged, added) = PromptPackCodec.mergeInto(existing, imported, idPrefix = "imp-1")
        assertEquals(1, added)
        assertEquals(2, merged.map { it.id }.distinct().size)
        val reloaded = PromptLibrary.decode(PromptLibrary.encode(merged))
        assertEquals(merged, reloaded)
    }

    @Test
    fun mergePreservesExistingPromptsAtLibraryLimit() {
        val existing = (1..PromptLibrary.MAX_PROMPTS - 1).map {
            SavedPrompt("existing-$it", "Prompt $it", "Body $it")
        }
        val imported = listOf(
            SharedPrompt("New 1", "New body 1"),
            SharedPrompt("New 2", "New body 2")
        )
        val (merged, added) = PromptPackCodec.mergeInto(existing, imported, idPrefix = "imp-limit")
        assertEquals(1, added)
        assertEquals(PromptLibrary.MAX_PROMPTS, merged.size)
        assertEquals(existing, merged.drop(1))
    }
}
