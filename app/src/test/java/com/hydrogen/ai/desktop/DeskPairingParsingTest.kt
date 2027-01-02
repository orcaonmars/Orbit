package com.hydrogen.ai.desktop

import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskPairingParsingTest {
    private val now = 1_000_000L
    private val desktopKey = ByteArray(32) { (it + 1).toByte() }

    private fun b64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private fun code(
        v: Int = 1,
        key: ByteArray = desktopKey,
        port: Int = 47_000,
        hosts: List<String> = listOf("192.168.1.9"),
        name: String = "Office PC",
        expires: Long = now + 60_000
    ): String {
        val hostList = hosts.joinToString(",") { "\"$it\"" }
        val json = """{"v":$v,"k":"${b64(key)}","p":$port,"i":"${b64(ByteArray(12) { 7 })}",""" +
            """"c":"${b64(ByteArray(16) { 9 })}","h":[$hostList],"n":"$name","x":$expires}"""
        return "orbit-desk:1:" + b64(json.encodeToByteArray())
    }

    private fun failure(raw: String): String =
        assertThrows(DeskFailure::class.java) { DeskOffer.read(raw, now) }.description

    @Test fun checkedIdAcceptsSafeIdsOnly() {
        assertEquals("abc_DEF-123", "abc_DEF-123".checkedId())
        assertEquals(128, "a".repeat(128).checkedId().length)
        assertThrows(IllegalArgumentException::class.java) { "".checkedId() }
        assertThrows(IllegalArgumentException::class.java) { "a".repeat(129).checkedId() }
        assertThrows(IllegalArgumentException::class.java) { "a.b".checkedId() }
        assertThrows(IllegalArgumentException::class.java) { "a b".checkedId() }
    }

    @Test fun deviceLabelStripsControlsTrimsAndFallsBack() {
        assertEquals("Office PC", "  Office PC  ".deviceLabel())
        assertEquals("evil.exe", "‮evil.exe".deviceLabel())
        assertEquals("ab", "a\u0000b".deviceLabel())
        assertEquals(80, "x".repeat(100).deviceLabel().length)
        assertEquals("Pagoda Desktop", "".deviceLabel())
        assertEquals("Pagoda Desktop", "\t\n".deviceLabel())
        assertEquals("Pagoda Desktop", "   ".deviceLabel())
    }

    @Test fun typedJsonReadersRejectTheWrongKind() {
        val json = Json.parseToJsonElement("""{"s":"text","n":5,"b":true,"q":"5"}""").jsonObject
        assertEquals("text", json.string("s"))
        assertEquals(5L, json.number("n"))
        assertTrue(json.flag("b"))
        assertThrows(IllegalArgumentException::class.java) { json.string("n") }
        assertThrows(IllegalArgumentException::class.java) { json.number("q") }
        assertThrows(IllegalArgumentException::class.java) { json.flag("s") }
        assertThrows(NoSuchElementException::class.java) { json.string("missing") }
    }

    @Test fun parseDeskJsonReadsAnObject() {
        val parsed = parseDeskJson("""{"a":[1,2],"b":"[{x"}""".encodeToByteArray())
        assertEquals(setOf("a", "b"), parsed.keys)
        assertEquals("[{x", parsed.string("b"))
    }

    @Test fun parseDeskJsonLimitsNestingDepth() {
        val ok = "{\"a\":" + "[".repeat(23) + "]".repeat(23) + "}"
        assertNotNull(parseDeskJson(ok.encodeToByteArray()))
        val deep = "{\"a\":" + "[".repeat(24) + "]".repeat(24) + "}"
        assertThrows(IllegalArgumentException::class.java) { parseDeskJson(deep.encodeToByteArray()) }
    }

    @Test fun parseDeskJsonIgnoresBracketsInsideStrings() {
        val text = "{\"a\":\"" + "[".repeat(40) + "\\\"" + "{".repeat(40) + "\"}"
        assertEquals("[".repeat(40) + "\"" + "{".repeat(40), parseDeskJson(text.encodeToByteArray()).string("a"))
    }

    @Test fun parseDeskJsonRejectsUnbalancedInput() {
        assertThrows(IllegalArgumentException::class.java) { parseDeskJson("""{"a":1}}""".encodeToByteArray()) }
        assertThrows(IllegalArgumentException::class.java) { parseDeskJson("""{"a":"x}""".encodeToByteArray()) }
        assertThrows(IllegalArgumentException::class.java) { parseDeskJson("""{"a":[1}""".encodeToByteArray()) }
    }

    @Test fun parseDeskJsonRejectsInvalidUtf8() {
        assertThrows(Exception::class.java) { parseDeskJson(byteArrayOf(0x7b, 0xC3.toByte(), 0x28, 0x7d)) }
    }

    @Test fun addressAcceptsPrivateLoopbackAndTailnetOnly() {
        assertEquals(false, DeskAddress.parse("192.168.1.5")?.tailnet)
        assertEquals(false, DeskAddress.parse("10.0.0.1")?.tailnet)
        assertEquals(false, DeskAddress.parse("172.16.0.1")?.tailnet)
        assertEquals(false, DeskAddress.parse("172.31.255.255")?.tailnet)
        assertEquals(false, DeskAddress.parse("169.254.1.1")?.tailnet)
        assertEquals(false, DeskAddress.parse("127.0.0.1")?.tailnet)
        assertEquals(true, DeskAddress.parse("100.64.0.1")?.tailnet)
        assertEquals(true, DeskAddress.parse("100.127.255.255")?.tailnet)
        assertNull(DeskAddress.parse("8.8.8.8"))
        assertNull(DeskAddress.parse("172.32.0.1"))
        assertNull(DeskAddress.parse("100.128.0.1"))
        assertNull(DeskAddress.parse("127.0.0.2"))
    }

    @Test fun addressRejectsMalformedText() {
        assertNull(DeskAddress.parse(""))
        assertNull(DeskAddress.parse("10.0.0"))
        assertNull(DeskAddress.parse("10.0.0.256"))
        assertNull(DeskAddress.parse("10.0.0.-1"))
        assertNull(DeskAddress.parse("192.168.01.5"))
        assertNull(DeskAddress.parse("a.b.c.d"))
        assertNull(DeskAddress.parse("10.0.0.1.2"))
        assertNull(DeskAddress.parse("localhost"))
    }

    @Test fun addressesCompareByValueAndResolveToBytes() {
        assertEquals(DeskAddress.parse("10.0.0.1"), DeskAddress.parse("10.0.0.1"))
        assertNotEquals(DeskAddress.parse("10.0.0.1"), DeskAddress.parse("10.0.0.2"))
        assertArrayEquals(byteArrayOf(192.toByte(), 168.toByte(), 1, 5), DeskAddress.parse("192.168.1.5")!!.address().address)
    }

    @Test fun targetChecksPortAndKeySize() {
        val address = DeskAddress.parse("10.0.0.1")!!
        val target = DeskTarget("PC", desktopKey, address, 47_000)
        assertEquals(19, target.fingerprint.length)
        assertThrows(IllegalArgumentException::class.java) { DeskTarget("PC", desktopKey, address, 80) }
        assertThrows(IllegalArgumentException::class.java) { DeskTarget("PC", ByteArray(31), address, 47_000) }
    }

    @Test fun offerReadsAValidCode() {
        val offer = DeskOffer.read(code(hosts = listOf("100.64.0.2", "192.168.1.9", "8.8.8.8", "192.168.1.9")), now)
        assertEquals("Office PC", offer.name)
        assertEquals(now + 60_000, offer.expires)
        assertEquals(b64(ByteArray(12) { 7 }), offer.pairingId)
        assertEquals(listOf("192.168.1.9", "100.64.0.2"), offer.addresses.map { it.host })
        assertEquals(listOf(false, true), offer.addresses.map { it.tailnet })
        assertEquals(DeskTarget("PC", desktopKey, offer.addresses[0], 1024).fingerprint, offer.fingerprint)
        assertTrue(offer.matchesFingerprint(offer.fingerprint.takeLast(4).lowercase()))
        assertFalse(offer.matchesFingerprint(offer.fingerprint.takeLast(3)))
    }

    @Test fun offerTargetsOnlyAdvertisedAddresses() {
        val offer = DeskOffer.read(code(), now)
        val target = offer.target(offer.addresses.single())
        assertEquals(47_000, target.port)
        assertEquals("192.168.1.9", target.address.host)
        assertArrayEquals(desktopKey, target.key)
        assertThrows(IllegalArgumentException::class.java) { offer.target(DeskAddress.parse("10.0.0.1")!!) }
    }

    @Test fun offerProofIsStableAndBoundToTheDesktopKey() {
        val offer = DeskOffer.read(code(), now)
        val phone = ByteArray(32) { 3 }
        val proof = offer.proof(phone, desktopKey)
        assertEquals(43, proof.length)
        assertEquals(proof, offer.proof(phone, desktopKey))
        assertNotEquals(proof, offer.proof(ByteArray(32) { 4 }, desktopKey))
        assertThrows(IllegalArgumentException::class.java) { offer.proof(phone, ByteArray(32)) }
        assertThrows(IllegalArgumentException::class.java) { offer.proof(ByteArray(31), desktopKey) }
        offer.destroy()
        assertThrows(IllegalArgumentException::class.java) { offer.proof(phone, desktopKey) }
    }

    @Test fun offerExplainsTimeProblems() {
        assertEquals("This code expired. Show a new code on your computer.", failure(code(expires = now)))
        assertEquals(
            "Check the time on both devices and show a new code.",
            failure(code(expires = now + 7 * 60_000))
        )
    }

    @Test fun offerNeedsALocalAddress() {
        assertEquals(
            "No local address found. Connect the PC to your network and show a new code.",
            failure(code(hosts = listOf("8.8.8.8")))
        )
    }

    @Test fun malformedCodesGetOneGenericMessage() {
        val generic = "That code could not be read. Use the full pairing code from Pagoda Desktop."
        assertEquals(generic, failure(""))
        assertEquals(generic, failure("hello"))
        assertEquals(generic, failure(code().removePrefix("orbit-desk:1:")))
        assertEquals(generic, failure("orbit-desk:1:!!!"))
        // A newer desktop's code asks for an update instead (DeskOfferPayloadTest covers it), so v = 0 stands in here.
        assertEquals(generic, failure(code(v = 0)))
        assertEquals(generic, failure(code(key = ByteArray(32))))
        assertEquals(generic, failure(code(key = ByteArray(31) { 1 })))
        assertEquals(generic, failure(code(port = 80)))
        assertEquals(generic, failure(code(hosts = List(7) { "10.0.0.${it + 1}" })))
        assertEquals(generic, failure(code() + "A".repeat(DeskOffer.MAX_LENGTH)))
    }

    @Test fun surroundingWhitespaceIsIgnored() {
        assertEquals("Office PC", DeskOffer.read("  " + code() + "\n", now).name)
    }
}
