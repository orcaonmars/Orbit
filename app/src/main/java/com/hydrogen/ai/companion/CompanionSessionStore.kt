package com.hydrogen.ai.companion

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.hydrogen.ai.data.profileKeyAlias
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface CompanionSessionStore {
    fun loadConfig(): CompanionConfig
    fun saveConfig(config: CompanionConfig)
    fun loadSession(): CompanionSession?
    /** Commit the verified session and the address shown in the pairing UI together. */
    fun saveSession(session: CompanionSession)
    /** Publish a replacement on the caller's dispatcher only after a successful save. */
    suspend fun replaceSession(session: CompanionSession, publish: () -> Boolean): Boolean {
        saveSession(session)
        return publish()
    }
    fun clearSession()
    suspend fun clearSessionForPrivacy() {
        clearSession()
        saveConfig(CompanionConfig())
    }
}

class InMemoryCompanionSessionStore(
    initialConfig: CompanionConfig = CompanionConfig(),
    initialSession: CompanionSession? = null
) : CompanionSessionStore {
    private val sessionLock = Any()

    @Volatile
    private var config: CompanionConfig = initialConfig

    private var session: CompanionSession? = initialSession?.let(::copySession)

    override fun loadConfig(): CompanionConfig = config

    override fun saveConfig(config: CompanionConfig) {
        this.config = config.copy(
            baseUrl = config.baseUrl.trim().trimEnd('/'),
            deviceName = config.deviceName.trim().ifBlank { CompanionDefaults.DEFAULT_DEVICE_NAME }
        )
    }

    override fun loadSession(): CompanionSession? = synchronized(sessionLock) {
        session?.let(::copySession)
    }

    override fun saveSession(session: CompanionSession) {
        synchronized(sessionLock) {
            this.session?.sessionKeyBytes?.fill(0)
            this.session = copySession(session)
            saveConfig(CompanionConfig(baseUrl = session.baseUrl, deviceName = session.deviceName))
        }
    }

    override fun clearSession() {
        synchronized(sessionLock) {
            this.session?.sessionKeyBytes?.fill(0)
            this.session = null
        }
    }

    private fun copySession(session: CompanionSession): CompanionSession = CompanionSession(
        baseUrl = session.baseUrl,
        deviceId = session.deviceId,
        deviceName = session.deviceName,
        keyId = session.keyId,
        sessionKeyBytes = session.sessionKeyBytes.copyOf(),
        encryptedTransport = session.encryptedTransport,
        pairedAtEpochSec = session.pairedAtEpochSec
    )
}

/** Keeps the two independent privacy removals observable and testable without a device keystore. */
internal fun clearCompanionSessionForPrivacy(revokeKey: () -> Unit, clearPreferences: () -> Boolean) {
    var failure: Exception? = null
    // Revoke first so a leftover encrypted session is unusable even if preference cleanup fails.
    try { revokeKey() } catch (error: Exception) { failure = error }
    try {
        if (!clearPreferences()) throw java.io.IOException("Could not clear saved PC pairing")
    } catch (error: Exception) {
        val prior = failure
        if (prior == null) failure = error else if (prior !== error) prior.addSuppressed(error)
    }
    failure?.let { throw it }
}

class AndroidKeystoreCompanionSessionStore(context: Context) : CompanionSessionStore {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val keyAlias = context.profileKeyAlias(KEY_ALIAS)

    override fun loadConfig(): CompanionConfig {
        val url = prefs.getString(KEY_BASE_URL, CompanionDefaults.defaultUrl())
            ?: CompanionDefaults.defaultUrl()
        val name = prefs.getString(KEY_DEVICE_NAME, CompanionDefaults.DEFAULT_DEVICE_NAME)
            ?: CompanionDefaults.DEFAULT_DEVICE_NAME
        return CompanionConfig(
            baseUrl = url.trim().trimEnd('/').ifBlank { CompanionDefaults.defaultUrl() },
            deviceName = name.trim().ifBlank { CompanionDefaults.DEFAULT_DEVICE_NAME }
        )
    }

    override fun saveConfig(config: CompanionConfig) {
        prefs.edit {
            putString(KEY_BASE_URL, config.baseUrl.trim().trimEnd('/'))
            putString(KEY_DEVICE_NAME, config.deviceName.trim().ifBlank { CompanionDefaults.DEFAULT_DEVICE_NAME })
        }
    }

