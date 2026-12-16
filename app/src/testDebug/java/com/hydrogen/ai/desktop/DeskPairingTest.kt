package com.hydrogen.ai.desktop

import com.southernstorm.noise.protocol.HandshakeState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

internal const val TEST_NOW = 1_800_000_000_000L
internal val TEST_DESKTOP_KEY = ByteArray(32) { (it + 32).toByte() }

internal fun pairingInput(
    key: ByteArray = TEST_DESKTOP_KEY,
    hosts: String = """["192.168.1.2"]""",
    expires: Long = TEST_NOW + 299_000,
    port: Int = 18813
): String {
    val body = """{"v":1,"n":"Test PC","k":"${key.base64Url()}","i":"AAECAwQFBgcICQoL","c":"AAECAwQFBgcICQoLDA0ODw","h":$hosts,"p":$port,"x":$expires}"""
    return "orbit-desk:1:" + body.encodeToByteArray().base64Url()
}

class DeskPairingTest {
    @Test fun aPreviewExpiresAndBelongsToOnlyOneEndpoint() {
        val offer = DeskOffer.read(pairingInput(), TEST_NOW)
        val target = offer.target(offer.addresses.first())
        offer.checkEndpoint(target, TEST_NOW)
        val other = DeskTarget(target.name, target.key, target.address, if (target.port == 1024) 1025 else 1024)
        assertThrows(DeskFailure::class.java) { offer.checkEndpoint(other, TEST_NOW) }
        assertThrows(DeskFailure::class.java) { offer.checkEndpoint(target, offer.expires) }
        offer.destroy()
        assertThrows(DeskFailure::class.java) { offer.checkEndpoint(target, TEST_NOW) }
    }

    @Test fun proofUsesTheDesktopUtf8CodeAndBothRawPublicKeys() {
        val offer = DeskOffer.read(pairingInput(), TEST_NOW)
        val phone = ByteArray(32) { it.toByte() }
        // Independently computed with Python hmac.digest and hashlib.sha256.
        assertEquals("rmNWAL1i1oKhM93M6l9sNcOjuGupgKfd3izCr5QhQXQ", offer.proof(phone, TEST_DESKTOP_KEY))
        assertEquals("Yw3NKWbEM2aRElRI", deviceId(phone))
        assertEquals("630D CD29 66C4 3366", fingerprint(phone))
        assertThrows(IllegalArgumentException::class.java) { offer.proof(phone, phone) }
        offer.destroy()
        assertThrows(IllegalArgumentException::class.java) { offer.proof(phone, TEST_DESKTOP_KEY) }
    }

    @Test fun acceptsOnlyCanonicalLocalLiteralsAndSeparateTailnetChoices() {
        for (s in listOf(
            "localhost", "server.local", "192.168.1.5:123", "127.1", "1.1.1.1", "10.2.3.088",
            "0.0.0.0", "172.15.0.1", "172.32.0.1", "100.128.0.1", "100.63.255.255", "127.0.0.1@pc",
            "10.2.3.-1", "10.1.1.256", "::ffff:1.1.1.1", " 10.1.2.3"
        )) assertNull(s, DeskAddress.parse(s))
        for (s in listOf("127.0.0.1", "10.1.2.3", "172.31.255.255", "172.16.0.1", "169.254.1.2", "192.168.2.3")) {
            assertNotNull(s, DeskAddress.parse(s))
            assertEquals(s, DeskAddress.parse(s)!!.address().hostAddress)
        }
        val hosts = """["100.64.1.2","1.1.1.1","10.0.0.4","10.0.0.4","bad"]"""
        val offer = DeskOffer.read(pairingInput(hosts = hosts), TEST_NOW)
        assertEquals(listOf("10.0.0.4", "100.64.1.2"), offer.addresses.map { it.host })
        assertEquals(listOf(false, true), offer.addresses.map { it.tailnet })
        assertThrows(IllegalArgumentException::class.java) { offer.target(DeskAddress.parse("192.168.1.3")!!) }
    }

