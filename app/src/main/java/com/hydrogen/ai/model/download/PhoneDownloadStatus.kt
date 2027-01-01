package com.hydrogen.ai.model.download

import androidx.work.WorkInfo
import com.hydrogen.ai.R
import com.hydrogen.ai.data.SafeFileReplace
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.util.UUID

/** Stable reason codes are saved, never exception text or a translated string. */
internal enum class PhoneDownloadReason(val code: String, val message: Int) {
    QUEUED("queued", R.string.model_transfer_queued),
    WAITING_WIFI("wifi", R.string.model_transfer_waiting_wifi),
    WAITING_NETWORK("waiting_network", R.string.model_transfer_waiting_network),
    RUNNING("running", R.string.model_transfer_notice),
    VERIFIED("verified", R.string.model_transfer_verified),
    RETRY_CONNECTION("retry_connection", R.string.model_transfer_retry_connection),
    RETRY_FOREGROUND("retry_foreground", R.string.model_transfer_retry_foreground),
    RETRY_UNKNOWN("retry_unknown", R.string.model_transfer_retry_unknown),
    PROFILE_CHANGED("profile_changed", R.string.model_transfer_profile_changed),
    METADATA("metadata", R.string.model_transfer_metadata),
    STORAGE("storage", R.string.model_transfer_storage),
    VERIFICATION("verification", R.string.model_transfer_verification),
    CONNECTION("network", R.string.model_transfer_connection),
    FOREGROUND("foreground", R.string.model_transfer_foreground),
    ACCESS("access", R.string.model_transfer_access),
    PAUSED("paused", R.string.hub_browser_paused),
    USER_CANCELLED("user_cancelled", R.string.model_transfer_user_cancelled),
    APP_CANCELLED("app_cancelled", R.string.model_transfer_app_cancelled),
    SYSTEM_NETWORK("system_network", R.string.model_transfer_system_network),
    SYSTEM_STORAGE("system_storage", R.string.model_transfer_system_storage),
    SYSTEM_LIMIT("system_limit", R.string.model_transfer_system_limit),
    SYSTEM_STOP("system_stop", R.string.model_transfer_system_stop),
    UNKNOWN("unknown", R.string.model_transfer_unknown);

    companion object {
        fun read(code: String?) = entries.firstOrNull { it.code == code }
    }
}

private val retryReasons = setOf(PhoneDownloadReason.WAITING_WIFI, PhoneDownloadReason.WAITING_NETWORK,
    PhoneDownloadReason.RETRY_CONNECTION, PhoneDownloadReason.RETRY_FOREGROUND, PhoneDownloadReason.RETRY_UNKNOWN)
private val systemReasons = setOf(PhoneDownloadReason.SYSTEM_NETWORK, PhoneDownloadReason.SYSTEM_STORAGE,
    PhoneDownloadReason.SYSTEM_LIMIT, PhoneDownloadReason.SYSTEM_STOP)

internal object PhoneDownloadStatus {
    private val failureReasons = setOf(PhoneDownloadReason.PROFILE_CHANGED, PhoneDownloadReason.METADATA,
        PhoneDownloadReason.STORAGE, PhoneDownloadReason.VERIFICATION, PhoneDownloadReason.CONNECTION,
        PhoneDownloadReason.FOREGROUND, PhoneDownloadReason.ACCESS, PhoneDownloadReason.UNKNOWN)

    /** A WorkInfo snapshot is authoritative; receipts only supplement reasons WorkManager discards on retry/cancel. */
    fun reason(info: WorkInfo, remembered: PhoneDownloadReason?, osStopReason: Int): PhoneDownloadReason = when (info.state) {
        WorkInfo.State.SUCCEEDED -> PhoneDownloadReason.VERIFIED
        WorkInfo.State.RUNNING -> PhoneDownloadReason.RUNNING
        WorkInfo.State.FAILED -> PhoneDownloadReason.read(info.outputData.getString("reason"))
            ?.takeIf { it in failureReasons } ?: PhoneDownloadReason.UNKNOWN
        WorkInfo.State.CANCELLED -> if (remembered == PhoneDownloadReason.USER_CANCELLED || remembered == PhoneDownloadReason.PAUSED)
            remembered else stopped(osStopReason)
            ?: remembered?.takeIf { it in systemReasons || it == PhoneDownloadReason.APP_CANCELLED }
            ?: PhoneDownloadReason.UNKNOWN
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> stopped(osStopReason)
            ?: remembered?.takeIf { it in retryReasons || it in systemReasons }
            ?: if (info.runAttemptCount > 0) PhoneDownloadReason.RETRY_UNKNOWN
            else if (PhoneDownloadWorker.WIFI_TAG in info.tags) PhoneDownloadReason.WAITING_WIFI
            else PhoneDownloadReason.QUEUED
    }