    override fun loadSession(): CompanionSession? {
        return try {
            val deviceId = prefs.getString(KEY_DEVICE_ID, null)?.trim()?.takeIf { it.isNotBlank() }
            val keyId = prefs.getString(KEY_KEY_ID, null)?.trim()?.takeIf { it.isNotBlank() }
            val baseUrl = prefs.getString(KEY_SESSION_URL, null)?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() }
            val packedKey = prefs.getString(KEY_ENC_SESSION_KEY, null)?.takeIf { it.isNotBlank() }
            if (deviceId == null || keyId == null || baseUrl == null || packedKey == null) {
                if (hasAnySessionData()) clearSession()
                return null
            }

            val deviceName = prefs.getString(KEY_SESSION_DEVICE_NAME, CompanionDefaults.DEFAULT_DEVICE_NAME)
                ?.trim()?.ifBlank { CompanionDefaults.DEFAULT_DEVICE_NAME }
                ?: CompanionDefaults.DEFAULT_DEVICE_NAME
            val transport = prefs.getString(KEY_TRANSPORT, CompanionDefaults.ENCRYPTED_TRANSPORT_ID)
                ?.trim()?.ifBlank { CompanionDefaults.ENCRYPTED_TRANSPORT_ID }
                ?: CompanionDefaults.ENCRYPTED_TRANSPORT_ID
            val pairedAt = prefs.getLong(KEY_PAIRED_AT, 0L)

            val sessionKeyBytes = try {
                decryptSessionKey(packedKey)
            } catch (_: TransientKeystoreException) {
                // Keystore temporarily unusable: keep the pairing on disk so a later load can still use it.
                return null
            }
            if (sessionKeyBytes == null || sessionKeyBytes.size != SESSION_KEY_BYTES) {
                sessionKeyBytes?.fill(0)
                clearSession()
                return null
            }

            CompanionSession(
                baseUrl = baseUrl,
                deviceId = deviceId,
                deviceName = deviceName,
                keyId = keyId,
                sessionKeyBytes = sessionKeyBytes,
                encryptedTransport = transport,
                pairedAtEpochSec = pairedAt
            )
        } catch (_: ClassCastException) {
            clearSession()
            null
        }
    }

    private fun prepareSession(session: CompanionSession): PairingRecord {
        val address = session.baseUrl.trim().trimEnd('/')
        return PairingRecord(prefs, mapOf(
            KEY_BASE_URL to address,
            KEY_DEVICE_NAME to session.deviceName,
            KEY_SESSION_URL to address,
            KEY_DEVICE_ID to session.deviceId,
            KEY_SESSION_DEVICE_NAME to session.deviceName,
            KEY_KEY_ID to session.keyId,
            KEY_TRANSPORT to session.encryptedTransport,
            KEY_PAIRED_AT to session.pairedAtEpochSec,
            KEY_ENC_SESSION_KEY to encryptSessionKey(session.sessionKeyBytes)
        ))
    }

    override fun saveSession(session: CompanionSession) = prepareSession(session).save()

    override suspend fun replaceSession(session: CompanionSession, publish: () -> Boolean): Boolean =
        writes.replace({ prepareSession(session) }, ::forgetSession, publish)

    override fun clearSession() = writes.forget(::forgetSession)

    private fun forgetSession() {
        prefs.edit {
            remove(KEY_SESSION_URL)
            remove(KEY_DEVICE_ID)
            remove(KEY_SESSION_DEVICE_NAME)
            remove(KEY_KEY_ID)
            remove(KEY_TRANSPORT)
            remove(KEY_PAIRED_AT)
            remove(KEY_ENC_SESSION_KEY)
        }
        deleteSecretKey()
    }

    override suspend fun clearSessionForPrivacy() = writes.erase {
        clearCompanionSessionForPrivacy(
            revokeKey = {
                val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                if (keyStore.containsAlias(keyAlias)) keyStore.deleteEntry(keyAlias)
                check(!keyStore.containsAlias(keyAlias)) { "PC pairing encryption key still exists" }
            },
            clearPreferences = {
                prefs.edit().clear().commit()
            }
        )
    }

    private fun hasAnySessionData(): Boolean {
        return prefs.contains(KEY_SESSION_URL) ||
            prefs.contains(KEY_DEVICE_ID) ||
            prefs.contains(KEY_SESSION_DEVICE_NAME) ||
            prefs.contains(KEY_KEY_ID) ||
            prefs.contains(KEY_TRANSPORT) ||
            prefs.contains(KEY_PAIRED_AT) ||
            prefs.contains(KEY_ENC_SESSION_KEY)
    }

    private fun encryptSessionKey(sessionKeyBytes: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val encrypted = cipher.doFinal(sessionKeyBytes)
        val ivB64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val dataB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        return "$ivB64:$dataB64"
    }

    private class TransientKeystoreException(cause: Throwable) : Exception(cause)

    /**
     * Null when the saved key is definitively unusable (malformed, missing key, failed authentication,
     * permanently invalidated). Throws [TransientKeystoreException] for any other failure so the caller
     * does not destroy a pairing that may work on the next attempt.
     */
    private fun decryptSessionKey(packed: String): ByteArray? {
        return try {
            val parts = packed.split(':', limit = 2)
            if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) return null
            val secretKey = getExistingSecretKey() ?: return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val cipherText = Base64.decode(parts[1], Base64.NO_WRAP)
            if (iv.isEmpty() || cipherText.isEmpty()) return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(cipherText)
        } catch (_: IllegalArgumentException) {
            null // Malformed Base64
        } catch (_: javax.crypto.BadPaddingException) {
            null // Includes AEADBadTagException: tampered or encrypted under a different key
        } catch (_: android.security.keystore.KeyPermanentlyInvalidatedException) {
            null
        } catch (_: java.security.UnrecoverableKeyException) {
            null
        } catch (_: java.security.InvalidAlgorithmParameterException) {
            null // Bad IV
        } catch (e: Exception) {
            throw TransientKeystoreException(e)
        }
    }

    private fun getExistingSecretKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(keyAlias, null) as? SecretKey
    }

    private fun getOrCreateSecretKey(): SecretKey {
        getExistingSecretKey()?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun deleteSecretKey() {
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(keyAlias)) {
                keyStore.deleteEntry(keyAlias)
            }
        } catch (_: Exception) {
            // Best-effort keystore cleanup
        }
    }

    companion object {
        private val writes = PairingWrites()
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "hydrogen_companion_session_aes_key"
        private const val PREFS_NAME = "hydrogen_companion_session"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val SESSION_KEY_BYTES = 32

        private const val KEY_BASE_URL = "base_url"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_SESSION_URL = "session_base_url"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_SESSION_DEVICE_NAME = "session_device_name"
        private const val KEY_KEY_ID = "key_id"
        private const val KEY_TRANSPORT = "encrypted_transport"
        private const val KEY_PAIRED_AT = "paired_at_epoch_sec"
        private const val KEY_ENC_SESSION_KEY = "enc_session_key"
    }
}

