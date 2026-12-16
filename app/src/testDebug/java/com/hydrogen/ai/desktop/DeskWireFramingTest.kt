package com.hydrogen.ai.desktop

import com.southernstorm.noise.protocol.CipherStatePair
import com.southernstorm.noise.protocol.HandshakeState
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Frame and piece handling from PROTOCOL.md "Transport and framing", without sockets. */
class DeskWireFramingTest {
    private val part = 65_535 - 16 - 1

    /** Both ends of a finished in-memory IK handshake: phone sender pairs with desktop receiver. */
    private class Link {
        val phone: CipherStatePair
        val desk: CipherStatePair

        init {
            val pc = DeskIdentity.create()
            val handset = DeskIdentity.create()
            val prologue = DESK_PROLOGUE.encodeToByteArray()
            val initiator = HandshakeState(DESK_NOISE, HandshakeState.INITIATOR)
            val responder = HandshakeState(DESK_NOISE, HandshakeState.RESPONDER)
            initiator.setPrologue(prologue, 0, prologue.size)
            responder.setPrologue(prologue, 0, prologue.size)
            initiator.localKeyPair.setPrivateKey(handset.privateKey, 0)
            initiator.remotePublicKey.setPublicKey(pc.publicKey, 0)
            responder.localKeyPair.setPrivateKey(pc.privateKey, 0)
            initiator.start()
            responder.start()
            val buffer = ByteArray(512)
            val scratch = ByteArray(512)
            responder.readMessage(buffer, 0, initiator.writeMessage(buffer, 0, ByteArray(0), 0, 0), scratch, 0)
            initiator.readMessage(buffer, 0, responder.writeMessage(buffer, 0, ByteArray(0), 0, 0), scratch, 0)
            phone = initiator.split()
            desk = responder.split()
            initiator.destroy()
            responder.destroy()
            pc.close()
            handset.close()
        }
    }

    private fun sender(link: Link, sink: ByteArrayOutputStream) =
        DeskWire(DeskFrames(ByteArrayInputStream(ByteArray(0)), sink), link.phone)

    private fun receiver(link: Link, source: InputStream) =
        DeskWire(DeskFrames(source, ByteArrayOutputStream()), link.desk)

    private fun message(size: Int): JsonObject {
        // {"t":"..."} adds 8 bytes around the text.
        return buildJsonObject { put("t", "a".repeat(size - 8)) }
    }

    /** Counts frames on the wire by walking the 2-byte length headers. */
    private fun frameSizes(bytes: ByteArray): List<Int> {
        val sizes = mutableListOf<Int>()
        var at = 0
        while (at < bytes.size) {
            val size = ((bytes[at].toInt() and 255) shl 8) or (bytes[at + 1].toInt() and 255)
            sizes += size
            at += 2 + size
        }
        assertEquals(bytes.size, at)
        return sizes
    }

    /** Encrypts one raw piece (flag byte included) in the direction receiver() reads, bypassing DeskWire.send. */
    private fun rawPiece(link: Link, frames: DeskFrames, piece: ByteArray) {
        val out = ByteArray(piece.size + 16)
        frames.write(out, link.phone.sender.encryptWithAd(null, piece, 0, out, 0, piece.size))
    }

    @Test fun roundTripsAcrossPieceBoundaries() {
        for ((size, pieces) in listOf(9 to 1, part to 1, part + 1 to 2, 2 * part to 2, 2 * part + 1 to 3, 1_000_000 to 16)) {
            val link = Link()
            val sink = ByteArrayOutputStream()
            val sent = message(size)
            assertEquals(size, sent.toString().encodeToByteArray().size)
            sender(link, sink).send(sent)
            val wire = sink.toByteArray()
            val frames = frameSizes(wire)
            assertEquals("pieces for $size", pieces, frames.size)
            // Every nonfinal piece is full, as the desktop also does, and no frame is empty.
            assertTrue(frames.dropLast(1).all { it == 65_535 })
            assertTrue(frames.all { it > 17 })
            assertEquals(sent, receiver(link, ByteArrayInputStream(wire)).receive())
        }
    }

    @Test fun consecutiveMessagesKeepNonceOrder() {
        val link = Link()
        val sink = ByteArrayOutputStream()
        val wire = sender(link, sink)
        val messages = (1..5).map { buildJsonObject { put("id", it); put("type", "ping") } }
        messages.forEach(wire::send)
        val reader = receiver(link, ByteArrayInputStream(sink.toByteArray()))
        assertEquals(messages, List(5) { reader.receive() })
    }

