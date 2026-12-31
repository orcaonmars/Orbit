package com.hydrogen.ai.lecture

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import androidx.core.view.WindowCompat
import com.hydrogen.ai.R
import com.hydrogen.ai.data.AppearanceStore
import com.hydrogen.ai.inOpenProfile
import com.hydrogen.ai.ui.lecture.LectureActions
import com.hydrogen.ai.ui.lecture.LectureItem
import com.hydrogen.ai.ui.lecture.LectureScreen
import com.hydrogen.ai.ui.lecture.LectureScreenState
import com.hydrogen.ai.ui.lecture.LectureViewStatus
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Only a direct entry from Orbit or its active recording notification opens this private screen. */
internal class LectureActivity : ComponentActivity(), LectureActions {
    private val store by lazy { LectureStore(filesDir) }
    private var screen by mutableStateOf(LectureScreenState(supported = LectureSpeechModel.supported(), modelReady = false))
    private var selected: String? = null
    private var processingId: String? = null
    private var task: Job? = null
    private var download: Job? = null
    private var pendingStart = false
    private var latestMeter = LectureRecordingState()
    private var refreshGeneration = 0
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (!LectureRecording.microphoneAvailable(this)) notice(R.string.lecture_error_microphone)
        else if (!LectureRecording.notificationsAvailable(this)) notice(R.string.lecture_error_notification)
        else {
            pendingStart = true
            beginIfVisible()
        }
    }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(newBase.inOpenProfile())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) beginIfVisible()
        })
        selected = savedInstanceState?.getString("lecture")
        enableEdgeToEdge()
        val appearance = AppearanceStore(applicationContext).load()
        setContent {
            val dark = appearance.isDark(isSystemInDarkTheme())
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            HydrogenAITheme(appearance = appearance, darkTheme = dark) {
                LectureScreen(screen, this)
            }
        }
        lifecycleScope.launch {
            screen = screen.copy(modelReady = withContext(Dispatchers.IO) { runCatching { LectureSpeechModel.verified(store.modelFile()) }.getOrDefault(false) })
            refresh()
        }
        lifecycleScope.launch {
            LectureRecording.state.collect { meter ->
                val previous = latestMeter
                latestMeter = if (meter.profile == filesDir.absolutePath) meter else LectureRecordingState()
                val owned = latestMeter
                if (owned.active && owned.id != null) selected = owned.id
                screen = screen.copy(recording = owned.active, elapsedMs = owned.elapsedMs,
                    notice = if (previous.token != null && !owned.active) owned.notice ?: screen.notice else screen.notice)
                if (previous.id != owned.id || previous.active != owned.active) refresh()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        selected?.let { outState.putString("lecture", it) }
    }

    override fun onStop() {
        // Recording may continue with its visible foreground notification. Processing/model installs
        // stay foreground-only; checkpoints make leaving or rotating safe to continue later.
        download?.cancel()
        if (processingId != null) task?.cancel()
        pendingStart = false
        super.onStop()
    }

    private fun beginIfVisible() {
        if (!pendingStart || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        pendingStart = false
        if (!LectureRecording.start(this)) notice(R.string.lecture_error_record)
    }

    override fun startRecording() {
        if (!screen.supported) { notice(R.string.lecture_error_unsupported); return }
        if (busy()) { notice(R.string.lecture_error_busy); return }
        val needed = buildList {
            if (!LectureRecording.microphoneAvailable(this@LectureActivity)) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) { permissions.launch(needed.toTypedArray()); return }
        if (!LectureRecording.notificationsAvailable(this)) { notice(R.string.lecture_error_notification); return }
        pendingStart = true
        beginIfVisible()
    }

    override fun stopRecording() { LectureRecording.cancelFor(filesDir) }

    override fun select(id: String) {
        if (busy() || screen.recording) return
        selected = id
        lifecycleScope.launch { refresh() }
    }

    override fun close() { finish() }

    override fun downloadModel() {
        if (!screen.supported || busy()) return
        screen = screen.copy(modelProgress = 0, notice = null)
        val job = lifecycleScope.launch(start = CoroutineStart.LAZY) {
            try {
                LectureSpeechModel.install(this@LectureActivity, store) { percent ->
                    runOnUiThread { if (download?.isActive == true) screen = screen.copy(modelProgress = percent) }
                }
                screen = screen.copy(modelReady = true)
            } catch (error: CancellationException) { throw error }
            catch (_: LectureWifiRequired) { notice(R.string.lecture_error_model_wifi) }
            catch (_: LectureStorageFailure) { notice(R.string.lecture_error_storage) }
            catch (_: Exception) { notice(R.string.lecture_error_model) }
            finally { screen = screen.copy(modelProgress = null) }
        }
        download = job
        LectureWork.track(filesDir, job)
        job.start()
    }

    override fun cancelDownload() { download?.cancel() }

    override fun transcribe() {
        val id = selected ?: return
        if (!screen.supported || !screen.modelReady || busy()) return
        processingId = id
        screen = screen.copy(processing = true, notice = null)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val job = lifecycleScope.launch(start = CoroutineStart.LAZY) {
            try {
                val model = withContext(Dispatchers.IO) {
                    store.modelFile().also { if (!LectureSpeechModel.verified(it)) throw java.io.IOException("Speech model is missing") }
                }
                LectureTranscriber.run(store, id, model, { LocalLectureEngine(this@LectureActivity) }) { done, total ->
                    runOnUiThread {
                        if (processingId == id) screen = screen.copy(chunksDone = done, chunksTotal = total)
                    }
                }
                withContext(Dispatchers.IO) {
                    val transcript = store.open(id).record.transcript
                    if (transcript.isNotEmpty()) store.setMaterial(id) { old -> old ?: StudyMaterial.generate(transcript) }
                }
            } catch (error: CancellationException) { throw error }
            catch (_: Exception) { notice(R.string.lecture_error_transcribe) }
            finally {
                processingId = null
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                screen = screen.copy(processing = false)
                lifecycleScope.launch { refresh() }
            }
        }
        task = job
        LectureWork.track(filesDir, job)
        job.start()
    }

    override fun cancelTranscription() { if (processingId != null) task?.cancel() }

    override fun generateStudy() = change {
        val id = selected ?: return@change
        val transcript = store.open(id).record.transcript
        if (transcript.isEmpty()) return@change
        store.setMaterial(id) { old -> old ?: StudyMaterial.generate(transcript) }
    }

    override fun updateNote(index: Int, text: String) = change {
        val id = selected ?: return@change
        require(text.isNotBlank() && text.length <= 1000)
        store.setMaterial(id) { old ->
            val material = requireNotNull(old)
            material.copy(notes = material.notes.toMutableList().also { it[index] = it[index].copy(text = text) })
        }
    }

    override fun updateCard(index: Int, question: String, answer: String) = change {
        val id = selected ?: return@change
        require(question.isNotBlank() && answer.isNotBlank() && question.length <= 1000 && answer.length <= 1000)
        store.setMaterial(id) { old ->
            val material = requireNotNull(old)
            material.copy(flashcards = material.flashcards.toMutableList().also { it[index] = it[index].copy(question = question, answer = answer) })
        }
    }

    override fun deleteLecture() = change(R.string.lecture_error_delete) {
        selected?.let(store::delete)
    }

    private fun change(errorText: Int = R.string.lecture_error_save, operation: () -> Unit) {
        if (busy()) return
        task = lifecycleScope.launch {
            try { withContext(Dispatchers.IO) { operation() }; refresh() }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) { notice(errorText) }
        }
    }

    private fun busy() = LectureRecording.state.value.active || task?.isActive == true || download?.isActive == true
    private fun notice(text: Int) { screen = screen.copy(notice = text) }

    private suspend fun refresh() {
        val generation = ++refreshGeneration
        try {
            val (entries, damaged) = withContext(Dispatchers.IO) {
                var count = 0
                val list = store.list { count = it }
                list to count
            }
            if (generation != refreshGeneration) return
            val entry = entries.firstOrNull { it.record.id == selected }
            if (entry == null) selected = null
            fun item(value: LectureEntry) = LectureItem(value.record.id, value.record.createdAtMs, value.durationMs,
                LectureViewStatus.valueOf(value.record.phase.name))
            screen = screen.copy(recordings = entries.map(::item), current = entry?.let(::item),
                transcript = entry?.record?.transcript.orEmpty(), material = entry?.record?.material,
                chunksDone = entry?.record?.processedChunks ?: 0, chunksTotal = entry?.chunks?.size ?: 0,
                notice = if (damaged > 0) R.string.lecture_error_damaged else screen.notice)
        } catch (error: CancellationException) { throw error }
        catch (_: Exception) { notice(R.string.lecture_error_save) }
    }
}
