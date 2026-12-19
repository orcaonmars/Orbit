package com.hydrogen.ai.desktop

import com.southernstorm.noise.protocol.CipherStatePair
import com.southernstorm.noise.protocol.HandshakeState
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal const val DESK_NOISE = "Noise_IK_25519_AESGCM_SHA256"
internal const val DESK_PROLOGUE = "orbit-desk/1"
private const val FRAME = 65_535
private const val TAG = 16
private const val PART = FRAME - TAG - 1
internal const val DESK_MESSAGE_LIMIT = 4 * 1024 * 1024

/**
 * The PC took the connection, read the handshake and hung up without a reply. It does that when it no longer
 * knows its own key (Orbit Desktop reinstalled or reset) or has paused this phone after failed tries. Retrying
 * can't help and each try counts as another failure on the PC, so this is not a network loss.
 */
internal const val DESK_TURNED_AWAY = "Your PC closed the connection without accepting this phone. " +
    "If Orbit Desktop was reinstalled or reset, forget this PC and pair again. After several failed tries, wait 10 minutes."

internal class DeskFrames(input: InputStream, output: OutputStream) {
    private val reader = DataInputStream(input)
    private val writer = DataOutputStream(output)

    fun read(): ByteArray {
        val size = reader.readUnsignedShort()
        require(size > 0)
        return ByteArray(size).also { reader.readFully(it) }
    }

    /**
     * The PC's handshake reply. A PC that no longer knows this phone closes the connection before sending anything,
     * which is [DESK_TURNED_AWAY]. Once the reply has started, the connection ending is a dropped network, so a saved
     * pairing keeps its reconnect attempts (#172).
     */
    fun readReply(): ByteArray {
        val first = reader.read()
        if (first < 0) throw DeskFailure(DESK_TURNED_AWAY)
        val size = (first shl 8) or reader.readUnsignedByte()
        require(size > 0)
        return ByteArray(size).also { reader.readFully(it) }
    }

    fun write(bytes: ByteArray, size: Int = bytes.size) {
        require(size in 1..FRAME && size <= bytes.size)
        writer.writeShort(size)
        writer.write(bytes, 0, size)
        writer.flush()
    }
}

/** One reader, one serialized writer. Dispose only after both have stopped. */
internal class DeskWire(private val frames: DeskFrames, private val ciphers: CipherStatePair) : AutoCloseable {
    fun send(message: JsonObject) {
        val bytes = message.toString().encodeToByteArray()
        require(bytes.size in 1..DESK_MESSAGE_LIMIT)
        var start = 0
        while (start < bytes.size) {
            val end = minOf(bytes.size, start + PART)
            val part = ByteArray(end - start + 1)
            part[0] = if (end == bytes.size) 0 else 1
            bytes.copyInto(part, 1, start, end)
            val encrypted = ByteArray(part.size + TAG)
            val count = ciphers.sender.encryptWithAd(null, part, 0, encrypted, 0, part.size)
            frames.write(encrypted, count)
            start = end
        }
    }

    fun receive(): JsonObject {
        val joined = ByteArrayOutputStream()
        // The desktop fills every nonfinal piece, so a valid message needs at most 65 pieces.
        repeat(128) {
            val frame = frames.read()
            require(frame.size > TAG + 1)
            val clear = ByteArray(frame.size - TAG)
            val size = ciphers.receiver.decryptWithAd(null, frame, 0, clear, 0, frame.size)
            require(size == clear.size && clear[0].toInt() in 0..1)
            require(joined.size() + size - 1 <= DESK_MESSAGE_LIMIT)
            if (joined.size() == 0 && clear[0].toInt() == 0) {
                return parseDeskJson(clear.copyOfRange(1, size))
            }
            joined.write(clear, 1, size - 1)
            if (clear[0].toInt() == 0) return parseDeskJson(joined.toByteArray())
        }
        throw DeskFailure("Your PC sent a message too long to receive. Try again.")
    }

    override fun close() = ciphers.destroy()

    companion object {
        fun authenticate(
            frames: DeskFrames,
            target: DeskTarget,
            identity: DeskIdentity,
            offer: DeskOffer?,
            now: Long = System.currentTimeMillis()
        ): DeskWire {
            offer?.checkEndpoint(target, now)
            val state = HandshakeState(DESK_NOISE, HandshakeState.INITIATOR)
            try {
                val prologue = DESK_PROLOGUE.encodeToByteArray()
                state.setPrologue(prologue, 0, prologue.size)
                state.localKeyPair.setPrivateKey(identity.privateKey, 0)
                state.remotePublicKey.setPublicKey(target.key, 0)
                val shared = ByteArray(32)
                try {
                    state.localKeyPair.calculate(shared, 0, state.remotePublicKey)
                    require(shared.any { it != 0.toByte() })
                } finally {
                    shared.fill(0)
                }
                state.start()
                val payload = buildJsonObject {
                    put("v", 1)
                    put("device", "Orbit Android")
                    if (offer != null) putJsonObject("pair") {
                        put("id", offer.pairingId)
                        put("proof", offer.proof(identity.publicKey, target.key))
                    }
                }.toString().encodeToByteArray()
                val out = ByteArray(payload.size + 96)
                frames.write(out, state.writeMessage(out, 0, payload, 0, payload.size))
                val response = frames.readReply()
                require(response.size in 48..8192)
                val clear = ByteArray(response.size)
                val size = state.readMessage(response, 0, response.size, clear, 0)
                val reply = parseDeskJson(clear.copyOf(size))
                require(state.action == HandshakeState.SPLIT && reply.number("v") == 1L)
                if ("error" in reply) throw DeskFailure(when (reply.string("error")) {
                    "pairing-expired" -> "The code expired or was already used. Show a new code."
                    "not-paired" -> "This phone is no longer paired. Forget the PC and pair again."
                    "unsupported-version" -> "Update Orbit on both devices before connecting."
                    else -> "Couldn't pair. Check the code and try again."
                })
                require(reply.string("device") == identity.id)
                return DeskWire(frames, state.split())
            } finally {
                state.destroy()
            }
        }
    }
}
