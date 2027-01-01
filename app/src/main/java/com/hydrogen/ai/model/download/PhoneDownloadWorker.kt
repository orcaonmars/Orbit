package com.hydrogen.ai.model.download

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.hydrogen.ai.R
import com.hydrogen.ai.data.profile
import com.hydrogen.ai.model.offline.PhoneModelFileUse
import com.hydrogen.ai.network.catalog.hubServices
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.RejectedExecutionException

/** A verified file is staged privately. Only the model registry can make it a picker choice. */
class PhoneDownloadWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
    private val directory get() = File(applicationContext.filesDir, "orbit_models")
    private val receipts get() = PhoneDownloadReceipts(directory)

    override fun doWork(): Result {
        if (isStopped) throw CancellationException()
        if (inputData.getString("profile") != applicationContext.profile) return failed(PhoneDownloadReason.PROFILE_CHANGED)
        val ref = try {
            ModelFileRef(inputData.getString("repo").orEmpty(), inputData.getString("revision").orEmpty(),
                inputData.getString("path").orEmpty(), inputData.getLong("size", 0), inputData.getString("sha256").orEmpty())
        } catch (_: IllegalArgumentException) { return failed(PhoneDownloadReason.METADATA) }
        val install = try {
            if (inputData.getBoolean("install", false)) selection(inputData, ref) else null
        } catch (_: IllegalArgumentException) { return failed(PhoneDownloadReason.METADATA) }
        synchronized(noticeLock) {
            if (isStopped) throw CancellationException()
            receipts.begin(ref.sha256, id, runAttemptCount)
            cancelNotice(applicationContext, id)
        }
        val wifi = inputData.getBoolean("wifi", preferWifi(install?.bytes ?: ref.size))
        var saved: () -> Long = { 0L }
        var before = 0L
        return try {
            val staging = install?.staging(applicationContext.filesDir) ?: directory
            saved = { savedBytes(staging, listOfNotNull(ref, install?.vision)) }
            before = saved()
            val connectivity = applicationContext.getSystemService(ConnectivityManager::class.java)
            val network = connectivity?.activeNetwork ?: return retry(ref, PhoneDownloadReason.WAITING_NETWORK)
            if (wifi && connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) {
                return retry(ref, PhoneDownloadReason.WAITING_WIFI)
            }
            try {
                setForegroundAsync(foreground(ref)).get(20, TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                return retry(ref, PhoneDownloadReason.RETRY_FOREGROUND)
            } catch (_: ExecutionException) {
                if (isStopped) throw CancellationException()
                return retry(ref, PhoneDownloadReason.RETRY_FOREGROUND)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: IllegalStateException) { return failed(PhoneDownloadReason.FOREGROUND) }
            catch (_: SecurityException) { return failed(PhoneDownloadReason.FOREGROUND) }
            // Binding to the checked network prevents a large transfer silently switching to mobile data.
            val transfer = VerifiedModelTransfer(staging, connect = { hubServices.connect(network, it) })
            fun active() {
                if (isStopped || Thread.currentThread().isInterrupted) throw CancellationException()
            }
            if (install == null) transfer.download(ref, ::active)
            else install.install(applicationContext.filesDir, id.toString(), transfer, ::active) {
                PhoneModelFileUse.clearReceipt(applicationContext, it)
            }
            if (isStopped) throw CancellationException()
            Result.success(Data.Builder().putString("sha256", ref.sha256).build())
        } catch (_: NotEnoughDisk) { failed(PhoneDownloadReason.STORAGE) }
        catch (_: InvalidTransfer) { failed(PhoneDownloadReason.VERIFICATION) }
        catch (_: IOException) { if (runAttemptCount < 4 || saved() > before) retry(ref, PhoneDownloadReason.RETRY_CONNECTION)
            else failed(PhoneDownloadReason.CONNECTION) }
        catch (_: SecurityException) { failed(PhoneDownloadReason.ACCESS) }
        catch (_: IllegalArgumentException) { failed(PhoneDownloadReason.ACCESS) }
        catch (e: InterruptedException) {
            synchronized(noticeLock) {
                if (!isStopped) postNotice(applicationContext, id, PhoneDownloadReason.UNKNOWN, safeName(ref.path))
            }
            Thread.currentThread().interrupt()
            throw CancellationException()
        } catch (e: CancellationException) {
            synchronized(noticeLock) {
                if (!isStopped) postNotice(applicationContext, id, PhoneDownloadReason.UNKNOWN, safeName(ref.path))
            }
            throw e
        } catch (_: RuntimeException) {
            failed(PhoneDownloadReason.UNKNOWN)
        }
    }

    private fun retry(ref: ModelFileRef, reason: PhoneDownloadReason): Result = synchronized(noticeLock) {
        if (isStopped) throw CancellationException()
        receipts.record(ref.sha256, id, runAttemptCount, reason)
        postNotice(applicationContext, id, reason, ref.path.substringAfterLast('/'))
        Result.retry()
    }

    override fun onStopped() {
        val digest = inputData.getString("sha256")?.takeIf { it.matches(Regex("[a-f0-9]{64}")) } ?: return
        if (inputData.getString("profile") != applicationContext.profile) return
        val osReason = if (Build.VERSION.SDK_INT >= 31) stopReason else WorkInfo.STOP_REASON_UNKNOWN
        // WorkManager may call this on its main thread. Use its configured worker pool for receipt I/O.
        try {
            WorkManager.getInstance(applicationContext).configuration.executor.execute {
                synchronized(noticeLock) {
                    val previous = receipts.reason(digest, id)
                    if (previous == PhoneDownloadReason.PAUSED) return@synchronized
                    val reason = PhoneDownloadStatus.interruption(osReason, previous)
                    // A newer attempt, or an explicit user cancellation, owns its notice.
                    if (receipts.record(digest, id, runAttemptCount, reason) || previous == null)
                        postNotice(applicationContext, id, reason, safeName(inputData.getString("path")))
                }
            }
        } catch (_: RejectedExecutionException) {
            // WorkManager still retains the state and reported OS stop reason.
        } catch (_: IllegalStateException) {
            // The process may be shutting down; the durable WorkInfo is authoritative on reopen.
        }
    }

    private fun foreground(ref: ModelFileRef): ForegroundInfo {
        val ctx = applicationContext
        val manager = ctx.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.model_transfer_channel),
            NotificationManager.IMPORTANCE_LOW))
        val notice = noticeBuilder(ctx).setContentTitle(ctx.getString(R.string.model_transfer_notice))
            .setContentText(ref.path.substringAfterLast('/')).setOnlyAlertOnce(true).setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE).build()
        val noticeId = (id.hashCode() and 0x3fffffff) + 1
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(noticeId, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else ForegroundInfo(noticeId, notice)
    }

    private fun failed(reason: PhoneDownloadReason): Result = synchronized(noticeLock) {
        if (isStopped) throw CancellationException()
        postNotice(applicationContext, id, reason, if (reason == PhoneDownloadReason.PROFILE_CHANGED) null
            else safeName(inputData.getString("path")))
        Result.failure(Data.Builder().putString("reason", reason.code).build())
    }

    companion object {
        private val noticeLock = Any()

        /** What is on the phone of these files so far. A finished one counts in full, so going on to the next is progress. */
        internal fun savedBytes(folder: File, files: List<ModelFileRef>) =
            files.sumOf { maxOf(File(folder, "${it.sha256}.part").length(), File(folder, "${it.sha256}.gguf").length()) }
        private const val CHANNEL = "orbit_private_model_downloads"
        internal const val WIFI_TAG = "orbit-model-wifi"
        private const val DIGEST_TAG = "orbit-model-digest:"
        private const val INSTALL_TAG = "orbit-model-install:"
        private const val PROFILE_TAG = "orbit-model-profile:"
        private fun noticeTag(id: UUID) = "orbit-model-download-status-$id"
        private fun noticeBuilder(context: Context) = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_orbit_glyph)
        private fun safeName(path: String?) = path?.substringAfterLast('/')
            ?.takeIf { it.matches(Regex("[A-Za-z0-9_][A-Za-z0-9._-]{0,127}")) && it.endsWith(".gguf", true) }

        private fun cancelNotice(context: Context, id: UUID) {
            try {
                context.getSystemService(NotificationManager::class.java)?.cancel(noticeTag(id), 1)
            } catch (_: RuntimeException) { /* Notification access is optional. */ }
        }

        /** The foreground service removes its own notice when work stops. Keep the reason separate. */
        @SuppressLint("MissingPermission")
        private fun postNotice(context: Context, id: UUID, reason: PhoneDownloadReason, name: String? = null) {
            try {
                val manager = context.getSystemService(NotificationManager::class.java) ?: return
                if (Build.VERSION.SDK_INT >= 33 &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
                if (!manager.areNotificationsEnabled()) return
                manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.model_transfer_channel),
                    NotificationManager.IMPORTANCE_LOW))
                if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return
                manager.notify(noticeTag(id), 1, noticeBuilder(context).setContentTitle(context.getString(R.string.model_transfer_channel))
                    .setContentText(context.getString(reason.message)).setSubText(name)
                    .setStyle(Notification.BigTextStyle().bigText(context.getString(reason.message)))
                    .setVisibility(Notification.VISIBILITY_PRIVATE).setOnlyAlertOnce(true).setOngoing(false).build())
            } catch (_: RuntimeException) {
                // Notification access is optional; even a platform notification error cannot change the transfer result.
            }
        }

        /** Resolve off the UI thread, even when notifications are denied or dismissed. */
        internal fun status(context: Context, info: WorkInfo): PhoneDownloadReason? {
            val ctx = context.applicationContext
            if (PROFILE_TAG + ctx.profile !in info.tags) return null
            val digest = info.tags.singleOrNull { it.startsWith(DIGEST_TAG) }?.removePrefix(DIGEST_TAG)
                ?.takeIf { it.matches(Regex("[a-f0-9]{64}")) } ?: return null
            val reason = PhoneDownloadReceipts(File(ctx.filesDir, "orbit_models")).reason(digest, info.id)
            val osReason = if (Build.VERSION.SDK_INT >= 31) info.stopReason else WorkInfo.STOP_REASON_UNKNOWN
            return PhoneDownloadStatus.reason(info, reason, osReason)
        }
        internal fun preferWifi(size: Long) = size > 500_000_000L
        internal fun request(ref: ModelFileRef, profile: String, wifiOnly: Boolean? = null,
                             install: ModelDownload? = null): OneTimeWorkRequest {
            val wifi = wifiOnly ?: preferWifi(install?.bytes ?: ref.size)
            val data = Data.Builder().putString("profile", profile).putString("repo", ref.repo)
                .putString("revision", ref.revision).putString("path", ref.path)
                .putLong("size", ref.size).putString("sha256", ref.sha256).putBoolean("wifi", wifi)
            if (install != null) {
                require(install.model == ref)
                data.putBoolean("install", true).putString("licence", install.licence)
                install.vision?.let {
                    data.putString("vision", it.path).putLong("visionSize", it.size).putString("visionDigest", it.sha256)
                }
            }
            return OneTimeWorkRequest.Builder(PhoneDownloadWorker::class.java).setInputData(data.build())
                .addTag(PROFILE_TAG + profile).addTag(DIGEST_TAG + ref.sha256)
                .apply {
                    if (wifi) addTag(WIFI_TAG)
                    if (install != null) addTag(tag(profile)).addTag(INSTALL_TAG + install.key)
                }
                .setConstraints(Constraints.Builder().setRequiredNetworkType(
                    if (wifi) NetworkType.UNMETERED else NetworkType.CONNECTED).build()).build()
        }

        internal fun selection(data: Data, ref: ModelFileRef) = ModelDownload(ref, data.getString("licence"),
            data.getString("vision")?.let {
                ModelFileRef(ref.repo, ref.revision, it, data.getLong("visionSize", 0), data.getString("visionDigest").orEmpty())
            })

        internal fun tag(profile: String) = "model-install-$profile"

        /** The marker lets a profile wipe invalidate pending transfers even across process restarts. */
        internal fun enqueue(context: Context, selection: ModelDownload): UUID {
            val ctx = context.applicationContext
            val manager = WorkManager.getInstance(ctx)
            val name = "${tag(ctx.profile)}-${selection.key}"
            val request = request(selection.model, ctx.profile, install = selection)
            selection.approve(ctx.filesDir, request.id.toString())
            val marker = File(selection.staging(ctx.filesDir), request.id.toString())
            manager.enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, request).result.get(20, TimeUnit.SECONDS)
            val current = manager.getWorkInfosForUniqueWork(name).get(20, TimeUnit.SECONDS)
            val id = current.firstOrNull { it.id == request.id }?.id
                ?: current.firstOrNull { !it.state.isFinished }?.id
            if (id != request.id) marker.delete()
            return id ?: throw IOException("Download unavailable")
        }

        /** Stop this reviewed transfer only. Leave verified bytes and partial files for Continue. */
        internal fun pause(context: Context, selection: ModelDownload, info: WorkInfo) {
            val ctx = context.applicationContext
            require(tag(ctx.profile) in info.tags && INSTALL_TAG + selection.key in info.tags)
            val marker = File(selection.staging(ctx.filesDir), info.id.toString())
            val manager = WorkManager.getInstance(ctx)
            synchronized(noticeLock) {
                if (!marker.isFile) return
                val receipts = PhoneDownloadReceipts(File(ctx.filesDir, "orbit_models"))
                receipts.paused(selection.model.sha256, info.id, info.runAttemptCount)
            }
            manager.cancelWorkById(info.id).result.get(20, TimeUnit.SECONDS)
            if (manager.getWorkInfoById(info.id).get(20, TimeUnit.SECONDS)?.state == WorkInfo.State.CANCELLED) {
                marker.delete()
                cancelNotice(ctx, info.id)
            }
        }

        /** Invoke off the UI thread after a person explicitly chooses Cancel. */
        internal fun cancel(context: Context, ref: ModelFileRef) {
            val profile = context.applicationContext.profile
            val manager = WorkManager.getInstance(context)
            val name = "model-file-$profile-${ref.sha256}"
            val active = manager.getWorkInfosForUniqueWork(name).get(20, TimeUnit.SECONDS).filterNot { it.state.isFinished }
            manager.cancelUniqueWork(name).result.get(20, TimeUnit.SECONDS)
            val ctx = context.applicationContext
            val folder = File(ctx.filesDir, "orbit_models")
            val receipts = PhoneDownloadReceipts(folder)
            try {
                for (prior in active) {
                    val current = manager.getWorkInfoById(prior.id).get(20, TimeUnit.SECONDS)
                    if (current?.state == WorkInfo.State.CANCELLED) synchronized(noticeLock) {
                        receipts.cancelled(ref.sha256, current.id, current.runAttemptCount)
                        postNotice(ctx, current.id, PhoneDownloadReason.USER_CANCELLED, ref.path.substringAfterLast('/'))
                    }
                }
            } finally {
                VerifiedModelTransfer(folder).discardPartial(ref)
            }
        }
        internal fun enqueue(context: Context, ref: ModelFileRef, wifiOnly: Boolean = preferWifi(ref.size)) {
            val profile = context.applicationContext.profile
            WorkManager.getInstance(context).enqueueUniqueWork("model-file-$profile-${ref.sha256}",
                ExistingWorkPolicy.KEEP, request(ref, profile, wifiOnly))
        }
    }
}
