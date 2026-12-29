package com.hydrogen.ai.ui

import com.hydrogen.ai.model.WhatsNew
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Check raw resources: using getString here would silently accept Android's English fallback. */
class LocaleCatalogTest {
    private val argument = Regex("""%(\d+\$[a-zA-Z])""")

    private fun catalog(folder: String): Map<String, Map<String, String>> {
        val result = mutableMapOf<String, Map<String, String>>()
        val parser = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newDocumentBuilder()
        for (file in File("src/main/res/$folder").listFiles().orEmpty().filter { it.extension == "xml" }) {
            val children = parser.parse(file).documentElement.childNodes
            for (i in 0 until children.length) {
                val el = children.item(i) as? Element ?: continue
                if (el.tagName !in setOf("string", "plurals", "string-array") || el.getAttribute("translatable") == "false") continue
                val id = el.tagName + "/" + el.getAttribute("name")
                val items = el.getElementsByTagName("item")
                val forms = if (el.tagName == "string") mapOf("text" to el.textContent) else
                    (0 until items.length).associate { index ->
                        val item = items.item(index) as Element
                        (if (el.tagName == "plurals") item.getAttribute("quantity") else index.toString()) to item.textContent
                    }
                assertFalse("Duplicate $id in $folder", result.containsKey(id))
                result[id] = forms
            }
        }
        return result
    }

    @Test fun whatsNewUsesTheFleetNameInBothLanguages() {
        val item = WhatsNew.ITEMS.single { it.topic == WhatsNew.Topic.FLEET }
        assertEquals("Fleet", item.title)
        for (folder in listOf("values", "values-zh-rCN")) {
            assertEquals(folder, item.title, catalog(folder).getValue("string/ui_task_fleet").getValue("text"))
        }
    }

    @Test fun simplifiedChineseCoversEnglishAndPreservesFormattingArguments() {
        val en = catalog("values")
        val zh = catalog("values-zh-rCN")
        assertTrue(en.containsKey("string/studio_settings"))
        assertEquals(en.keys, zh.keys)
        for ((key, translated) in zh) {
            val english = en.getValue(key)
            if (key.startsWith("plurals/")) assertTrue("$key needs other", "other" in translated)
            else assertEquals(key, english.keys, translated.keys)
            for ((form, value) in translated) {
                assertTrue("$key/$form is blank", value.isNotBlank())
                val reference = english[form] ?: english.getValue("other")
                fun slots(s: String) = argument.findAll(s).map { it.value }.sorted().toList()
                assertEquals("$key/$form", slots(reference), slots(value))
            }
        }
    }
}
