package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.LocalServerPreset
import com.hydrogen.ai.model.LocalServerPresets
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class Orbit22LocalCatalogBoundaryAcceptanceTest {

    private var savedPcHost: String = LocalServerPresets.EMULATOR_HOST

    @Before
    fun pinEmulatorHost() {
        savedPcHost = LocalServerPresets.pcHost
        LocalServerPresets.pcHost = LocalServerPresets.EMULATOR_HOST
    }

    @After
    fun restorePcHost() {
        LocalServerPresets.pcHost = savedPcHost
    }

    @Test
    fun matchingPresetStripsABoundedTenThousandSlashSuffix() {
        val url = "http://10.0.2.2:1234" + "/".repeat(10_000)
        assertEquals(LocalServerPreset("LM Studio", "http://10.0.2.2:1234"), LocalServerPresets.matchingPreset(url))
    }

    @Test
    fun matchingPresetTrimsUnicodeAndControlWhitespaceAroundTheUrl() {
        val url = "\u3000\t\nhttp://10.0.2.2:11434/\r\n\u3000"
        assertEquals(LocalServerPreset("Ollama", "http://10.0.2.2:11434"), LocalServerPresets.matchingPreset(url))
    }

    @Test
    fun matchingPresetRejectsFullwidthDigitLookalikes() {
        val fullwidthHost = "http://\uFF11\uFF10.\uFF10.\uFF12.\uFF12:1234"
        val fullwidthPort = "http://10.0.2.2:\uFF11\uFF12\uFF13\uFF14"
        assertNull(LocalServerPresets.matchingPreset(fullwidthHost))
        assertNull(LocalServerPresets.matchingPreset(fullwidthPort))
    }

    @Test
    fun matchingPresetRejectsPathQueryAndFragmentSuffixes() {
        listOf(
            "http://10.0.2.2:1234/v1",
            "http://10.0.2.2:1234/v1/",
            "http://127.0.0.1:11434?x=1",
            "http://127.0.0.1:11434#a"
        ).forEach { assertNull(it, LocalServerPresets.matchingPreset(it)) }
    }

    @Test
    fun matchingPresetRejectsLeadingZeroPortsAndInteriorWhitespace() {
        listOf(
            "http://10.0.2.2:01234",
            "http://10.0.2.2 :1234",
            "http://10.0.2.2: 1234",
            "http:// 127.0.0.1:11434"
        ).forEach { assertNull(it, LocalServerPresets.matchingPreset(it)) }
    }

    @Test
    fun matchingPresetIsNullForEmptyWhitespaceAndSlashOnlyInput() {
        listOf("", "   ", "\u3000", "\t\n", "/".repeat(50)).forEach {
            assertNull(LocalServerPresets.matchingPreset(it))
        }
    }

    @Test
    fun privateClassificationIsFalseForEmptyWhitespaceAndSlashOnlyInput() {
        listOf("", "   ", "\u3000\t", "/".repeat(50)).forEach {
            assertFalse(LocalServerPresets.isLocalServer(it))
            assertFalse(LocalServerPresets.isWifiServer(it))
            assertFalse(LocalServerPresets.isPrivateServer(it))
        }
    }

    @Test
    fun wifiCatalogIsEmptyForUnicodeWhitespaceOnlyHost() {
        listOf("\u3000", "\t\n ", "\u3000 \u3000").forEach {
            assertTrue(LocalServerPresets.wifiPresets(it).isEmpty())
        }
    }

    @Test
    fun matchingWifiPresetStripsABoundedSlashSuffixAndKeepsTheTrimmedUrl() {
        val url = "http://192.168.1.20:1234" + "/".repeat(10_000)
        assertEquals(
            LocalServerPreset("LM Studio (Wi-Fi)", "http://192.168.1.20:1234"),
            LocalServerPresets.matchingWifiPreset(url)
        )
    }

    @Test
    fun matchingWifiPresetRejectsEmptyNonHttpAndCredentialInputs() {
        listOf(
            "",
            "   ",
            "ftp://192.168.1.20:1234",
            "javascript:alert(1)",
            "http://u:p@192.168.1.20:1234"
        ).forEach { assertNull(it, LocalServerPresets.matchingWifiPreset(it)) }
    }

    @Test
    fun hintForTreatsUnicodeWhitespaceAsBlankButGivesNoHintForRejectedUrls() {
        val blankHint = LocalServerPresets.hintFor("")
        assertNotNull(blankHint)
        assertEquals(blankHint, LocalServerPresets.hintFor("\u3000\t "))
        assertNull(LocalServerPresets.hintFor("http://admin:secret@127.0.0.1:1234"))
        assertNull(LocalServerPresets.hintFor("ftp://127.0.0.1:1234"))
    }
}
