package com.hydrogen.ai.desktop

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.hydrogen.ai.data.profileKeyAlias
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class DeskPair(val target: DeskTarget, val identity: DeskIdentity) : AutoCloseable {
    override fun close() = identity.close()
}

/** A single dedicated binding. Codes, proof, task names, prompts and output never enter this record. */
internal class DeskVault(context: Context) : DeskStorage {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val keyAlias = context.profileKeyAlias(ALIAS)

    override val generation get() = epoch.get()

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(create: Boolean): SecretKey {
        val existing = store().getKey(keyAlias, null)
        if (existing is SecretKey) return existing
        check(create)
        val spec = KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(spec)
            generateKey()
        }
    }

    override fun save(pair: DeskPair, expectedGeneration: Long) = synchronized(lock) {
        check(epoch.get() == expectedGeneration && !prefs.contains(RECORD))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        require(cipher.iv.size == 12)
        cipher.updateAAD(ALIAS.encodeToByteArray())
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use {
            it.writeUTF(pair.target.address.host)
            it.writeInt(pair.target.port)
            it.writeUTF(pair.target.name.deviceLabel())
            it.write(pair.target.key)
        }
        cipher.updateAAD(byteArrayOf(1))
        val clear = buffer.toByteArray() + pair.identity.privateKey
        val sealed = try {
            cipher.iv + cipher.doFinal(clear)
        } finally {
            clear.fill(0)
        }
        if (!prefs.edit().putString(RECORD, sealed.base64Url()).commit()) {
            // Keep the commit result. If the rollback also fails, destroy the wrapping key.
            val rollback = prefs.edit()
            rollback.remove(RECORD)
            if (!rollback.commit()) store().deleteEntry(keyAlias)
            throw IOException("Could not store desktop pairing")
        }
        epoch.incrementAndGet()
        Unit
    }

    override fun load(): DeskPair? = synchronized(lock) {
        val value = prefs.getString(RECORD, null) ?: return null
        require(value.length in 48..2048)
        val sealed = Base64.getUrlDecoder().decode(value)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, sealed, 0, 12))
        cipher.updateAAD(ALIAS.encodeToByteArray())
        cipher.updateAAD(byteArrayOf(1))
        val clear = cipher.doFinal(sealed, 12, sealed.size - 12)
        try {
            DataInputStream(ByteArrayInputStream(clear)).use {
                val address = requireNotNull(DeskAddress.parse(it.readUTF()))
                val port = it.readInt()
                val name = it.readUTF().deviceLabel()
                require(it.available() == 64)
                val target = DeskTarget(name, ByteArray(32).also(it::readFully), address, port)
                DeskPair(target, DeskIdentity(ByteArray(32).also(it::readFully)))
            }
        } finally {
            clear.fill(0)
        }
    }

    /** True when a pairing record is saved. Cheap: it does not decrypt or touch the key. */
    fun hasPairing(): Boolean = synchronized(lock) { prefs.contains(RECORD) }

    override fun forget() = synchronized(lock) {
        epoch.incrementAndGet()
        try {
            val cleared = prefs.edit().clear().commit()
            store().deleteEntry(keyAlias)
            if (!cleared) throw IOException("Could not clear desktop pairing")
        } catch (_: Exception) {
            throw IOException("Could not remove desktop pairing")
        }
    }

    private companion object {
        const val PREFS = "orbit_desktop_link"
        const val ALIAS = "orbit.desktop.ik.v1"
        const val RECORD = "paired"
        val lock = Any()
        val epoch = AtomicLong()
    }
}
