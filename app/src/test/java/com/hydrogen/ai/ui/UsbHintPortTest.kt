package com.hydrogen.ai.ui

import com.hydrogen.ai.R
import com.hydrogen.ai.model.LocalServerPresets
import com.hydrogen.ai.model.ProviderPreset
import org.junit.Assert.assertEquals
import org.junit.Test

class UsbHintPortTest {
    @Test
    fun usbHintForwardsThePortThePhoneWillContact() {
        val before = LocalServerPresets.pcHost
        try {
            LocalServerPresets.pcHost = LocalServerPresets.DEVICE_HOST
            val usb = R.string.ui_your_pc_over_usb_run_adb_reverse_tcp_tcp
            assertEquals(ProviderHint(usb, "11435"), urlHint(ProviderPreset.OLLAMA, "http://127.0.0.1:11435"))
            assertEquals(ProviderHint(usb, "1235"), urlHint(ProviderPreset.LM_STUDIO, "http://localhost:1235/v1"))
            assertEquals(ProviderHint(usb, "11434"), urlHint(ProviderPreset.OLLAMA, "http://127.0.0.1:11434"))
            // Without a port in the address, the default setup is what the hint describes.
            assertEquals(ProviderHint(usb, "1234"), urlHint(ProviderPreset.LM_STUDIO, ""))
            assertEquals(ProviderHint(usb, "11434"), urlHint(ProviderPreset.OLLAMA, "http://127.0.0.1"))
        } finally {
            LocalServerPresets.pcHost = before
        }
    }
}
