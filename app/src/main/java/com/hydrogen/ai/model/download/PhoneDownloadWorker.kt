package com.hydrogen.ai.model.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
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
import java.util.concurrent.TimeUnit

/** A verified file is staged privately. Only the model registry can make it a picker choice. */
class PhoneDownloadWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
    override fun doWork(): Result {
        if (inputData.getString("profile") != applicationContext.profile) return failed("profile_changed")
        val ref = try {
            ModelFileRef(inputData.getString("repo").orEmpty(), inputData.getString("revision").orEmpty(),
                inputData.getString("path").orEmpty(), inputData.getLong("size", 0), inputData.getString("sha256").orEmpty())
        } catch (_: IllegalArgumentException) { return failed("metadata") }
        val install = try {
            if (inputData.getBoolean("install", false)) selection(inputData, ref) else null
        } catch (_: IllegalArgumentException) { return failed("metadata") }
        val wifi = inputData.getBoolean("wifi", preferWifi(install?.bytes ?: ref.size))
        val connectivity = applicationContext.getSystemService(ConnectivityManager::class.java)
        val network = connectivity?.activeNetwork ?: return Result.retry()
        if (wifi && connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) {
            return Result.retry()
        }
        return try {
            val directory = install?.staging(applicationContext.filesDir) ?: File(applicationContext.filesDir, "orbit_models")
            setForegroundAsync(foreground(ref)).get(20, TimeUnit.SECONDS)
            // Binding to the checked network prevents a large transfer silently switching to mobile data.
            val transfer = VerifiedModelTransfer(directory, connect = { hubServices.connect(network, it) })
            fun active() {
                if (isStopped || Thread.currentThread().isInterrupted) throw CancellationException()
            }
            if (install == null) transfer.download(ref, ::active)
            else install.install(applicationContext.filesDir, id.toString(), transfer, ::active) {
                PhoneModelFileUse.clearReceipt(applicationContext, it)
            }
            Result.success(Data.Builder().putString("sha256", ref.sha256).build())
        } catch (_: NotEnoughDisk) { failed("storage") }
        catch (_: InvalidTransfer) { failed("verification") }
        catch (_: IOException) { if (runAttemptCount < 4) Result.retry() else failed("network") }
        catch (_: IllegalArgumentException) { failed("metadata") }
        catch (_: java.util.concurrent.ExecutionException) { failed("foreground") }
        catch (_: java.util.concurrent.TimeoutException) { failed("foreground") }
        catch (e: InterruptedException) { Thread.currentThread().interrupt(); throw CancellationException() }
    }

    private fun foreground(ref: ModelFileRef): ForegroundInfo {
        val ctx = applicationContext
        val manager = ctx.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.model_transfer_channel),
            NotificationManager.IMPORTANCE_LOW))
        val notice = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_orbit_glyph).setContentTitle(ctx.getString(R.string.model_transfer_notice))
            .setContentText(ref.path.substringAfterLast('/')).setOnlyAlertOnce(true).setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE).build()
        val noticeId = (id.hashCode() and 0x3fffffff) + 1
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(noticeId, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else ForegroundInfo(noticeId, notice)
    }

    private fun failed(reason: String) = Result.failure(Data.Builder().putString("reason", reason).build())

    companion object {
        private const val CHANNEL = "orbit_private_model_downloads"
        internal fun preferWifi(size: Long) = size > 500_000_000L
        internal fun request(ref: ModelFileRef, profile: String, wifiOnly: Boolean = preferWifi(ref.size),
                             install: ModelDownload? = null): OneTimeWorkRequest {
            val data = Data.Builder().putString("profile", profile).putString("repo", ref.repo)
                .putString("revision", ref.revision).putString("path", ref.path)
                .putLong("size", ref.size).putString("sha256", ref.sha256).putBoolean("wifi", wifiOnly)
            if (install != null) {
                require(install.model == ref)
                data.putBoolean("install", true).putString("licence", install.licence)
                install.vision?.let {
                    data.putString("vision", it.path).putLong("visionSize", it.size).putString("visionDigest", it.sha256)
                }
            }
            return OneTimeWorkRequest.Builder(PhoneDownloadWorker::class.java).setInputData(data.build())
                .addTag(tag(profile)).addTag("file:${ref.path.substringAfterLast('/')}")
                .setConstraints(Constraints.Builder().setRequiredNetworkType(
                    if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build()).build()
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
            val request = request(selection.model, ctx.profile, preferWifi(selection.bytes), selection)
            selection.approve(ctx.filesDir, request.id.toString())
            val marker = File(selection.staging(ctx.filesDir), request.id.toString())
            manager.enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, request).result.get(20, TimeUnit.SECONDS)
            val current = manager.getWorkInfosForUniqueWork(name).get(20, TimeUnit.SECONDS)
            val id = current.firstOrNull { it.id == request.id }?.id
                ?: current.firstOrNull { !it.state.isFinished }?.id
            if (id != request.id) marker.delete()
            return id ?: throw IOException("Download unavailable")
        }

        /** Invoke off the UI thread after a person explicitly chooses Cancel. */
        internal fun cancel(context: Context, ref: ModelFileRef) {
            val profile = context.applicationContext.profile
            WorkManager.getInstance(context).cancelUniqueWork("model-file-$profile-${ref.sha256}").result.get(20, TimeUnit.SECONDS)
            VerifiedModelTransfer(File(context.applicationContext.filesDir, "orbit_models")).discardPartial(ref)
        }
        internal fun enqueue(context: Context, ref: ModelFileRef, wifiOnly: Boolean = preferWifi(ref.size)) {
            val profile = context.applicationContext.profile
            WorkManager.getInstance(context).enqueueUniqueWork("model-file-$profile-${ref.sha256}",
                ExistingWorkPolicy.KEEP, request(ref, profile, wifiOnly))
        }
    }
}
