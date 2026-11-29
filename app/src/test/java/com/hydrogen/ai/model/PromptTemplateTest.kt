package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptTemplateTest {

    @Test
    fun no_placeholders_means_no_variables() {
        assertTrue(PromptTemplate.variables("Summarise this article").isEmpty())
    }

    @Test
    fun variables_keep_first_appearance_order_without_duplicates() {
        assertEquals(
            listOf("topic", "audience"),
            PromptTemplate.variables("Explain {{topic}} to {{audience}}. Keep {{topic}} short.")
        )
    }

    @Test
    fun spaces_inside_braces_are_trimmed() {
        assertEquals(listOf("topic"), PromptTemplate.variables("{{ topic }} and {{topic}}"))
    }

    @Test
    fun invalid_placeholders_are_plain_text() {
        val long = "a".repeat(33)
        assertTrue(PromptTemplate.variables("{{}} {{  }} {{a.b}} {{$long}} {{a{b}}").isEmpty())
        // Triple braces must not crash; the inner {{x}} is the variable.
        assertEquals(listOf("x"), PromptTemplate.variables("{{{x}}}"))
    }

    @Test
    fun at_most_max_variables_are_returned() {
        val text = (1..12).joinToString(" ") { "{{v$it}}" }
        assertEquals(PromptTemplate.MAX_VARIABLES, PromptTemplate.variables(text).size)
        assertEquals("v1", PromptTemplate.variables(text).first())
    }

    @Test
    fun fill_replaces_every_occurrence() {
        assertEquals(
            "Explain tides to kids. Keep tides short.",
            PromptTemplate.fill("Explain {{topic}} to {{ audience }}. Keep {{topic}} short.", mapOf("topic" to "tides", "audience" to "kids"))
        )
    }

    @Test
    fun missing_values_stay_as_written() {
        assertEquals("Hi Ana, re {{ subject }}", PromptTemplate.fill("Hi {{name}}, re {{ subject }}", mapOf("name" to "Ana")))
    }

    @Test
    fun values_are_never_filled_again() {
        assertEquals("say {{b}} then {{b}}", PromptTemplate.fill("say {{a}} then {{b}}", mapOf("a" to "{{b}}")))
        assertEquals("cost \$5 \\ more", PromptTemplate.fill("cost {{p}}", mapOf("p" to "\$5 \\ more")))
    }

    @Test
    fun empty_values_leave_text_unchanged() {
        val text = "Translate {{text}} into {{target_language}}"
        assertEquals(text, PromptTemplate.fill(text, emptyMap()))
    }

    @Test
    fun examples_all_have_blanks_and_are_added_once() {
        PromptTemplate.EXAMPLES.forEach { assertTrue(it, PromptTemplate.variables(it).isNotEmpty()) }
        val once = PromptTemplate.withExamples(emptyList(), "ex")
        assertEquals(PromptTemplate.EXAMPLES.size, once.size)
        assertEquals(once, PromptTemplate.withExamples(once, "ex2"))
        assertEquals(listOf("recipient", "subject"), PromptTemplate.variables(PromptTemplate.EXAMPLES[0]))
    }

    @Test
    fun blanked_preview_hides_braces_on_one_line() {
        assertEquals("Plan a ___-day trip to ___.", PromptTemplate.blanked("Plan a {{days}}-day trip to {{ place }}."))
        assertEquals("Translate into ___: ___ {{a.b}}", PromptTemplate.blanked("Translate into {{language}}:\n\n{{text}} {{a.b}}"))
    }

    @Test
    fun labels_read_like_words() {
        assertEquals("Topic", PromptTemplate.label("topic"))
        assertEquals("Target language", PromptTemplate.label("target_language"))
        assertEquals("Due date", PromptTemplate.label("due-date"))
    }

    @Test
    fun names_differing_in_case_or_spacing_are_one_blank() {
        assertEquals(listOf("topic"), PromptTemplate.variables("{{ topic }} and {{TOPIC}}"))
        assertEquals(
            listOf("Topic", "target  language"),
            PromptTemplate.variables("{{Topic}} {{topic}} {{ target  language }} {{target language}} {{Target Language}}")
        )
        assertEquals("tides and tides", PromptTemplate.fill("{{ topic }} and {{TOPIC}}", mapOf("topic" to "tides")))
        assertEquals(
            "French to French",
            PromptTemplate.fill("{{target  language}} to {{Target Language}}", mapOf("target  language" to "French"))
        )
        assertEquals("Target language", PromptTemplate.label(PromptTemplate.variables("{{ target  language }}").single()))
    }

    @Test
    fun separator_only_names_are_not_blanks() {
        val text = "{{_}} {{-}} {{_ -}} {{ - _ }}"
        assertTrue(PromptTemplate.variables(text).isEmpty())
        assertEquals(text, PromptTemplate.blanked(text))
        assertEquals(text, PromptTemplate.fill(text, mapOf("_" to "x", "-" to "y")))
        val names = PromptTemplate.variables("{{_a}} {{1}} {{a-b}} {{-x-}}")
        assertEquals(listOf("_a", "1", "a-b", "-x-"), names)
        names.forEach { assertTrue(it, PromptTemplate.label(it).isNotBlank()) }
    }

    @Test
    fun name_length_limit_is_inclusive() {
        val exact = "a".repeat(PromptTemplate.MAX_NAME)
        val tooLong = "b".repeat(PromptTemplate.MAX_NAME + 1)
        assertEquals(listOf(exact), PromptTemplate.variables("{{$exact}} {{$tooLong}}"))
        assertEquals("1 {{$tooLong}}", PromptTemplate.fill("{{$exact}} {{$tooLong}}", mapOf(exact to "1", tooLong to "2")))
    }

    @Test
    fun nested_braces_and_inserted_values_stay_literal() {
        assertEquals("{v}", PromptTemplate.fill("{{{x}}}", mapOf("X" to "v")))
        assertEquals("say {{other}} and {{other}}", PromptTemplate.fill("say {{a}} and {{other}}", mapOf("A" to "{{other}}")))
        val text = "Explain {{Topic}}"
        assertEquals(text, PromptTemplate.fill(text, emptyMap()))
    }

    @Test
    fun blanks_past_the_cap_stay_as_written_in_preview_and_fill() {
        val text = (1..9).joinToString(" ") { "{{v$it}}" } + " {{V1}}"
        val names = PromptTemplate.variables(text)
        assertEquals((1..8).map { "v$it" }, names)
        val allValues = (1..9).associate { "v$it" to "val$it" }
        assertEquals("val1 val2 val3 val4 val5 val6 val7 val8 {{v9}} val1", PromptTemplate.fill(text, allValues))
        assertEquals("___ ___ ___ ___ ___ ___ ___ ___ {{v9}} ___", PromptTemplate.blanked(text))
    }

    @Test
    fun preview_shows_a_blank_exactly_where_fill_substitutes() {
        val texts = listOf(
            (1..9).joinToString(" ") { "{{v$it}}" } + " {{V1}}",
            "{{ topic }} {{TOPIC}} {{_}} {{a.b}} {{{x}}}",
            "Plan a {{days}}-day trip to {{ place }}."
        ) + PromptTemplate.EXAMPLES
        texts.forEach { text ->
            val filled = PromptTemplate.fill(text, PromptTemplate.variables(text).associateWith { "___" })
            assertEquals(text, PromptTemplate.blanked(text), filled.replace(Regex("\\s+"), " ").trim())
        }
    }

    @Test
    fun example_templates_keep_their_blanks() {
        assertEquals(
            listOf(
                listOf("recipient", "subject"),
                listOf("language", "text"),
                listOf("topic", "audience"),
                listOf("days", "place", "budget")
            ),
            PromptTemplate.EXAMPLES.map { PromptTemplate.variables(it) }
        )
    }
}
