package com.hydrogen.ai.ondevice

import org.junit.Assert.*
import org.junit.Test

class PhoneModelOfferTest {
    @Test fun hardwareSelectsOnlyOneFileAndDoesNotAssumeUnsupportedPhonesCanRunIt() {
        assertNull(PhoneHardware(false, 16_000_000_000L).recommendation())
        assertNull(PhoneHardware(true, 5_999_999_999L).recommendation())
        assertEquals(PhoneOffers.TWO, PhoneHardware(true, 6_000_000_000L).recommendation())
        assertEquals(PhoneOffers.TWO, PhoneHardware(true, 8_000_000_000L).recommendation())
        assertEquals(PhoneOffers.TWO, PhoneHardware(true, 11_999_999_999L).recommendation())
        assertEquals(PhoneOffers.FOUR, PhoneHardware(true, 12_000_000_000L).recommendation())
    }

    @Test fun retailTierSurvivesReservedMemoryWithoutInventingRamOnOlderPhones() {
        assertEquals(PhoneOffers.TWO, PhoneHardware(true, 5_600_000_000L, 6_000_000_000L).recommendation())
        assertEquals(PhoneOffers.FOUR, PhoneHardware(true, 11_300_000_000L, 12_000_000_000L).recommendation())
        assertEquals(PhoneOffers.TWO, PhoneHardware(true, 11_300_000_000L, 0).recommendation())
        assertNull(PhoneHardware(true, 5_600_000_000L, -1).recommendation())
        assertNull(PhoneHardware(false, 11_300_000_000L, 12_000_000_000L).recommendation())
        assertNull(PhoneHardware(true, 0, 12_000_000_000L).recommendation())
    }

    @Test fun recommendedFilesArePinnedAndWifiOnlyByDefault() {
        for (model in listOf(PhoneOffers.TWO, PhoneOffers.FOUR)) {
            assertTrue(model.revision.matches(Regex("[a-f0-9]{40}")))
            assertTrue(model.sha256.matches(Regex("[a-f0-9]{64}")))
            assertEquals("https://huggingface.co/${model.repo}/resolve/${model.revision}/${model.file}", model.url)
            assertEquals("Apache-2.0", model.licence)
            assertEquals("Q4_K_M", model.quant)
            assertTrue(PhoneModelRequest(model).wifiOnly)
        }
        assertEquals(1_396_198_496L, PhoneOffers.TWO.bytes)
        assertEquals(3_032_091_584L, PhoneOffers.FOUR.bytes)
    }
}
