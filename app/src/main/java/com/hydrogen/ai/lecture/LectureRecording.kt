package com.hydrogen.ai.lecture

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import com.hydrogen.ai.R
import com.hydrogen.ai.inOpenProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal data class LectureRecordingState(
    val profile: String? = null, val token: String? = null, val id: String? = null,
    val elapsedMs: Long = 0, val notice: Int? = null
) { val active get() = token != null }

/** In-process live meter. Audio lives only in finalized profile files, never in a notification or crash message. */
internal object LectureRecording {
    private val lock = Any()
    private val mutable = MutableStateFlow(LectureRecordingState())
    val state = mutable.asStateFlow()
    private val stopping = AtomicBoolean()
    private val mic = AtomicReference<LecturePcmSource?>()
    const val CHANNEL = "orbit_lecture_capture"
    private const val START = "com.hydrogen.ai.lecture.START"
    internal const val STOP = "com.hydrogen.ai.lecture.STOP"
    internal const val EXTRA_TOKEN = "lectureToken"

    fun notificationsAvailable(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null)
            manager.createNotificationChannel(NotificationChannel(CHANNEL,
                context.getString(R.string.lecture_title), NotificationManager.IMPORTANCE_LOW))
        return manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE &&
            (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    }

    fun microphoneAvailable(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Only a visible Activity's explicit permission-confirmed action may start the mic. */
    fun start(activity: ComponentActivity): Boolean {
        if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            !microphoneAvailable(activity) || !notificationsAvailable(activity)) return false
        val token = reserve(activity.filesDir) ?: return false
        return try {
            ContextCompat.startForegroundService(activity, Intent(activity, LectureRecorderService::class.java).setAction(START).putExtra(EXTRA_TOKEN, token))
            true
        } catch (_: Exception) { finish(token, R.string.lecture_error_record); false }
    }

    internal fun reserve(filesDir: File): String? = synchronized(lock) {
        if (mutable.value.active) return@synchronized null
        UUID.randomUUID().toString().also {
            stopping.set(false)
            mutable.value = LectureRecordingState(profile = filesDir.absolutePath, token = it)
        }
    }

    internal fun acceptsToken(token: String?, filesDir: File): String? = synchronized(lock) {
        if (token == null || mutable.value.token != token) return@synchronized null
        if (mutable.value.profile != filesDir.absolutePath) {
            finish(token, R.string.lecture_error_record)
            return@synchronized null
        }
        token
    }

    internal fun accepts(intent: Intent?, filesDir: File): String? =
        acceptsToken(intent?.takeIf { it.action == START }?.getStringExtra(EXTRA_TOKEN), filesDir)

    internal fun started(token: String, id: String) = synchronized(lock) {
        if (mutable.value.token == token) mutable.value = mutable.value.copy(id = id)
    }

    internal fun progress(token: String, duration: Long) = synchronized(lock) {
        if (mutable.value.token == token) mutable.value = mutable.value.copy(elapsedMs = duration)
    }

    internal fun attach(token: String, source: LecturePcmSource): Boolean {
        val accepted = synchronized(lock) {
            if (mutable.value.token != token || stopping.get()) false
            else { mic.set(source); true }
        }
        if (!accepted) runCatching { source.close() }
        return accepted
    }

    internal fun stopping(token: String) = synchronized(lock) { mutable.value.token != token || stopping.get() }

    fun stop(token: String?) {
        val owned = synchronized(lock) {
            if (token == null || mutable.value.token != token) return
            stopping.set(true)
            mic.get()
        }
        runCatching { owned?.stop() }
    }

    fun cancelFor(filesDir: File) {
        val current = state.value
        if (current.profile == filesDir.absolutePath) stop(current.token)
    }

    internal fun finish(token: String, notice: Int?) = synchronized(lock) {
        if (mutable.value.token == token) {
            mic.set(null)
            mutable.value = mutable.value.copy(token = null, notice = notice)
        }
    }
}

