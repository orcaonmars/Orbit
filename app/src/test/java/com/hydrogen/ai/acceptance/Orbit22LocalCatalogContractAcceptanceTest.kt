package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.LocalServerPreset
import com.hydrogen.ai.model.LocalServerPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit22LocalCatalogContractAcceptanceTest {

    private inline fun <T> withPcHost(host: String, block: () -> T): T {
        val before = LocalServerPresets.pcHost
        try {
            LocalServerPresets.pcHost = host
            return block()
        } finally {
            LocalServerPresets.pcHost = before
        }
    }

    private val bothHosts = listOf(LocalServerPresets.EMULATOR_HOST, LocalServerPresets.DEVICE_HOST)

    @Test
    fun presetCatalogListsLmStudioThenOllamaOnEmulatorHost() {
        withPcHost(LocalServerPresets.EMULATOR_HOST) {
            assertEquals(
                listOf(
                    LocalServerPreset("LM Studio", "http://10.0.2.2:1234"),
                    LocalServerPreset("Ollama", "http://10.0.2.2:11434")
                ),
                LocalServerPresets.presets
            )
        }
    }

    @Test
    fun switchingPcHostRewritesUrlsButKeepsLabelsAndEarlierSnapshots() {
        withPcHost(LocalServerPresets.EMULATOR_HOST) {
            val emulatorCatalog = LocalServerPresets.presets
            assertEquals("http://10.0.2.2:18757", LocalServerPresets.pcUrl(18757))

            LocalServerPresets.pcHost = LocalServerPresets.DEVICE_HOST
            val deviceCatalog = LocalServerPresets.presets
            assertEquals(emulatorCatalog.map { it.label }, deviceCatalog.map { it.label })
            assertEquals(
                listOf("http://127.0.0.1:1234", "http://127.0.0.1:11434"),
                deviceCatalog.map { it.baseUrl }
            )
            assertEquals("http://127.0.0.1:18757", LocalServerPresets.pcUrl(18757))
            assertEquals(
                listOf("http://10.0.2.2:1234", "http://10.0.2.2:11434"),
                emulatorCatalog.map { it.baseUrl }
            )

            LocalServerPresets.pcHost = LocalServerPresets.EMULATOR_HOST
            assertEquals(emulatorCatalog, LocalServerPresets.presets)
            assertNotEquals(deviceCatalog, LocalServerPresets.presets)
        }
    }

    @Test
    fun catalogLabelsAreDistinctAndCarryNoHostOrSchemeDetails() {
        bothHosts.forEach { host ->
            withPcHost(host) {
                val labels = LocalServerPresets.presets.map { it.label }
                assertEquals(labels.size, labels.toSet().size)
                labels.forEach { label ->
                    assertFalse(label, label.contains("://"))
                    assertFalse(label, label.contains(':'))
                    assertFalse(label, label.contains(LocalServerPresets.EMULATOR_HOST))
                    assertFalse(label, label.contains(LocalServerPresets.DEVICE_HOST))
                    assertFalse(label, label.contains("Wi-Fi"))
                }
            }
        }
    }

    @Test
    fun matchingPresetProjectsASavedUrlOntoWhicheverHostIsCurrent() {
        val savedOnPhone = "http://127.0.0.1:1234"
        val savedOnEmulator = "  HTTP://10.0.2.2:11434// "

        withPcHost(LocalServerPresets.EMULATOR_HOST) {
            assertEquals(LocalServerPreset("LM Studio", "http://10.0.2.2:1234"), LocalServerPresets.matchingPreset(savedOnPhone))
            assertEquals(LocalServerPreset("Ollama", "http://10.0.2.2:11434"), LocalServerPresets.matchingPreset(savedOnEmulator))

            LocalServerPresets.pcHost = LocalServerPresets.DEVICE_HOST
            assertEquals(LocalServerPreset("LM Studio", "http://127.0.0.1:1234"), LocalServerPresets.matchingPreset(savedOnPhone))
            assertEquals(LocalServerPreset("Ollama", "http://127.0.0.1:11434"), LocalServerPresets.matchingPreset(savedOnEmulator))

            LocalServerPresets.pcHost = LocalServerPresets.EMULATOR_HOST
            assertEquals("http://10.0.2.2:1234", LocalServerPresets.matchingPreset(savedOnPhone)?.baseUrl)
        }
    }

    @Test
    fun matchingPresetRequiresExactSchemeHostAndCatalogPort() {
        withPcHost(LocalServerPresets.EMULATOR_HOST) {
            listOf(
                "http://10.0.2.2:1234/v1",
                "http://10.0.2.2:1234?x=1",
                "https://10.0.2.2:1234",
                "http://localhost:1234",
                "http://user@10.0.2.2:1234",
                "http://10.0.2.2:12345",
                "http://10.0.2.2",
                "http://192.168.1.20:1234",
                ""
            ).forEach { assertNull(it, LocalServerPresets.matchingPreset(it)) }
        }
    }

    @Test
    fun matchingPresetRoundTripsEveryCatalogEntryOnBothHosts() {
        bothHosts.forEach { host ->
            withPcHost(host) {
                LocalServerPresets.presets.forEach { preset ->
                    assertEquals(preset, LocalServerPresets.matchingPreset(preset.baseUrl))
                    assertEquals(preset, LocalServerPresets.matchingPreset(preset.baseUrl.uppercase() + "/"))
                    val matched = LocalServerPresets.matchingPreset(preset.baseUrl)!!
                    assertEquals(matched, LocalServerPresets.matchingPreset(matched.baseUrl))
                }
            }
        }
    }

    @Test
    fun wifiCatalogDerivesLabelsAndPortsFromUsbCatalogAndIgnoresPcHost() {
        val perHost = bothHosts.map { host ->
            withPcHost(host) {
                val usb = LocalServerPresets.presets
                val wifi = LocalServerPresets.wifiPresets("192.168.1.20")
                assertEquals(usb.map { "${it.label} (Wi-Fi)" }, wifi.map { it.label })
                assertEquals(usb.map { it.baseUrl.substringAfterLast(':') }, wifi.map { it.baseUrl.substringAfterLast(':') })
                wifi.forEach { assertTrue(it.baseUrl, it.baseUrl.startsWith("http://192.168.1.20:")) }
                wifi
            }
        }
        assertEquals(perHost[0], perHost[1])
    }

    @Test
    fun wifiCatalogIsEmptyForCredentialBearingOrPublicHosts() {
        assertEquals(emptyList<LocalServerPreset>(), LocalServerPresets.wifiPresets("admin@192.168.1.20"))
        assertEquals(emptyList<LocalServerPreset>(), LocalServerPresets.wifiPresets("admin:secret@192.168.1.20"))
        assertEquals(emptyList<LocalServerPreset>(), LocalServerPresets.wifiPresets("203.0.113.7"))
        assertEquals(2, LocalServerPresets.wifiPresets("192.168.1.20").size)
    }

    @Test
    fun wifiSelectionSurvivesPcHostSwitchWhileUsbMatchingIgnoresIt() {
        val saved = "http://192.168.1.20:11434/"
        val expected = LocalServerPreset("Ollama (Wi-Fi)", "http://192.168.1.20:11434")

        withPcHost(LocalServerPresets.EMULATOR_HOST) {
            assertEquals(expected, LocalServerPresets.matchingWifiPreset(saved))
            assertNull(LocalServerPresets.matchingPreset(saved))

            LocalServerPresets.pcHost = LocalServerPresets.DEVICE_HOST
            assertEquals(expected, LocalServerPresets.matchingWifiPreset(saved))
            assertNull(LocalServerPresets.matchingPreset(saved))
        }
        assertNull(LocalServerPresets.matchingWifiPreset("http://192.168.1.20:18757"))
        assertNull(LocalServerPresets.matchingWifiPreset("http://admin@192.168.1.20:1234"))
    }

    @Test
    fun hintTracksClassificationAsUserEditsTheUrlField() {
        val blankHint = LocalServerPresets.hintFor("")!!
        assertTrue(blankHint.contains("Tap a preset"))
        assertEquals(blankHint, LocalServerPresets.hintFor("   "))

        withPcHost(LocalServerPresets.EMULATOR_HOST) {
            val local = LocalServerPresets.presets.first().baseUrl
            assertTrue(LocalServerPresets.hintFor(local)!!.contains("token optional"))
        }

        val wifi = LocalServerPresets.wifiPresets("192.168.1.20").first().baseUrl
        assertTrue(LocalServerPresets.hintFor(wifi)!!.contains("no key is sent"))

        assertNull(LocalServerPresets.hintFor("http://admin:secret@192.168.1.20:1234"))
        assertNull(LocalServerPresets.hintFor("http://admin:secret@127.0.0.1:1234"))
    }

    @Test
    fun everyCatalogEntryIsPrivateButCredentialVariantsAreNot() {
        bothHosts.forEach { host ->
            withPcHost(host) {
                val catalog = LocalServerPresets.presets + LocalServerPresets.wifiPresets("192.168.1.20")
                catalog.forEach { preset ->
                    assertTrue(preset.label, LocalServerPresets.isPrivateServer(preset.baseUrl))
                    val withCredentials = preset.baseUrl.replaceFirst("://", "://user:pass@")
                    assertFalse(withCredentials, LocalServerPresets.isPrivateServer(withCredentials))
                    assertNull(withCredentials, LocalServerPresets.matchingPreset(withCredentials))
                    assertNull(withCredentials, LocalServerPresets.matchingWifiPreset(withCredentials))
                }
            }
        }
    }
}
