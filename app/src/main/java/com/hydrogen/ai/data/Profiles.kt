package com.hydrogen.ai.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.res.Configuration
import com.hydrogen.ai.R
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.security.KeyStore
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

private val profileId = Regex("[a-f0-9]{16}")
private fun folderOf(root: File, id: String) = File(root, "profiles/$id")

/**
 * The storage of one profile. Everything that asks this context for its files, cache or preferences gets the profile's
 * own, so no store needs to know about profiles. The main profile is the storage Orbit always used.
 */
class ProfileContext(base: Context, val profile: String) : ContextWrapper(base) {
    private val main get() = profile == Profiles.MAIN

    override fun getFilesDir(): File = own(super.getFilesDir())
    override fun getCacheDir(): File = own(super.getCacheDir())
    private fun own(root: File) = if (main) root else folderOf(root, profile).apply { mkdirs() }

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        ownName(name).let { own -> super.getSharedPreferences(own, mode).also { opened[own] = it } }

    override fun deleteSharedPreferences(name: String): Boolean = super.deleteSharedPreferences(ownName(name))
    private fun ownName(name: String) = if (main) name else prefix(profile) + name

    /** Android makes a plain context here. Without this, a language change could lead back to the main profile. */
    override fun createConfigurationContext(overrideConfiguration: Configuration): Context =
        ProfileContext(super.createConfigurationContext(overrideConfiguration), profile)

    internal companion object {
        private val opened = ConcurrentHashMap<String, SharedPreferences>()
        fun prefix(id: String) = "profile-$id-"

        /** Settings are written in the background. An empty commit waits until this file's earlier changes are saved. */
        @SuppressLint("ApplySharedPref", "UseKtx")
        fun savePreferences(): Boolean = opened.values.map { it.edit().commit() }.all { it }
    }
}

private tailrec fun Context.profileContext(): ProfileContext? = when (this) {
    is ProfileContext -> this
    is ContextWrapper -> baseContext?.profileContext()
    else -> null
}

/** The profile this context stores into. */
val Context.profile: String get() = profileContext()?.profile ?: Profiles.MAIN

/** Each profile encrypts with keys of its own, so removing one profile's key never locks another. */
internal fun Context.profileKeyAlias(alias: String): String = profile.let { if (it == Profiles.MAIN) alias else "$alias@$it" }

data class Profile(val id: String, val name: String)

/** A refusal with a sentence for the person. */
class ProfileProblem(val text: Int) : IOException()

/**
 * Separate sets of keys, chats and settings on one phone. One run of Orbit opens one profile, so switching restarts
 * the app and nothing of the old profile stays in memory. All calls read or write files.
 */
class Profiles(context: Context, private val deleteKeys: (String) -> Unit = ::deleteKeystoreKeys) {
    // The names and the choice are kept outside every profile.
    private val base: Context = context.profileContext()?.baseContext ?: context
    val current: String = context.profile
    private val choice get() = File(base.filesDir, "active-profile")

    private fun folder(id: String) = folderOf(base.filesDir, id)
    /** A link could lead the keys and chats of one profile into another folder, so only a real folder counts. */
    private fun exists(id: String) = profileId.matches(id) && Files.isDirectory(folder(id).toPath(), NOFOLLOW_LINKS)

    /** The profile this start should open. */
    fun chosen(): String = runCatching { choice.readText().trim() }.getOrNull()?.takeIf(::exists) ?: MAIN

    /** The main profile comes first and has no name of its own. */
    fun list(): List<Profile> = listOf(Profile(MAIN, "")) + File(base.filesDir, "profiles").list().orEmpty().filter(::exists).map { id ->
        // A damaged name must not hide the chats behind it.
        val name = runCatching { File(folder(id), NAME).readText().trim().take(MAX_NAME) }.getOrDefault("")
        Profile(id, name.ifEmpty { id.take(4) })
    }.sortedBy { it.name.lowercase() }

    fun create(input: String): Profile {
        val profiles = list()
        if (profiles.size >= MAX_PROFILES) throw ProfileProblem(R.string.profile_problem_count)
        val id = ByteArray(8).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        return Profile(id, checkedName(input, profiles)).also { SafeFileReplace.writeText(File(folder(id), NAME), it.name) }
    }

    fun rename(id: String, input: String) {
        if (!exists(id)) throw ProfileProblem(R.string.profile_problem_gone)
        SafeFileReplace.writeText(File(folder(id), NAME), checkedName(input, list().filter { it.id != id }))
    }

    /** The profile the next start opens. */
    fun choose(id: String) {
        if (id != MAIN && !exists(id)) throw ProfileProblem(R.string.profile_problem_gone)
        if (id != current) {
            val previous = if (current == MAIN) base.filesDir else folder(current)
            com.hydrogen.ai.lecture.LectureRecording.cancelFor(previous)
            com.hydrogen.ai.lecture.LectureWork.cancelFor(previous)
        }
        SafeFileReplace.writeText(choice, id)
    }

    /** Never the main profile, which holds the others, and never the open one. The keys go first. */
    fun delete(id: String) {
        if (!exists(id)) throw ProfileProblem(R.string.profile_problem_gone)
        if (id == current) throw ProfileProblem(R.string.profile_problem_open)
        val attempts = DeletionAttempts()
        attempts.run {
            try { deleteKeys("@$id") } catch (error: java.security.GeneralSecurityException) { throw IOException(error) }
        }
        attempts.run {
            File(base.dataDir, "shared_prefs").list().orEmpty().filter { it.startsWith(ProfileContext.prefix(id)) }
                .map { it.substringBefore(".xml") }.distinct()
                .forEach { if (!base.deleteSharedPreferences(it)) throw IOException("Could not delete settings") }
        }
        attempts.run { LocalDataCleanup.deleteTree(folderOf(base.cacheDir, id)) }
        attempts.run { com.hydrogen.ai.lecture.LectureStore.wipe(folder(id)) }
        // The folder keeps the profile in the list, so it stays until everything else is gone.
        attempts.finish()
        LocalDataCleanup.deleteTree(folder(id))
    }

    private fun checkedName(input: String, others: List<Profile>): String {
        val name = input.replace(Regex("[\\p{Cc}\\p{Cf}\\s]+"), " ").trim()
        if (name.isEmpty() || name.length > MAX_NAME) throw ProfileProblem(R.string.profile_problem_name)
        if (others.any { it.name.equals(name, ignoreCase = true) }) throw ProfileProblem(R.string.profile_problem_taken)
        return name
    }

    companion object {
        const val MAIN = "main"
        const val MAX_NAME = 40
        const val MAX_PROFILES = 10
        private const val NAME = "profile-name"

        /** For the application, before anything reads its storage. */
        fun open(base: Context): Context = ProfileContext(base, Profiles(base).chosen())
    }
}

private fun deleteKeystoreKeys(suffix: String) {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    store.aliases().toList().filter { it.endsWith(suffix) }.forEach(store::deleteEntry)
}
