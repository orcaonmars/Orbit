package com.hydrogen.ai.network

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkSecurityConfigTest {

    private fun plainHttpHosts(path: String): List<String> {
        val text = File(path).readText()
        assertTrue(path, text.contains("<base-config cleartextTrafficPermitted=\"false\" />"))
        return Regex("<domain includeSubdomains=\"false\">([^<]+)</domain>").findAll(text).map { it.groupValues[1] }.toList()
    }

    @Test fun releaseAllowsPlainHttpOnlyToThisPhone() {
        assertEquals(listOf("localhost", "127.0.0.1"), plainHttpHosts("src/main/res/xml/network_security_config.xml"))
    }

    @Test fun debugAddsOnlyTheEmulatorAddress() {
        assertEquals(listOf("localhost", "127.0.0.1", "10.0.2.2"), plainHttpHosts("src/debug/res/xml/network_security_config.xml"))
    }
}
