package com.hydrogen.ai.desktop

import com.southernstorm.noise.protocol.CipherStatePair
import com.southernstorm.noise.protocol.HandshakeState
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskWireTest {
    private fun writer(out: ByteArrayOutputStream) = DeskFrames(ByteArrayInputStream(ByteArray(0)), out)
    private fun reader(bytes: ByteArray) = DeskFrames(ByteArrayInputStream(bytes), ByteArrayOutputStream())

    /** Runs a real Noise IK handshake in memory and returns the phone's and the desktop's cipher pairs. */
    private fun handshake(): Pair<CipherStatePair, CipherStatePair> {
        val phone = HandshakeState(DESK_NOISE, HandshakeState.INITIATOR)
        val desk = HandshakeState(DESK_NOISE, HandshakeState.RESPONDER)
        val prologue = DESK_PROLOGUE.encodeToByteArray()
        phone.setPrologue(prologue, 0, prologue.size)
        desk.setPrologue(prologue, 0, prologue.size)
        phone.localKeyPair.setPrivateKey(ByteArray(32) { (it + 1).toByte() }, 0)
        desk.localKeyPair.setPrivateKey(ByteArray(32) { (it + 101).toByte() }, 0)
        val deskPublic = ByteArray(32)
        desk.localKeyPair.getPublicKey(deskPublic, 0)
        phone.remotePublicKey.setPublicKey(deskPublic, 0)
        phone.start()
        desk.start()
        val message = ByteArray(1024)
        val payload = ByteArray(1024)
        val first = phone.writeMessage(message, 0, ByteArray(0), 0, 0)
        desk.readMessage(message, 0, first, payload, 0)
        val second = desk.writeMessage(message, 0, ByteArray(0), 0, 0)
        phone.readMessage(message, 0, second, payload, 0)
        val pairs = phone.split() to desk.split()
        phone.destroy()
        desk.destroy()
        return pairs
    }

    /** Bug hunt: a PC that hangs up on a saved pairing (reinstalled, reset) was reported as offline and retried. */
    @Test fun aPcThatHangsUpDuringTheHandshakeTurnsThePhoneAwayInsteadOfLookingOffline() {
        val deskKey = ByteArray(32).also { HandshakeState(DESK_NOISE, HandshakeState.RESPONDER).run {
            localKeyPair.generateKeyPair(); localKeyPair.getPublicKey(it, 0); destroy() } }
        val target = DeskTarget("Demo PC", deskKey, DeskAddress.parse("192.168.1.20")!!, 18_990)
        val sent = ByteArrayOutputStream()
        val failure = DeskIdentity.create().use { identity ->
            assertThrows(DeskFailure::class.java) {
                DeskWire.authenticate(DeskFrames(ByteArrayInputStream(ByteArray(0)), sent), target, identity, null)
            }
        }
        assertEquals(DESK_TURNED_AWAY, failure.description)
        assertFalse("Retrying only adds failures on the PC", failure.network)
        assertTrue("The handshake was sent before the PC hung up", sent.size() > 0)
    }

    /** #172: a reply that starts and then stops is a dropped network, not a PC that turned the phone away. */
    @Test fun aReplyCutOffPartwayIsANetworkDropNotATurnAway() {
        val deskKey = ByteArray(32).also { HandshakeState(DESK_NOISE, HandshakeState.RESPONDER).run {
            localKeyPair.generateKeyPair(); localKeyPair.getPublicKey(it, 0); destroy() } }
        val target = DeskTarget("Demo PC", deskKey, DeskAddress.parse("192.168.1.20")!!, 18_990)
        // One length byte, a whole length with half a body, and a whole length with no body.
        for (partial in listOf(byteArrayOf(0), byteArrayOf(0, 64) + ByteArray(20), byteArrayOf(0, 64))) {
            val error = DeskIdentity.create().use { identity ->
                runCatching {
                    DeskWire.authenticate(DeskFrames(ByteArrayInputStream(partial), ByteArrayOutputStream()), target, identity, null)
                }.exceptionOrNull()
            }
            assertTrue("${partial.size} bytes: $error", error is java.io.EOFException)
            assertFalse(error is DeskFailure)
        }
    }

    @Test fun framesAreLengthPrefixedBigEndian() {
        val out = ByteArrayOutputStream()
        writer(out).write(byteArrayOf(7, 8, 9))
        assertArrayEquals(byteArrayOf(0, 3, 7, 8, 9), out.toByteArray())
    }

    @Test fun framesWriteOnlyTheRequestedPrefix() {
        val out = ByteArrayOutputStream()
        writer(out).write(byteArrayOf(1, 2, 3, 4), 2)
        assertArrayEquals(byteArrayOf(1, 2), reader(out.toByteArray()).read())
    }

    @Test fun framesRoundTripInOrderUpToTheMaximumSize() {
        val out = ByteArrayOutputStream()
        val big = ByteArray(65_535) { it.toByte() }
        val frames = writer(out)
        frames.write(byteArrayOf(1))
        frames.write(big)
        val read = reader(out.toByteArray())
        assertArrayEquals(byteArrayOf(1), read.read())
        assertArrayEquals(big, read.read())
    }

    @Test fun framesRejectEmptyOversizedAndOverlongWrites() {
        val frames = writer(ByteArrayOutputStream())
        assertThrows(IllegalArgumentException::class.java) { frames.write(ByteArray(0)) }
        assertThrows(IllegalArgumentException::class.java) { frames.write(ByteArray(65_536)) }
        assertThrows(IllegalArgumentException::class.java) { frames.write(ByteArray(4), 5) }
        assertThrows(IllegalArgumentException::class.java) { frames.write(ByteArray(4), 0) }
    }

    @Test fun framesRejectEmptyAndTruncatedReads() {
        assertThrows(IllegalArgumentException::class.java) { reader(byteArrayOf(0, 0)).read() }
        assertThrows(EOFException::class.java) { reader(byteArrayOf(0, 5, 1, 2)).read() }
        assertThrows(EOFException::class.java) { reader(ByteArray(0)).read() }
    }

    @Test fun wireRoundTripsASmallMessageInOneFrame() {
        val (phone, desk) = handshake()
        val out = ByteArrayOutputStream()
        val message = buildJsonObject {
            put("type", "task.get")
            put("id", 7)
            put("text", "héllo")
        }
        DeskWire(writer(out), phone).send(message)
        val bytes = out.toByteArray()
        val clearSize = message.toString().encodeToByteArray().size
        // Two length bytes, one continuation flag and a 16-byte tag around the JSON.
        assertEquals(2 + 1 + clearSize + 16, bytes.size)
        val received = DeskWire(reader(bytes), desk).receive()
        assertEquals(message.toString(), received.toString())
        assertEquals("task.get", received.string("type"))
        assertEquals(7L, received.number("id"))
    }

    @Test fun wireSplitsLargeMessagesAndJoinsThemAgain() {
        val (phone, desk) = handshake()
        val out = ByteArrayOutputStream()
        val message = buildJsonObject { put("text", "a".repeat(200_000)) }
        DeskWire(writer(out), phone).send(message)

        val frames = reader(out.toByteArray())
        val sizes = mutableListOf<Int>()
        repeat(4) { sizes += frames.read().size }
        assertEquals(listOf(65_535, 65_535, 65_535), sizes.take(3))
        assertThrows(EOFException::class.java) { frames.read() }

        val received = DeskWire(reader(out.toByteArray()), desk).receive()
        assertEquals(200_000, received.string("text").length)
    }

    @Test fun wireKeepsMessagesInOrder() {
        val (phone, desk) = handshake()
        val out = ByteArrayOutputStream()
        val sender = DeskWire(writer(out), phone)
        sender.send(buildJsonObject { put("n", 1) })
        sender.send(buildJsonObject { put("n", 2) })
        val receiver = DeskWire(reader(out.toByteArray()), desk)
        assertEquals(1L, receiver.receive().number("n"))
        assertEquals(2L, receiver.receive().number("n"))
    }

    @Test fun wireRefusesMessagesOverTheLimit() {
        val (phone, _) = handshake()
        val message = buildJsonObject { put("text", "a".repeat(DESK_MESSAGE_LIMIT)) }
        assertThrows(IllegalArgumentException::class.java) {
            DeskWire(writer(ByteArrayOutputStream()), phone).send(message)
        }
    }

    @Test fun wireRejectsATamperedFrame() {
        val (phone, desk) = handshake()
        val out = ByteArrayOutputStream()
        DeskWire(writer(out), phone).send(buildJsonObject { put("type", "ping") })
        val bytes = out.toByteArray()
        bytes[5] = (bytes[5].toInt() xor 1).toByte()
        assertThrows(Exception::class.java) { DeskWire(reader(bytes), desk).receive() }
    }

    @Test fun wireRejectsFramesTooShortToHoldATagAndFlag() {
        val (_, desk) = handshake()
        val out = ByteArrayOutputStream()
        writer(out).write(ByteArray(17))
        assertThrows(IllegalArgumentException::class.java) { DeskWire(reader(out.toByteArray()), desk).receive() }
    }
}