    @Test fun validatesExpiryAgainAtUseAndRejectsMalformedInputsWithoutEchoingSecrets() {
        val input = pairingInput()
        val offer = DeskOffer.read("  $input\n", TEST_NOW)
        assertThrows(DeskFailure::class.java) { offer.checkTime(offer.expires) }
        val invalid = listOf(
            "orbit-desk:1:SECRET", input.replace(":1:", ":2:"), input.repeat(100),
            pairingInput(expires = TEST_NOW), pairingInput(expires = TEST_NOW + 400_000),
            pairingInput(port = 1023), pairingInput(port = 65536), pairingInput(key = ByteArray(32)),
            pairingInput(key = ByteArray(31)), pairingInput(hosts = "[]"),
            pairingInput(hosts = """["example.org"]"""), pairingInput(hosts = """["1.1.1.1"]""")
        )
        for (raw in invalid) {
            val failure = assertThrows(DeskFailure::class.java) { DeskOffer.read(raw, TEST_NOW) }
            assertFalse(failure.description.contains("SECRET"))
            assertFalse(failure.description.contains("AAECAwQ"))
            assertNull(failure.cause)
        }
    }

    @Test fun strictUtf8AndBoundedJson() {
        val invalid = listOf(
            byteArrayOf(0x7b, 0x22, -1, 0x22, 0x3a, 0x31, 0x7d),
            ("[".repeat(1000) + "]".repeat(1000)).encodeToByteArray(),
            ("{\"a\":[" + "0,".repeat(60_000) + "1,2]}").encodeToByteArray()
        )
        for (body in invalid) assertThrows(Exception::class.java) { parseDeskJson(body) }
        val punctuation = """{"v":"\"{{[[,,,]"}"""
        assertEquals("\"{{[[,,,]", parseDeskJson(punctuation.encodeToByteArray()).string("v"))
    }

    @Test fun desktopCacophonyVectorMatchesIkHandshakeHashAndBothTransportDirections() {
        // Same public test data as orbit-desktop 71c1dd5 test/fixtures/noise-ik-vector.json.
        fun String.bytes() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val fixture = requireNotNull(javaClass.getResourceAsStream("/desktop/noise-ik-vector.json"))
        val vector = Json.parseToJsonElement(fixture.bufferedReader().use { it.readText() }).jsonObject
        val messages = vector.getValue("messages").jsonArray.map { it.jsonObject }
        fun payload(i: Int) = messages[i].string("payload").bytes()
        fun ciphertext(i: Int) = messages[i].string("ciphertext").bytes()
        assertEquals(DESK_NOISE, vector.string("protocol_name"))
        val state = HandshakeState(DESK_NOISE, HandshakeState.INITIATOR)
        val prologue = vector.string("init_prologue").bytes()
        state.setPrologue(prologue, 0, prologue.size)
        state.localKeyPair.setPrivateKey(vector.string("init_static").bytes(), 0)
        state.fixedEphemeralKey.setPrivateKey(vector.string("init_ephemeral").bytes(), 0)
        state.remotePublicKey.setPublicKey(vector.string("init_remote_static").bytes(), 0)
        state.start()
        val buffer = ByteArray(512)
        val n = state.writeMessage(buffer, 0, payload(0), 0, payload(0).size)
        assertArrayEquals(ciphertext(0), buffer.copyOf(n))
        val r = state.readMessage(ciphertext(1), 0, ciphertext(1).size, buffer, 0)
        assertArrayEquals(payload(1), buffer.copyOf(r))
        val ciphers = state.split()
        assertArrayEquals(vector.string("handshake_hash").bytes(), state.handshakeHash)
        state.destroy()
        for (i in 2 until messages.size) {
            if (i % 2 == 0) {
                val size = ciphers.sender.encryptWithAd(null, payload(i), 0, buffer, 0, payload(i).size)
                assertArrayEquals(ciphertext(i), buffer.copyOf(size))
            } else {
                val size = ciphers.receiver.decryptWithAd(null, ciphertext(i), 0, buffer, 0, ciphertext(i).size)
                assertArrayEquals(payload(i), buffer.copyOf(size))
            }
        }
        ciphers.destroy()
    }
}
