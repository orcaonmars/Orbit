package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownListFenceIndentTest {
    @Test
    fun codeFencedInsideANumberedStepLosesTheStepIndentationButKeepsItsOwn() {
        val md = "1. Install:\n   ```bash\n   npm install\n     --save\n   ```\n2. Run it"

        assertEquals(
            listOf(
                MdBlock.ListItem("1.", 0, listOf(MdSpan("Install:"))),
                MdBlock.CodeBlock("bash", "npm install\n  --save", closed = true),
                MdBlock.ListItem("2.", 0, listOf(MdSpan("Run it")))
            ),
            MarkdownParser.parse(md)
        )
    }

    @Test
    fun aCodeLineIndentedLessThanTheFenceIsNotCutIntoItsText() {
        val md = "- Example:\n    ```\n  short\nx = 1\n    ```"

        assertEquals(
            MdBlock.CodeBlock("", "short\nx = 1", closed = true),
            MarkdownParser.parse(md)[1]
        )
    }

    @Test
    fun anUnindentedFenceKeepsEveryLineOfItsCodeAsWritten() {
        assertEquals(
            listOf(MdBlock.CodeBlock("py", "def f():\n    return 1", closed = true)),
            MarkdownParser.parse("```py\ndef f():\n    return 1\n```")
        )
    }
}