    fun interruption(stopReason: Int, remembered: PhoneDownloadReason?): PhoneDownloadReason =
        stopped(stopReason) ?: remembered?.takeIf { it in retryReasons || it in systemReasons }
            ?: PhoneDownloadReason.UNKNOWN

    /** Never infer a more specific cause than Android actually reports. */
    fun stopped(stopReason: Int): PhoneDownloadReason? = when (stopReason) {
        WorkInfo.STOP_REASON_NOT_STOPPED, WorkInfo.STOP_REASON_UNKNOWN -> null
        WorkInfo.STOP_REASON_CANCELLED_BY_APP -> PhoneDownloadReason.APP_CANCELLED
        WorkInfo.STOP_REASON_CONSTRAINT_CONNECTIVITY -> PhoneDownloadReason.SYSTEM_NETWORK
        WorkInfo.STOP_REASON_CONSTRAINT_STORAGE_NOT_LOW -> PhoneDownloadReason.SYSTEM_STORAGE
        WorkInfo.STOP_REASON_QUOTA, WorkInfo.STOP_REASON_TIMEOUT, WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT ->
            PhoneDownloadReason.SYSTEM_LIMIT
        else -> PhoneDownloadReason.SYSTEM_STOP
    }
}

/** Small advisory receipts keyed to exact work IDs, stored with the profile's model files. */
internal class PhoneDownloadReceipts(private val directory: File) {
    private data class Entry(val work: UUID, val attempt: Int, val reason: PhoneDownloadReason)
    private fun file(digest: String, work: UUID): File {
        require(digest.matches(Regex("[a-f0-9]{64}")))
        return File(directory, "$digest.$work.download-status")
    }

    private fun read(file: File): Entry? = try {
        if (Files.isSymbolicLink(directory.toPath()) || !Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) ||
            file.length() !in 1..128) null
        else file.readText().split('|').takeIf { it.size == 3 }?.let {
            Entry(UUID.fromString(it[0]), it[1].toInt().also { n -> require(n >= 0) },
                PhoneDownloadReason.read(it[2]) ?: return null)
        }
    } catch (_: IllegalArgumentException) { null }
    catch (_: IOException) { null }
    catch (_: SecurityException) { null }

    fun reason(digest: String, work: UUID): PhoneDownloadReason? = synchronized(lock) {
        read(file(digest, work))?.takeIf { it.work == work }?.reason
    }

    /** A new actual attempt owns the advisory record. Old callbacks must not change it afterward. */
    fun begin(digest: String, work: UUID, attempt: Int) =
        save(digest, work, attempt, PhoneDownloadReason.RUNNING, allowNew = true)

    // A queued download can be cancelled before its worker has written any receipt.
    fun cancelled(digest: String, work: UUID, attempt: Int) =
        save(digest, work, attempt, PhoneDownloadReason.USER_CANCELLED, allowNew = true)

    fun paused(digest: String, work: UUID, attempt: Int) =
        save(digest, work, attempt, PhoneDownloadReason.PAUSED, allowNew = true)

    fun record(digest: String, work: UUID, attempt: Int, reason: PhoneDownloadReason) =
        save(digest, work, attempt, reason, allowNew = false)

    private fun save(digest: String, work: UUID, attempt: Int, reason: PhoneDownloadReason, allowNew: Boolean): Boolean =
        synchronized(lock) {
            val entry = file(digest, work)
            if (Files.isSymbolicLink(directory.toPath()) || Files.isSymbolicLink(entry.toPath())) return false
            val previous = read(entry)
            // A late callback cannot recreate a receipt erased with local model data.
            if (previous == null && !allowNew) return false
            if (previous != null) {
                if (previous.work != work) return false
                if (previous.attempt > attempt || previous.reason == PhoneDownloadReason.USER_CANCELLED ||
                    previous.reason == PhoneDownloadReason.PAUSED) return false
            }
            try {
                SafeFileReplace.writeText(entry, "$work|$attempt|${reason.code}")
                true
            } catch (_: IOException) { false }
            catch (_: SecurityException) { false }
        }

    companion object { private val lock = Any() }
}