    @Test fun refusesToSendEmptyOrOversizedMessages() {
        val link = Link()
        val sink = ByteArrayOutputStream()
        val wire = sender(link, sink)
        assertThrows(IllegalArgumentException::class.java) { wire.send(message(DESK_MESSAGE_LIMIT + 1)) }
        assertEquals(0, sink.size())
        val frames = DeskFrames(ByteArrayInputStream(ByteArray(0)), sink)
        assertThrows(IllegalArgumentException::class.java) { frames.write(ByteArray(0)) }
        assertThrows(IllegalArgumentException::class.java) { frames.write(ByteArray(65_536)) }
        assertThrows(IllegalArgumentException::class.java) { frames.write(ByteArray(4), 5) }
        assertEquals(0, sink.size())
        // The largest message the desktop will assemble still goes through.
        val limit = message(DESK_MESSAGE_LIMIT)
        wire.send(limit)
        assertEquals(limit, receiver(link, ByteArrayInputStream(sink.toByteArray())).receive())
    }

    @Test fun truncatedAndEmptyFramesFailCleanly() {
        val link = Link()
        val sink = ByteArrayOutputStream()
        sender(link, sink).send(message(100))
        val good = sink.toByteArray()
        // Cut inside the header and inside the body: the stream ends, nothing is half-parsed.
        for (cut in listOf(0, 1, 2, 50, good.size - 1)) {
            assertThrows(EOFException::class.java) {
                receiver(Link(), ByteArrayInputStream(good.copyOf(cut))).receive()
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            DeskFrames(ByteArrayInputStream(byteArrayOf(0, 0, 1)), ByteArrayOutputStream()).read()
        }
        // A frame too short to carry a tag and a flag byte is refused before decryption.
        for (short in listOf(1, 16, 17)) {
            val frame = byteArrayOf(0, short.toByte()) + ByteArray(short)
            assertThrows(IllegalArgumentException::class.java) { receiver(link, ByteArrayInputStream(frame)).receive() }
        }
    }

    @Test fun tamperedOrReplayedFramesFailAuthentication() {
        val link = Link()
        val sink = ByteArrayOutputStream()
        sender(link, sink).send(message(100))
        val good = sink.toByteArray()
        val flipped = good.copyOf().also { it[40] = (it[40].toInt() xor 1).toByte() }
        assertTrue(runCatching { receiver(link, ByteArrayInputStream(flipped)).receive() }.exceptionOrNull() is Exception)

        val fresh = Link()
        val out = ByteArrayOutputStream()
        sender(fresh, out).send(message(100))
        val once = out.toByteArray()
        val reader = receiver(fresh, ByteArrayInputStream(once + once))
        assertEquals(message(100), reader.receive())
        assertTrue(runCatching { reader.receive() }.exceptionOrNull() is Exception)
    }

    @Test fun malformedPiecesAreRejected() {
        fun attempt(build: (Link, DeskFrames) -> Unit): Throwable? {
            val link = Link()
            val sink = ByteArrayOutputStream()
            build(link, DeskFrames(ByteArrayInputStream(ByteArray(0)), sink))
            return runCatching { receiver(link, ByteArrayInputStream(sink.toByteArray())).receive() }.exceptionOrNull()
        }
        val json = """{"type":"ping"}""".encodeToByteArray()
        // Unknown flag value.
        assertTrue(attempt { link, frames -> rawPiece(link, frames, byteArrayOf(2) + json) } is IllegalArgumentException)
        // Empty pieces are never produced by the desktop and are refused.
        assertTrue(attempt { link, frames -> rawPiece(link, frames, byteArrayOf(0)) } is IllegalArgumentException)
        assertTrue(attempt { link, frames ->
            rawPiece(link, frames, byteArrayOf(1))
            rawPiece(link, frames, byteArrayOf(0) + json)
        } is IllegalArgumentException)
        // Valid pieces whose payload is not one JSON object.
        for (body in listOf("[1]", "\"text\"", "", "{\"a\":", "{} {}")) {
            assertTrue(body, attempt { link, frames -> rawPiece(link, frames, byteArrayOf(0) + body.encodeToByteArray()) } is Exception)
        }
        // Small nonfinal pieces cannot be used to keep the reader busy forever.
        val endless = attempt { link, frames -> repeat(130) { rawPiece(link, frames, byteArrayOf(1, 32)) } }
        assertTrue(endless is DeskFailure)
        // Joined pieces past 4 MiB close the connection before the final piece arrives.
        val oversized = attempt { link, frames ->
            val full = ByteArray(part + 1) { 32 }.also { it[0] = 1 }
            repeat(DESK_MESSAGE_LIMIT / part + 1) { rawPiece(link, frames, full) }
            rawPiece(link, frames, byteArrayOf(0) + json)
        }
        assertTrue(oversized is IllegalArgumentException)
        // Split pieces that join into valid JSON are accepted even when nonfinal pieces are short.
        val link = Link()
        val sink = ByteArrayOutputStream()
        val frames = DeskFrames(ByteArrayInputStream(ByteArray(0)), sink)
        rawPiece(link, frames, byteArrayOf(1) + json.copyOf(5))
        rawPiece(link, frames, byteArrayOf(0) + json.copyOfRange(5, json.size))
        assertEquals("ping", receiver(link, ByteArrayInputStream(sink.toByteArray())).receive().string("type"))
    }
}
