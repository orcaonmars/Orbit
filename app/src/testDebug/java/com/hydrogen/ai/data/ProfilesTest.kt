package com.hydrogen.ai.data

import android.content.Context
import android.content.res.Configuration
import com.hydrogen.ai.R
import com.hydrogen.ai.companion.AndroidKeystoreCompanionSessionStore
import com.hydrogen.ai.companion.CompanionSession
import com.hydrogen.ai.inOpenProfile
import com.hydrogen.ai.model.AppearancePrefs
import com.hydrogen.ai.model.PersonalProfile
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProfilesTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val base: Context get() = (app.baseContext as ProfileContext).baseContext
    private val openai = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = "https://api.openai.com", modelId = "fake")
    private fun at(id: String): Context = ProfileContext(base, id)

    @Before fun keystore() = FakeAndroidKeyStore.install()
    @After fun noKeystore() { FakeAndroidKeyStore.remove() }

    @Test fun theMainProfileUsesTheStorageOrbitAlwaysHad() {
        assertEquals(Profiles.MAIN, app.profile)
        assertEquals(base.filesDir, app.filesDir)
        assertEquals(base.cacheDir, app.cacheDir)
        app.getSharedPreferences("hydrogen_appearance", Context.MODE_PRIVATE).edit().putString("probe", "kept").commit()
        assertEquals("kept", base.getSharedPreferences("hydrogen_appearance", Context.MODE_PRIVATE).getString("probe", null))
        assertEquals("hydrogen_credential_aes_key", app.profileKeyAlias("hydrogen_credential_aes_key"))
    }

    @Test fun keysNeverMixBetweenProfiles() = runBlocking {
        val profiles = Profiles(app)
        val work = at(profiles.create("Work").id)
        val home = at(profiles.create("Home").id)
        val stores = listOf(app, work, home).map(::AndroidKeystoreCredentialStore)
        stores.forEachIndexed { index, store ->
            assertNull(store.getToken(openai))
            store.setToken(openai, "synthetic-key-$index")
            store.setBackupTokens(openai, listOf("synthetic-spare-$index"))
        }
        stores.forEachIndexed { index, store ->
            assertEquals("synthetic-key-$index", store.getToken(openai))
            assertEquals(listOf("synthetic-spare-$index"), store.getBackupTokens(openai))
        }
        assertEquals(3, FakeAndroidKeyStore.keys.size)

        // A record moved into another profile can't be read there.
        val name = "hydrogen_encrypted_credentials"
        val key = CredentialBinding.preferenceKey(CredentialBinding.forConfig(openai)!!)
        val stolen = app.getSharedPreferences(name, Context.MODE_PRIVATE).getString(key, null)
        home.getSharedPreferences(name, Context.MODE_PRIVATE).edit().putString(key, stolen).commit()
        assertNull(stores[2].getToken(openai))

        // Deleting all data in one profile leaves the keys of the others usable.
        stores[1].clearAllTokensForPrivacy()
        assertNull(AndroidKeystoreCredentialStore(work).getToken(openai))
        assertEquals("synthetic-key-0", AndroidKeystoreCredentialStore(app).getToken(openai))
    }

    @Test fun chatsSettingsAndThePairedPcStayInTheirProfile() = runBlocking {
        val work = at(Profiles(app).create("Work").id)
        FilePersonalStore(app.filesDir).save(PersonalProfile(name = "Robin"))
        AppearanceStore(app).save(AppearancePrefs(followUpQuestions = false))
        SharedPrefsRelayConfigStore(app).saveConfig(openai)
        AndroidKeystoreCompanionSessionStore(app).saveSession(
            CompanionSession("http://192.168.1.9:8765", "device", "PC", "key", ByteArray(32) { 7 }, "test", 1))
        File(app.filesDir, "hydrogen_chats").mkdirs()
        File(app.cacheDir, "documents").mkdirs()

        assertEquals(PersonalProfile(), FilePersonalStore(work.filesDir).load())
        assertEquals(AppearancePrefs(), AppearanceStore(work).load())
        assertNotEquals(openai.baseUrl, SharedPrefsRelayConfigStore(work).loadConfig().baseUrl)
        assertNull(AndroidKeystoreCompanionSessionStore(work).loadSession())
        assertFalse(File(work.filesDir, "hydrogen_chats").exists())
        assertFalse(File(work.cacheDir, "documents").exists())

        assertEquals("device", AndroidKeystoreCompanionSessionStore(app).loadSession()?.deviceId)
        assertEquals("Robin", FilePersonalStore(app.filesDir).load().name)
    }

    @Test fun theNextStartOpensTheChosenProfileAndThisOneStays() {
        val profiles = Profiles(app)
        val work = profiles.create("Work")
        profiles.choose(work.id)
        assertEquals(Profiles.MAIN, app.profile)
        assertEquals(Profiles.MAIN, base.inOpenProfile().profile)

        val next = Profiles.open(base)
        assertEquals(work.id, next.profile)
        assertTrue(next.filesDir.path.contains(work.id) && next.cacheDir.path.contains(work.id))
        // A language change makes a new context; it must not lead back to the main profile.
        assertEquals(next.filesDir, next.createConfigurationContext(Configuration()).filesDir)
        assertEquals(listOf("", "Work"), Profiles(next).list().map { it.name })
        Profiles(next).choose(Profiles.MAIN)
        assertEquals(Profiles.MAIN, Profiles.open(base).profile)
    }

    @Test fun aDamagedChoiceOpensTheMainProfile() {
        val choice = File(base.filesDir, "active-profile")
        for (text in listOf("", "../../elsewhere", "0123456789abcdef", "main\u0000")) {
            choice.writeText(text)
            assertEquals(Profiles.MAIN, Profiles.open(base).profile)
        }
    }

    @Test fun namesAreCheckedAndADamagedNameStaysListed() {
        val profiles = Profiles(app)
        val work = profiles.create("  My \n work ")
        assertEquals("My work", work.name)
        fun refuses(text: Int, block: () -> Unit) = assertEquals(text, assertThrows(ProfileProblem::class.java) { block() }.text)
        refuses(R.string.profile_problem_taken) { profiles.create("MY WORK") }
        refuses(R.string.profile_problem_name) { profiles.create(" ​ ") }
        refuses(R.string.profile_problem_name) { profiles.create("x".repeat(41)) }
        refuses(R.string.profile_problem_gone) { profiles.rename(Profiles.MAIN, "Other") }
        refuses(R.string.profile_problem_gone) { profiles.choose("../$work") }
        profiles.rename(work.id, "my work")
        assertEquals("my work", profiles.list().last().name)
        File(base.filesDir, "profiles/${work.id}/profile-name").delete()
        assertEquals(work.id.take(4), profiles.list().last().name)
        repeat(Profiles.MAX_PROFILES - 2) { profiles.create("p$it") }
        refuses(R.string.profile_problem_count) { profiles.create("one more") }
    }

    @Test fun deletingRemovesEverythingOfOneProfileOnly() {
        val profiles = Profiles(app)
        val work = profiles.create("Work")
        val home = profiles.create("Home")
        for (context in listOf(app, at(work.id), at(home.id))) {
            AndroidKeystoreCredentialStore(context).setToken(openai, "synthetic")
            AppearanceStore(context).save(AppearancePrefs(followUpQuestions = false))
            File(context.filesDir, "hydrogen_chats/a").apply { parentFile!!.mkdirs(); writeText("private") }
            File(context.cacheDir, "documents/a").apply { parentFile!!.mkdirs(); writeText("private") }
        }
        assertTrue(ProfileContext.savePreferences())
        profiles.delete(work.id)

        assertEquals(listOf("", "Home"), profiles.list().map { it.name })
        assertFalse(FakeAndroidKeyStore.keys.keys.any { work.id in it })
        assertFalse(base.dataDir.walkTopDown().any { work.id in it.name })
        assertEquals("synthetic", AndroidKeystoreCredentialStore(app).getToken(openai))
        assertEquals("synthetic", AndroidKeystoreCredentialStore(at(home.id)).getToken(openai))
        assertTrue(File(app.filesDir, "hydrogen_chats/a").exists() && File(at(home.id).filesDir, "hydrogen_chats/a").exists())
    }

    @Test fun theOpenAndTheMainProfileCannotBeDeletedAndAFailureKeepsItListed() {
        val work = Profiles(app).create("Work")
        val inside = Profiles(at(work.id))
        assertEquals(R.string.profile_problem_open, assertThrows(ProfileProblem::class.java) { inside.delete(work.id) }.text)
        assertEquals(R.string.profile_problem_gone, assertThrows(ProfileProblem::class.java) { inside.delete(Profiles.MAIN) }.text)
        assertThrows(IOException::class.java) { Profiles(app) { throw java.security.KeyStoreException() }.delete(work.id) }
        assertEquals(listOf("", "Work"), Profiles(app).list().map { it.name })
    }
}
