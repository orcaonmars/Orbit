package com.hydrogen.ai

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.os.Bundle
import com.hydrogen.ai.data.AndroidKeystoreCredentialStore
import com.hydrogen.ai.data.CredentialBinding
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig

/**
 * Runs only on the separate, disposable OrbitSprint_API35 emulator.
 * This is a framework instrumentation (not a production receiver or debug backdoor).
 * Never run on a phone/profile containing real saved credentials.
 */
class CredentialStoreInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        super.onStart()
        val report = Bundle()
        var checks = 0
        val context = targetContext
        val prefs = context.getSharedPreferences("hydrogen_encrypted_credentials", Context.MODE_PRIVATE)
        val openai = RelayConfig(
            route = ProviderRoute.GEMINI_HYDROGEN_RELAY,
            baseUrl = "https://api.openai.com",
            modelId = "fake-model"
        )
        val router = openai.copy(baseUrl = "https://openrouter.ai/api", modelId = "another-fake-model")
        val third = openai.copy(baseUrl = "https://api.groq.com/openai")
        val google = openai.copy(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, baseUrl = "")
        val local = openai.copy(baseUrl = "http://127.0.0.1:1234")
        val tokenA = "synthetic-A-not-an-actual-key"
        val tokenB = "synthetic-B-not-an-actual-key"
        val store = AndroidKeystoreCredentialStore(context)
        try {
            // Scoped storage and Keystore restoration with a new object instance.
            store.setToken(openai, tokenA)
            store.setToken(router, tokenB)
            check(store.getToken(openai) == tokenA); checks++
            check(store.getToken(router) == tokenB); checks++
            check(store.getToken(third) == null); checks++
            val fresh = AndroidKeystoreCredentialStore(context)
            check(fresh.getToken(openai.copy(modelId = "model-switch")) == tokenA); checks++
            check(fresh.getToken(router) == tokenB); checks++
            val aKey = CredentialBinding.preferenceKey(CredentialBinding.forConfig(openai)!!)
            val bKey = CredentialBinding.preferenceKey(CredentialBinding.forConfig(router)!!)
            val encryptedA = prefs.getString(aKey, null)
            val encryptedB = prefs.getString(bKey, null)
            check(!encryptedA.isNullOrBlank() && !encryptedB.isNullOrBlank()); checks++
            check(!encryptedA.contains(tokenA) && !encryptedB.contains(tokenB)); checks++

            // Copying an encrypted record across providers fails GCM AAD authentication.
            check(prefs.edit().putString(bKey, encryptedA).commit()); checks++
            check(fresh.getToken(router) == null); checks++
            check(prefs.edit().putString(bKey, encryptedB).commit()); checks++
            check(fresh.getToken(router) == tokenB); checks++

            // Ambiguous legacy route keys cannot be picked up by an unrelated provider.
            store.setToken(ProviderRoute.GEMINI_HYDROGEN_RELAY, "synthetic-legacy-ambiguous")
            check(fresh.getToken(third) == null); checks++
            store.setToken(ProviderRoute.GEMINI_HYDROGEN_RELAY, null)

            // Google's legacy slot can migrate because its origin is fixed in RelayConfig.
            store.setToken(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, "synthetic-google")
            check(fresh.getToken(google) == "synthetic-google"); checks++
            check(fresh.getToken(google) == "synthetic-google"); checks++
            check(store.getToken(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT) == null); checks++
            store.setToken(google, null)

            // Delete only one service, leave another untouched.
            store.setToken(openai, null)
            check(fresh.getToken(openai) == null); checks++
            check(fresh.getToken(router) == tokenB); checks++
            store.setToken(router, null)
            check(fresh.getToken(router) == null); checks++
            check(fresh.getToken(local) == null); checks++
            // Delete All must erase the shared key, not just the stored ciphertext.
            store.setToken(openai, tokenA)
            store.setToken(router, tokenB)
            store.setBackupTokens(openai, listOf("synthetic-backup"))
            store.setToken(ProviderRoute.GEMINI_HYDROGEN_RELAY, "synthetic-legacy")
            val alias = "hydrogen_credential_aes_key"
            fun hasAlias(): Boolean = java.security.KeyStore.getInstance("AndroidKeyStore").run {
                load(null)
                containsAlias(alias)
            }
            check(hasAlias()); checks++
            val oldCiphertext = prefs.getString(aKey, null) ?: error("missing synthetic record")
            val oldCiphertexts = prefs.all.toMap()
            store.setToken(router, null)
            check(hasAlias() && fresh.getToken(openai) == tokenA); checks++
            kotlinx.coroutines.runBlocking { store.clearAllTokensForPrivacy() }
            check(prefs.all.isEmpty()); checks++
            check(!hasAlias()); checks++
            val afterWipe = AndroidKeystoreCredentialStore(context)
            check(afterWipe.getToken(openai) == null && afterWipe.getBackupTokens(openai).isEmpty()); checks++
            // Simulate stale encrypted storage. A read must not create a replacement key.
            check(prefs.edit().apply {
                oldCiphertexts.forEach { (key, value) -> if (value is String) putString(key, value) }
            }.commit()); checks++
            check(afterWipe.getToken(openai) == null && !hasAlias()); checks++
            check(afterWipe.getBackupTokens(openai).isEmpty() && !hasAlias()); checks++
            check(afterWipe.getToken(ProviderRoute.GEMINI_HYDROGEN_RELAY) == null && !hasAlias()); checks++
            afterWipe.setToken(openai, tokenB)
            check(hasAlias() && afterWipe.getToken(openai) == tokenB); checks++
            // The replacement key cannot decrypt data under the erased key.
            val newCiphertext = prefs.getString(aKey, null) ?: error("missing new synthetic record")
            check(prefs.edit().putString(aKey, oldCiphertext).commit()); checks++
            check(afterWipe.getToken(openai) == null); checks++
            check(prefs.edit().putString(aKey, newCiphertext).commit()); checks++
            check(afterWipe.getToken(openai) == tokenB); checks++
            kotlinx.coroutines.runBlocking { afterWipe.clearAllTokensForPrivacy() }
            check(prefs.all.isEmpty() && !hasAlias()); checks++

            // Privacy deletion forgets PC settings; ordinary unpair intentionally keeps them.
            val pcStore = com.hydrogen.ai.companion.AndroidKeystoreCompanionSessionStore(context)
            val pcConfig = com.hydrogen.ai.companion.CompanionConfig("http://127.0.0.1:18997", "Synthetic phone")
            val pcSession = com.hydrogen.ai.companion.CompanionSession(
                baseUrl = pcConfig.baseUrl, deviceId = "synthetic-device", deviceName = pcConfig.deviceName,
                keyId = "synthetic-key-id", sessionKeyBytes = ByteArray(32) { 7 },
                encryptedTransport = "x25519-hkdf-aes256gcm", pairedAtEpochSec = 1L
            )
            pcStore.saveConfig(pcConfig)
            pcStore.saveSession(pcSession)
            pcStore.clearSession()
            check(pcStore.loadConfig() == pcConfig && pcStore.loadSession() == null); checks++
            pcStore.saveSession(pcSession)
            kotlinx.coroutines.runBlocking { pcStore.clearSessionForPrivacy() }
            val pcPrefs = context.getSharedPreferences("hydrogen_companion_session", Context.MODE_PRIVATE)
            check(pcPrefs.all.isEmpty()); checks++
            check(pcStore.loadConfig() == com.hydrogen.ai.companion.CompanionConfig()); checks++
            check(pcStore.loadSession() == null); checks++
            check(java.security.KeyStore.getInstance("AndroidKeyStore").run {
                load(null)
                !containsAlias("hydrogen_companion_session_aes_key")
            }); checks++
            // Pairing privacy deletion is independent of the API-key store and must revoke its own key.
            // This synthetic session is never paired with or sent to any server.
            val pairing = com.hydrogen.ai.companion.AndroidKeystoreCompanionSessionStore(context)
            val pairingPrefs = context.getSharedPreferences("hydrogen_companion_session", Context.MODE_PRIVATE)
            fun hasPairingAlias(): Boolean = java.security.KeyStore.getInstance("AndroidKeyStore").run {
                load(null)
                containsAlias("hydrogen_companion_session_aes_key")
            }
            val syntheticSession = com.hydrogen.ai.companion.CompanionSession(
                baseUrl = "http://127.0.0.1:18989",
                deviceId = "synthetic-privacy-device",
                deviceName = "Synthetic privacy test",
                keyId = "synthetic-privacy-key",
                sessionKeyBytes = ByteArray(32) { 7 },
                encryptedTransport = com.hydrogen.ai.companion.CompanionDefaults.ENCRYPTED_TRANSPORT_ID,
                pairedAtEpochSec = 1L
            )
            pairing.saveSession(syntheticSession)
            check(hasPairingAlias()); checks++
            check(pairing.loadSession() == syntheticSession); checks++
            val oldPairingData = pairingPrefs.all.toMap()
            kotlinx.coroutines.runBlocking { pairing.clearSessionForPrivacy() }
            check(!hasPairingAlias()); checks++
            check(!pairingPrefs.contains("enc_session_key")); checks++
            val freshPairing = com.hydrogen.ai.companion.AndroidKeystoreCompanionSessionStore(context)
            check(freshPairing.loadSession() == null && !hasPairingAlias()); checks++
            check(pairingPrefs.edit().apply {
                oldPairingData.forEach { (key, value) -> when (value) {
                    is String -> putString(key, value)
                    is Long -> putLong(key, value)
                } }
            }.commit()); checks++
            check(freshPairing.loadSession() == null && !hasPairingAlias()); checks++
            freshPairing.saveSession(syntheticSession.copy(sessionKeyBytes = ByteArray(32) { 9 }))
            check(hasPairingAlias()); checks++
            check(freshPairing.loadSession()?.sessionKeyBytes?.contentEquals(ByteArray(32) { 9 }) == true); checks++
            check(pairingPrefs.edit().apply {
                oldPairingData.forEach { (key, value) -> when (value) {
                    is String -> putString(key, value)
                    is Long -> putLong(key, value)
                } }
            }.commit()); checks++
            check(freshPairing.loadSession() == null); checks++
            freshPairing.saveSession(syntheticSession.copy(sessionKeyBytes = ByteArray(32) { 11 }))
            check(hasPairingAlias()); checks++
            kotlinx.coroutines.runBlocking { freshPairing.clearSessionForPrivacy() }
            check(!hasPairingAlias() && freshPairing.loadSession() == null); checks++

            report.putString("stream", "ORBIT_CREDENTIAL_INSTRUMENTATION_PASS: $checks checks; no real keys.")
            finish(Activity.RESULT_OK, report)
        } catch (t: Throwable) {
            // Never print token values or ciphertext, including on failure.
            report.putString("stream", "ORBIT_CREDENTIAL_INSTRUMENTATION_FAIL after $checks: " +
                t.javaClass.simpleName)
            finish(Activity.RESULT_CANCELED, report)
        }
    }
}
