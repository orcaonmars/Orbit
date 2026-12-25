package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Test

class PlainReplyTest {
    @Test fun dropsTheSignsAndKeepsTheWords() {
        assertEquals("Tides\n\nHigh water comes twice a day.\n\n1. Look up the port\n2. Add an hour in summer",
            PlainReply.of("## Tides\n\n**High** water comes *twice* a day.\n\n1. Look up the `port`\n2. Add an hour in summer"))
    }

    @Test fun keepsCodeAndFormulasAsWritten() {
        assertEquals("Run:\n\nnpm test -- --watch\n\nThe area is ${'$'}x^2${'$'}.",
            PlainReply.of("Run:\n\n```sh\nnpm test -- --watch\n```\n\nThe area is ${'$'}x^2${'$'}."))
    }

    @Test fun aLinkKeepsItsAddressOnce() {
        assertEquals("See the tide pages (https://example.com/tides).", PlainReply.of("See the [tide pages](https://example.com/tides)."))
        assertEquals("See https://example.com/tides", PlainReply.of("See [https://example.com/tides](https://example.com/tides)"))
    }

    @Test fun aTablePastesIntoASpreadsheet() {
        assertEquals("Port\tHigh water\nDover\t11:05", PlainReply.of("| Port | High water |\n| --- | --- |\n| **Dover** | 11:05 |"))
    }

    @Test fun plainWordsStayAsTheyAre() {
        assertEquals("Two lines\nof words", PlainReply.of("Two lines\nof words"))
        val long = "**a** ".repeat(MarkdownParser.MAX_INPUT_CHARS)
        assertEquals("Never half a reply", long, PlainReply.of(long))
    }
}
