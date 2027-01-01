package com.hydrogen.ai.backup

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * A chat backup only its password opens: a header, then the compressed backup under AES-256-GCM. The header holds what is
 * needed to turn the password into the key again, and is covered by the seal. Everything happens on this phone.
 */
internal object SealedBackup {
    class NotABackup : IOException()
    class Newer : IOException()
    /** The password is wrong or the file was changed. The seal can't tell these apart. */
    class Locked : IOException()

    /** The password itself is never kept. */
    class Key(val salt: ByteArray, val rounds: Int, val bytes: ByteArray) {
        override fun toString() = "Key"
    }

    private const val NAME = "ORBITBK"
    private const val VERSION = '1'
    const val ROUNDS = 600_000
    private const val SALT = 16
    private const val NONCE = 12
    private const val HEADER = 8 + 4 + SALT + NONCE
    private val random = SecureRandom()

    fun newKey(password: String, rounds: Int = ROUNDS): Key = key(password, ByteArray(SALT).also(random::nextBytes), rounds)

    private fun key(password: String, salt: ByteArray, rounds: Int): Key {
        val spec = PBEKeySpec(password.toCharArray(), salt, rounds, 256)
        try {
            return Key(salt, rounds, SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded)
        } finally {
            spec.clearPassword()
        }
    }

    fun seal(plain: InputStream, key: Key): ByteArray {
        // A new nonce every time: one key seals many backups.
        val nonce = ByteArray(NONCE).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER).put((NAME + VERSION).toByteArray()).putInt(key.rounds).put(key.salt).put(nonce).array()
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { plain.copyTo(it) } }.toByteArray()
        return header + cipher(Cipher.ENCRYPT_MODE, key, header).doFinal(packed)
    }

    /** True when [key] was made for this file, so nobody needs to type the password again. */
    fun fits(sealed: ByteArray, key: Key): Boolean = header(sealed).let { it.rounds == key.rounds && it.salt.contentEquals(key.salt) }

    fun keyFor(sealed: ByteArray, password: String): Key = header(sealed).let { key(password, it.salt, it.rounds) }

    /** Throws unless [sealed] is whole and [key] opens it. The seal covers every byte, so nothing needs unpacking. */
    fun check(sealed: ByteArray, key: Key) {
        unseal(sealed, key)
    }

    private fun unseal(sealed: ByteArray, key: Key): ByteArray {
        header(sealed)
        return try {
            cipher(Cipher.DECRYPT_MODE, key, sealed.copyOf(HEADER)).doFinal(sealed, HEADER, sealed.size - HEADER)
        } catch (_: GeneralSecurityException) {
            throw Locked()
        }
    }

    fun open(sealed: ByteArray, key: Key, limit: Int): ByteArray {
        val packed = unseal(sealed, key)
        val out = ByteArrayOutputStream()
        GZIPInputStream(packed.inputStream()).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > limit) throw NotABackup()
            }
        }
        return out.toByteArray()
    }

    private class Header(val salt: ByteArray, val rounds: Int)

    private fun header(sealed: ByteArray): Header {
        if (sealed.size < HEADER + 16 || String(sealed, 0, 7, Charsets.ISO_8859_1) != NAME) throw NotABackup()
        if (sealed[7] != VERSION.code.toByte()) throw Newer()
        val rounds = ByteBuffer.wrap(sealed, 8, 4).int
        // A changed file must not make the phone work for hours.
        if (rounds !in 1..5_000_000) throw NotABackup()
        return Header(sealed.copyOfRange(12, 12 + SALT), rounds)
    }

    private fun cipher(mode: Int, key: Key, header: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, SecretKeySpec(key.bytes, "AES"), GCMParameterSpec(128, header, HEADER - NONCE, NONCE))
        updateAAD(header)
    }
}
