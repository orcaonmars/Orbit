package com.hydrogen.ai.desktop

import com.southernstorm.noise.protocol.Noise
import java.io.IOException
import java.net.InetAddress
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/** Only fixed local descriptions may reach the UI. Decoder exceptions can contain the entire pairing code. */
internal class DeskFailure(val description: String, val network: Boolean = false) : IOException(description)

internal fun ByteArray.base64Url(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(this)

internal fun String.readKey(size: Int): ByteArray = Base64.getUrlDecoder().decode(this).also {
    require(it.size == size && it.base64Url() == this)
}

private fun digest(key: ByteArray) = MessageDigest.getInstance("SHA-256").digest(key)
internal fun deviceId(key: ByteArray) = digest(key).copyOf(12).base64Url()
internal fun fingerprint(key: ByteArray) = digest(key).take(8)
    .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
    .uppercase().chunked(4).joinToString(" ")

internal fun JsonPrimitive.asText(): String = content.also { require(isString) }
internal fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.asText()
internal fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.run { require(!isString); long }
internal fun JsonObject.flag(key: String) = getValue(key).jsonPrimitive.run { require(!isString); boolean }
internal fun String.checkedId() = also { require(length in 1..128 && ID.matches(this)) }
private val ID = Regex("[A-Za-z0-9_-]+")
private val UNSAFE_LABEL = Regex("[\\p{Cc}\\p{Cf}]")
internal fun String.deviceLabel(fallback: String = "Pagoda Desktop") =
    replace(UNSAFE_LABEL, "").trim().takeWhole(80).ifEmpty { fallback }

/** At most [max] chars from the start, never ending on the first half of an emoji or other surrogate pair. */
internal fun String.takeWhole(max: Int): String {
    if (length <= max) return this
    val splitsPair = max > 0 && Character.isHighSurrogate(this[max - 1]) && Character.isLowSurrogate(this[max])
    val cut = if (splitsPair) max - 1 else max
    return substring(0, cut.coerceAtLeast(0))
}

/** At most [max] chars from the end, never starting on the second half of an emoji or other surrogate pair. */
internal fun String.takeLastWhole(max: Int): String {
    if (length <= max) return this
    val start = length - max.coerceAtLeast(0)
    val splitsPair = start in 1 until length && Character.isLowSurrogate(this[start]) &&
        Character.isHighSurrogate(this[start - 1])
    return substring(if (splitsPair) start + 1 else start)
}

internal fun parseDeskJson(bytes: ByteArray): JsonObject {
    val body = bytes.decodeToString(throwOnInvalidSequence = true)
    // Limit depth and element count before a JSON tree can allocate unbounded numbers of tiny elements.
    var quoted = false
    var escaped = false
    var depth = 0
    var fields = 0
    for (c in body) {
        if (escaped) escaped = false
        else if (quoted && c == '\\') escaped = true
        else if (c == '"') quoted = !quoted
        else if (!quoted) when (c) {
            '[', '{' -> require(++depth <= 24)
            ']', '}' -> require(--depth >= 0)
            ',' -> require(++fields <= 60_000)
        }
    }
    require(depth == 0 && !quoted)
    return Json.parseToJsonElement(body).jsonObject
}

/** The v1 server advertises up to six IPv4 literals. Never resolve names or try unselected addresses. */
@ConsistentCopyVisibility
internal data class DeskAddress private constructor(val host: String, val tailnet: Boolean) {
    fun address(): InetAddress = InetAddress.getByAddress(host.split('.').map { it.toInt().toByte() }.toByteArray())

    companion object {
        fun parse(host: String): DeskAddress? {
            val parts = host.split('.')
            if (host.length !in 7..15 || parts.size != 4) return null
            val bytes = parts.map { part ->
                val octet = part.toIntOrNull() ?: return null
                if (octet !in 0..255 || octet.toString() != part) return null
                octet
            }
            val (a, b) = bytes
            val tailnet = a == 100 && b in 64..127
            val local = a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) ||
                (a == 169 && b == 254) || host == "127.0.0.1"
            return if (local || tailnet) DeskAddress(host, tailnet) else null
        }
    }
}

internal class DeskTarget(val name: String, val key: ByteArray, val address: DeskAddress, val port: Int) {
    init {
        require(port in 1024..65535 && key.size == 32 && DeskAddress.parse(address.host) == address)
    }
    val fingerprint = fingerprint(key)
}

