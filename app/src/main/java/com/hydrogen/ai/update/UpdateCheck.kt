package com.hydrogen.ai.update

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.edit
import com.hydrogen.ai.BuildConfig
import com.hydrogen.ai.network.withCancellableConnection
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** [allowed] is null until the user answers. [available] is a newer version number, or null. */
data class UpdateState(val allowed: Boolean?, val available: String?)

/** Null where nothing may ask or check, such as previews and tests. */
val LocalUpdateCheck = staticCompositionLocalOf<UpdateCheck?> { null }

/**
 * Asks GitHub for the newest version number, only after the user said yes and at most once a day. It never downloads
 * or installs anything: a newer version becomes one notification and a row in Settings, and both open the release page.
 */
class UpdateCheck(
    private val prefs: SharedPreferences,
    private val installed: String = BuildConfig.VERSION_NAME,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newest: suspend () -> String? = { newestReleaseTag() },
    /** False when the notification could not be shown, so it is tried again later. */
    private val notify: (version: String) -> Boolean
) {
    constructor(context: Context) : this(
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
        notify = UpdateNotification(context.applicationContext)::show
    )

    private val _state = MutableStateFlow(
        UpdateState(
            allowed = if (prefs.contains(ALLOWED)) prefs.getBoolean(ALLOWED, false) else null,
            available = prefs.getString(NEWEST, null)?.takeIf { isNewerVersion(it, installed) }
        )
    )
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** Counts how often Pagoda was opened, and only as far as the question needs. */
    fun opened() {
        val opens = prefs.getInt(OPENS, 0)
        if (opens < OPENS_BEFORE_ASKING) prefs.edit { putInt(OPENS, opens + 1) }
    }

    /** Nobody is asked while they are still finding out what Pagoda is. */
    fun mayAsk(repliesDone: Int): Boolean =
        _state.value.allowed == null && repliesDone >= REPLIES_BEFORE_ASKING && prefs.getInt(OPENS, 0) >= OPENS_BEFORE_ASKING

    /** True once, when there is a first new version to tell about and Android has not been asked for notifications yet. */
    fun takePermissionRequest(): Boolean {
        val (allowed, version) = _state.value
        if (allowed != true || version == null || prefs.getBoolean(ASKED_PERMISSION, false)) return false
        prefs.edit { putBoolean(ASKED_PERMISSION, true) }
        return true
    }

    fun allow(allowed: Boolean) {
        prefs.edit { putBoolean(ALLOWED, allowed) }
        _state.update { it.copy(allowed = allowed) }
    }

    /** Safe to call whenever Pagoda opens. A failed request also uses up the day. */
    suspend fun checkIfDue() {
        if (_state.value.allowed != true) return
        val now = clock()
        val last = prefs.getLong(CHECKED_AT, 0)
        // A clock set back must not stop the checks for good.
        if (now - last >= DAY_MS || last > now) {
            prefs.edit { putLong(CHECKED_AT, now) }
            val version = try {
                newest()?.let(::releaseVersion)
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (_: Exception) {
                null
            }
            if (version != null) {
                prefs.edit { putString(NEWEST, version) }
                _state.update { it.copy(available = version.takeIf { isNewerVersion(it, installed) }) }
            }
        }
        announce()
    }

    /** One notification for each new version. */
    fun announce() {
        val (allowed, version) = _state.value
        if (allowed != true || version == null || prefs.getString(ANNOUNCED, null) == version) return
        if (notify(version)) prefs.edit { putString(ANNOUNCED, version) }
    }

    companion object {
        const val PREFS = "orbit_updates"
        const val ALLOWED = "allowed"
        const val REPLIES_BEFORE_ASKING = 3
        const val OPENS_BEFORE_ASKING = 2
        const val RELEASE_PAGE = "https://github.com/orcaonmars/Orbit/releases/latest"
        private const val OPENS = "opens"
        private const val ASKED_PERMISSION = "asked_permission"
        private const val CHECKED_AT = "checked_at"
        private const val NEWEST = "newest"
        private const val ANNOUNCED = "announced"
        private const val DAY_MS = 24 * 60 * 60 * 1000L
    }
}

private val plainVersion = Regex("v?(\\d{1,6}(?:\\.\\d{1,6}){1,3})")
private val versionStart = Regex("\\d{1,6}(?:\\.\\d{1,6}){1,3}")

/** "v1.2.0" becomes "1.2.0". Anything else, such as an alpha tag, is not a version to offer. */
internal fun releaseVersion(tag: String): String? = plainVersion.matchEntire(tag.trim())?.groupValues?.get(1)

internal fun isNewerVersion(candidate: String, installed: String): Boolean {
    fun parts(version: String) = versionStart.matchAt(version, 0)?.value?.split('.')?.map(String::toInt)
    val new = parts(candidate) ?: return false
    val old = parts(installed) ?: return false
    for (index in 0 until maxOf(new.size, old.size)) {
        val difference = new.getOrElse(index) { 0 } - old.getOrElse(index) { 0 }
        if (difference != 0) return difference > 0
    }
    return false
}

private const val NEWEST_RELEASE = "https://api.github.com/repos/orcaonmars/Orbit/releases/latest"
private const val MAX_REPLY_BYTES = 1024 * 1024

/** The request names the app and nothing else: Android's own User-Agent would add the phone model. */
internal suspend fun newestReleaseTag(address: String = NEWEST_RELEASE): String? = withContext(Dispatchers.IO) {
    val connection = URL(address).openConnection() as HttpURLConnection
    try {
        withCancellableConnection(connection) {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "Pagoda")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withCancellableConnection null
            val reply = connection.inputStream.use { input ->
                val bytes = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (bytes.size() + count > MAX_REPLY_BYTES) throw IOException("The reply is too large")
                    bytes.write(buffer, 0, count)
                }
                bytes.toString("UTF-8")
            }
            val release = JSONObject(reply)
            if (release.optBoolean("draft") || release.optBoolean("prerelease")) null
            else release.optString("tag_name").ifBlank { null }
        }
    } finally {
        connection.disconnect()
    }
}
