package com.hydrogen.ai.desktop

import java.util.Base64
import java.util.Random
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Damaged pairing codes. The seed is fixed, so a failure can be run again. */
class PairingCodePropertiesTest {
    private val now = 1_000_000L
    private val secret = ByteArray(16) { 9 }

    private fun b64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    private val body = """{"v":1,"k":"${b64(ByteArray(32) { 5 })}","p":47000,"i":"${b64(ByteArray(12) { 7 })}","c":"${b64(secret)}",""" +
        """"h":["192.168.1.9","100.80.1.2"],"n":"Office PC","x":${now + 60_000}}"""

    private fun check(code: String) {
        val offer = try {
            DeskOffer.read(code, now)
        } catch (failure: DeskFailure) {
            assertFalse("The message repeats the code", failure.description.contains(b64(secret)))
            return
        }
        // Whatever was changed, the phone only ever calls an address on the own network.
        assertTrue(offer.addresses.isNotEmpty() && offer.addresses.size <= 6)
        for (address in offer.addresses) {
            assertTrue(DeskAddress.parse(address.host) == address)
            offer.target(address)
        }
        assertTrue(offer.expires in now + 1..now + 6 * 60_000)
        assertTrue(offer.name.isNotBlank() && offer.name.length <= 80 && offer.name.none(Char::isISOControl))
    }

    @Test(timeout = 60_000) fun aDamagedCodeIsRefusedOrStillSafe() {
        val random = Random(10)
        val scraps = listOf("\"", ",", ":", "[", "]", "{", "}", "null", "-1", "1e9", "99999999999999999999", "\\u0000", "\"8.8.8.8\"", "\"127.0.0.1\"", "true", "\\")
        repeat(30_000) {
            val json = StringBuilder(body)
            repeat(1 + random.nextInt(3)) {
                val at = random.nextInt(json.length)
                when (random.nextInt(4)) {
                    0 -> json.setCharAt(at, (32 + random.nextInt(95)).toChar())
                    1 -> json.insert(at, scraps[random.nextInt(scraps.size)])
                    2 -> json.delete(at, minOf(json.length, at + 1 + random.nextInt(12)))
                    else -> json.replace(at, minOf(json.length, at + 1 + random.nextInt(12)), scraps[random.nextInt(scraps.size)])
                }
                if (json.isEmpty()) json.append(' ')
            }
            check("orbit-desk:1:" + b64(json.toString().toByteArray()))
        }
    }

    @Test(timeout = 60_000) fun aCodeWithChangedCharactersIsRefusedOrStillSafe() {
        val random = Random(11)
        val whole = "orbit-desk:1:" + b64(body.toByteArray())
        check(whole)
        repeat(30_000) {
            val code = StringBuilder(whole)
            repeat(1 + random.nextInt(3)) { code.setCharAt(random.nextInt(code.length), (1 + random.nextInt(255)).toChar()) }
            check(code.toString().take(1 + random.nextInt(code.length * 2)))
        }
    }
}