/** Short lived. No data-class toString, saved state, analytics or preferences. */
internal class DeskOffer private constructor(
    val name: String,
    private val key: ByteArray,
    private val port: Int,
    val addresses: List<DeskAddress>,
    val expires: Long,
    val pairingId: String,
    private val code: ByteArray
) {
    val fingerprint = fingerprint(key)

    fun matchesFingerprint(lastGroup: String) = lastGroup.length == 4 &&
        fingerprint.takeLast(4).equals(lastGroup, ignoreCase = true)

    fun target(address: DeskAddress): DeskTarget {
        require(address in addresses)
        return DeskTarget(name, key.copyOf(), address, port)
    }

    fun checkTime(now: Long) {
        if (expires <= now) throw DeskFailure("This code expired. Show a new code on your computer.")
        if (expires > now + 6 * 60_000) throw DeskFailure("Check the time on both devices and show a new code.")
    }

    /** Check the scanned endpoint before connecting, and again before presenting proof. */
    fun checkEndpoint(target: DeskTarget, now: Long) {
        checkTime(now)
        if (target.port != port || target.address !in addresses || !key.contentEquals(target.key) ||
            code.all { it == 0.toByte() }
        ) throw DeskFailure("Show a new pairing code on your PC and scan it again.")
    }

    fun proof(phone: ByteArray, desktop: ByteArray): String {
        require(phone.size == 32 && key.contentEquals(desktop) && code.any { it != 0.toByte() })
        // The server uses the UTF-8 base64url text itself as the HMAC key.
        return Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(code, "HmacSHA256"))
            update("orbit-desk-pair-1\u0000$pairingId\u0000".encodeToByteArray())
            update(phone)
            doFinal(desktop).base64Url()
        }
    }

    fun destroy() = code.fill(0)

    companion object {
        private const val PREFIX = "orbit-desk:1:"
        const val MAX_LENGTH = 4096
        private val VERSIONED = Regex("^orbit-desk:([0-9]{1,4}):")
        private const val UPDATE = "This code is from a newer Pagoda Desktop. Update Pagoda on this phone, then scan again."

        fun read(raw: String, now: Long = System.currentTimeMillis()): DeskOffer {
            try {
                val input = raw.trim()
                require(input.length <= MAX_LENGTH)
                // A newer desktop bumps the version in the prefix and the body. Ask for an update, not a rescan.
                val prefixed = VERSIONED.find(input)?.groupValues?.get(1)?.toIntOrNull()
                if (prefixed != null && prefixed > 1) throw DeskFailure(UPDATE)
                require(input.startsWith(PREFIX))
                val data = parseDeskJson(Base64.getUrlDecoder().decode(input.removePrefix(PREFIX)))
                val version = data.number("v")
                if (version > 1L) throw DeskFailure(UPDATE)
                require(version == 1L)
                val keys = data.string("k").readKey(32)
                require(keys.any { it != 0.toByte() })
                val port = data.number("p").also { require(it in 1024..65535) }.toInt()
                val id = data.string("i").also { it.readKey(12) }
                val code = data.string("c").also { it.readKey(16).fill(0) }
                val hosts = data.getValue("h").jsonArray
                require(hosts.size <= 6)
                val addresses = hosts.mapNotNull { DeskAddress.parse(it.jsonPrimitive.asText()) }
                    .distinct().sortedBy { it.tailnet }
                if (addresses.isEmpty()) throw DeskFailure("No local address found. Connect the PC to your network and show a new code.")
                return DeskOffer(
                    data.string("n").deviceLabel(), keys, port, addresses, data.number("x"), id,
                    code.encodeToByteArray()
                ).also { it.checkTime(now) }
            } catch (failure: DeskFailure) {
                throw failure
            } catch (_: Exception) {
                throw DeskFailure("That code could not be read. Use the full pairing code from Pagoda Desktop.")
            }
        }
    }
}

/** One phone key per pairing. Long-term storage is handled only by DeskVault. */
internal class DeskIdentity(val privateKey: ByteArray) : AutoCloseable {
    val publicKey = Noise.createDH("25519").run {
        try {
            require(privateKey.size == privateKeyLength)
            setPrivateKey(privateKey, 0)
            ByteArray(publicKeyLength).also { getPublicKey(it, 0) }
        } finally {
            destroy()
        }
    }
    val id = deviceId(publicKey)
    val fingerprint = fingerprint(publicKey)
    override fun close() = privateKey.fill(0)

    companion object {
        fun create() = DeskIdentity(ByteArray(32).also { Noise.random(it) })
    }
}