/** A visible, non-exported microphone foreground service; never restarted by Android or on boot. */
class LectureRecorderService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var token: String? = null
    private var wake: PowerManager.WakeLock? = null
    private var lastStartId = 0
    private val handler = Handler(Looper.getMainLooper())
    private var watchdog: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == LectureRecording.STOP) {
            LectureRecording.stop(intent.getStringExtra(LectureRecording.EXTRA_TOKEN))
            if (token == null) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (token != null) return START_NOT_STICKY
        val privateFiles = baseContext.inOpenProfile().filesDir
        val request = LectureRecording.accepts(intent, privateFiles) ?: run { stopSelf(); return START_NOT_STICKY }
        token = request
        if (!LectureRecording.microphoneAvailable(this) || !LectureRecording.notificationsAvailable(this)) {
            teardown(request, R.string.lecture_error_notification)
            return START_NOT_STICKY
        }
        try {
            val notification = notification(request)
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTICE, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(NOTICE, notification)
            wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Orbit:Lecture")
                .apply { acquire(4 * 60 * 60_000L + 60_000L) }
            val deadline = SystemClock.elapsedRealtime() + 4 * 60 * 60_000L
            watchdog = object : Runnable {
                override fun run() {
                    if (token != request) return
                    if (SystemClock.elapsedRealtime() >= deadline || !LectureRecording.microphoneAvailable(this@LectureRecorderService) ||
                        !LectureRecording.notificationsAvailable(this@LectureRecorderService)) {
                        LectureRecording.stop(request)
                    } else handler.postDelayed(this, 1000)
                }
            }.also { handler.postDelayed(it, 1000) }
        } catch (_: Exception) {
            teardown(request, R.string.lecture_error_record)
            return START_NOT_STICKY
        }
        scope.launch {
            var failure: Int? = null
            val store = LectureStore(privateFiles)
            var id: String? = null
            try {
                if (LectureRecording.stopping(request)) return@launch
                if (privateFiles.usableSpace <= LectureAudio.RESERVE_BYTES + LectureAudio.CHUNK_BYTES) throw LectureStorageFailure()
                id = store.create().id
                LectureRecording.started(request, id)
                val source = AndroidLectureMic()
                if (!LectureRecording.attach(request, source)) {
                    store.endRecording(id, true)
                    return@launch
                }
                LectureCapture.record(source, store, id, { LectureRecording.stopping(request) }, {
                    LectureRecording.microphoneAvailable(this@LectureRecorderService) &&
                        LectureRecording.notificationsAvailable(this@LectureRecorderService) && !source.silenced
                }) { duration -> LectureRecording.progress(request, duration) }
                if (source.silenced || !LectureRecording.microphoneAvailable(this@LectureRecorderService) ||
                    !LectureRecording.notificationsAvailable(this@LectureRecorderService)) failure = R.string.lecture_error_interrupted
            } catch (_: LectureStorageFailure) {
                failure = R.string.lecture_error_storage
            } catch (_: Exception) {
                failure = R.string.lecture_error_record
            } finally {
                if (id != null && failure != null) runCatching { store.endRecording(id, true) }
                withContext(NonCancellable + Dispatchers.Main.immediate) { teardown(request, failure) }
            }
        }
        return START_NOT_STICKY
    }

    private fun teardown(request: String, notice: Int?) {
        if (token != request) { LectureRecording.finish(request, notice); return }
        watchdog?.let(handler::removeCallbacks)
        watchdog = null
        wake?.let { if (it.isHeld) it.release() }
        wake = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        token = null
        // Retire this service start before exposing an idle recorder to the Activity.
        stopSelfResult(lastStartId)
        LectureRecording.finish(request, notice)
    }

    private fun notification(request: String): Notification {
        val stop = PendingIntent.getService(this, 1, Intent(this, LectureRecorderService::class.java)
            .setAction(LectureRecording.STOP).setData(android.net.Uri.parse("orbit://lecture-stop/$request"))
            .putExtra(LectureRecording.EXTRA_TOKEN, request), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 2, Intent(this, LectureActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, LectureRecording.CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(getString(R.string.lecture_recording_notification_title))
            .setContentText(getString(R.string.lecture_recording_notification_body))
            .setContentIntent(open).setOnlyAlertOnce(true).setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0, getString(R.string.lecture_stop), stop).build()
    }

    override fun onDestroy() {
        watchdog?.let(handler::removeCallbacks)
        token?.let { LectureRecording.stop(it) }
        wake?.let { if (it.isHeld) it.release() }
        scope.cancel()
        super.onDestroy()
    }

    private companion object { const val NOTICE = 7419 }
}

@android.annotation.SuppressLint("MissingPermission") // Checked at visible start and again by the service.
private class AndroidLectureMic : LecturePcmSource {
    private val min = AudioRecord.getMinBufferSize(LectureAudio.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    private val recorder: AudioRecord
    private val closed = AtomicBoolean()
    private var wasSilenced = false
    val silenced: Boolean get() {
        if (!closed.get() && Build.VERSION.SDK_INT >= 29)
            wasSilenced = wasSilenced || recorder.activeRecordingConfiguration?.isClientSilenced == true
        return wasSilenced
    }

    init {
        if (min <= 0) throw IOException("Microphone format is unavailable")
        val input = AudioRecord(MediaRecorder.AudioSource.MIC, LectureAudio.RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(min, LectureAudio.BYTES_PER_SECOND))
        recorder = input
        try {
            if (input.state != AudioRecord.STATE_INITIALIZED) throw IOException("Microphone is unavailable")
            input.startRecording()
            if (input.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw IOException("Microphone did not start")
        } catch (error: Throwable) { input.release(); throw error }
    }

    override fun read(samples: ShortArray): Int = recorder.read(samples, 0, samples.size, AudioRecord.READ_BLOCKING)
    override fun stop() { if (!closed.get()) recorder.stop() }
    override fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { recorder.stop() }
            recorder.release()
        }
    }
}
