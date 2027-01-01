package com.hydrogen.ai.companion

import com.hydrogen.ai.model.LocalServerPresets
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CompanionDefaultsTest {
    private val previousHost = LocalServerPresets.pcHost

    @After
    fun restoreHost() {
        LocalServerPresets.pcHost = previousHost
    }

    @Test
    fun defaultUrlFollowsTheHostThatReachesThePc() {
        LocalServerPresets.pcHost = LocalServerPresets.EMULATOR_HOST
        assertEquals("http://10.0.2.2:18812", CompanionDefaults.defaultUrl())
        assertEquals(CompanionDefaults.DEFAULT_COMPANION_URL, CompanionDefaults.defaultUrl())

        LocalServerPresets.pcHost = LocalServerPresets.DEVICE_HOST
        assertEquals("http://127.0.0.1:18812", CompanionDefaults.defaultUrl())
        assertEquals("http://127.0.0.1:18812", CompanionConfig().baseUrl)
    }

    @Test
    fun defaultDeviceNameIsNotPersonal() {
        assertFalse(CompanionDefaults.DEFAULT_DEVICE_NAME.contains("Hydrogen"))
    }

    @Test
    fun inMemorySessionStoreIsolatesSessionKeyBytes() {
        val originalKey = ByteArray(32) { (it + 1).toByte() }
        val expectedKey = originalKey.copyOf()
        val store = InMemoryCompanionSessionStore()
        store.saveSession(
            CompanionSession(
                baseUrl = "http://127.0.0.1:18812",
                deviceId = "dev-1",
                deviceName = "Pixel",
                keyId = "key-1",
                sessionKeyBytes = originalKey,
                encryptedTransport = CompanionDefaults.ENCRYPTED_TRANSPORT_ID,
                pairedAtEpochSec = 1700000000L
            )
        )

        originalKey.fill(0)
        val loadedFirst = store.loadSession()
        assertNotNull(loadedFirst)
        assertArrayEquals(expectedKey, loadedFirst!!.sessionKeyBytes)

        loadedFirst.sessionKeyBytes.fill(9)
        val loadedSecond = store.loadSession()
        assertNotNull(loadedSecond)
        assertArrayEquals(expectedKey, loadedSecond!!.sessionKeyBytes)
    }

    @Test
    fun inMemorySessionStoreClearsSession() {
        val store = InMemoryCompanionSessionStore(
            initialSession = CompanionSession(
                baseUrl = "http://127.0.0.1:18812",
                deviceId = "dev-1",
                deviceName = "Pixel",
                keyId = "key-1",
                sessionKeyBytes = ByteArray(32) { 7 },
                encryptedTransport = CompanionDefaults.ENCRYPTED_TRANSPORT_ID,
                pairedAtEpochSec = 1700000000L
            )
        )
        assertNotNull(store.loadSession())
        store.clearSession()
        assertNull(store.loadSession())
    }
}
