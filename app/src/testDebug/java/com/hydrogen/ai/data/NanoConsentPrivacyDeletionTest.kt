package com.hydrogen.ai.data

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.offline.ModelStore
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.NanoChatBackend
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ondevice.NanoDiagnosticsConsent
import com.hydrogen.ai.ondevice.PhoneAnswer
import com.hydrogen.ai.ondevice.PhoneDownload
import com.hydrogen.ai.ondevice.PhoneModel
import com.hydrogen.ai.ondevice.PhoneModelStatus
import com.hydrogen.ai.ui.ChatViewModel
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class NanoConsentPrivacyDeletionTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val consentKey = "nano_diagnostics_consent_v1"
    private val marker = "ab".repeat(32)
    private val secondMarker = "cd".repeat(32)
    private val nanoConfig = RelayConfig(route = ProviderRoute.LOCAL_OFFLINE, modelId = "nano")
    private val request = ChatDispatchRequest("q", "nano",
        listOf(ChatMessage("1", "q", MessageRole.USER, "Hello", 1)), emptyList())
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("orbit_phone_load", Context.MODE_PRIVATE)
    private fun seed(ctx: Context) {
        assertTrue(NanoDiagnosticsConsent.allow(ctx))
        assertTrue(prefs(ctx).getBoolean(consentKey, false))
        assertTrue(prefs(ctx).edit().putInt(marker, 4096).putInt(secondMarker, 2048)
            .putString("unrelated", "keep").putInt("ab".repeat(31), 17).commit())
    }
    private fun assertMarkers(ctx: Context, retained: Boolean) {
        assertEquals(retained, prefs(ctx).contains(marker))
        assertEquals(retained, prefs(ctx).contains(secondMarker))
        if (retained) {
            assertEquals(4096, prefs(ctx).getInt(marker, 0))
            assertEquals(2048, prefs(ctx).getInt(secondMarker, 0))
        }
        assertEquals("keep", prefs(ctx).getString("unrelated", null))
        assertEquals(17, prefs(ctx).getInt("ab".repeat(31), 0))
    }

    private fun modelFile(ctx: Context) = File(ctx.filesDir, "${ModelStore.FOLDER}/synthetic.gguf").apply {
        parentFile!!.mkdirs()
        writeText("test fixture, not a model")
    }

    private suspend fun TestScope.deleteAll(ctx: Context, deleteModels: (() -> Unit)? = null): Pair<Boolean, String?> {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val vm = ChatViewModel(
            object : ConversationStore {
                override suspend fun loadConversations() = emptyList<Conversation>()
                override suspend fun saveConversations(conversations: List<Conversation>) = Unit
            },
            SharedPrefsRelayConfigStore(ctx), InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("No provider call")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult = error("No provider call")
            }
        )
        try {
            vm.uiState.first { !it.isLoading }
            val done = CompletableDeferred<Boolean>()
            vm.deleteAllLocalData(onDeleteScreenData = {
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    if (deleteModels == null) LocalDataCleanup.deleteScreenFiles(ctx)
                    else LocalDataCleanup.deleteScreenFiles(ctx, deleteModels = deleteModels)
                }
            }, onFinished = { done.complete(it) })
            return done.await() to vm.uiState.value.notice
        } finally {
            vm.viewModelScope.coroutineContext.job.cancelAndJoin()
            Dispatchers.resetMain()
        }
    }

    @Test fun deleteAllRevokesNanoBeforeAnotherClientCanOpen() = runTest {
        seed(context)
        var opens = 0
        val backend = NanoChatBackend(MutableStateFlow(true), { NanoDiagnosticsConsent.granted(context) }, {
            opens++
            object : PhoneModel {
                override suspend fun status() = PhoneModelStatus.AVAILABLE
                override fun download() = emptyFlow<PhoneDownload>()
                override suspend fun answer(prompt: String) = PhoneAnswer.Text(prompt)
                override fun close() = Unit
            }
        }, Int::toString)
        assertTrue(backend.checkHealth(nanoConfig, null) is RelayHealthResult.Reachable)
        assertEquals(1, opens)
        val file = modelFile(context)
        val (success, _) = deleteAll(context)
        assertTrue(success)
        assertFalse(prefs(context).contains(consentKey))
        assertFalse(NanoDiagnosticsConsent.granted(context))
        assertTrue(backend.checkHealth(nanoConfig, null) is RelayHealthResult.Failure)
        assertTrue(backend.sendChat(request, nanoConfig, null) {} is ChatDispatchResult.Failure)
        assertEquals(1, opens)
        assertFalse(file.exists())
        assertMarkers(context, retained = false)

        assertTrue(NanoDiagnosticsConsent.allow(context))
        assertTrue(backend.sendChat(request, nanoConfig, null) {} is ChatDispatchResult.Success)
        assertEquals(2, opens)
    }

    @Test fun wipesOnlyTheOpenProfileAndClearsItsLoadGuards() = runTest {
        // OrbitApp's application context is tied to the one profile open for this process.
        fun openProfile(id: String) = object : ContextWrapper(ProfileContext(context, id)) {
            override fun getApplicationContext(): Context = baseContext
        }
        val open = openProfile("12".repeat(8))
        val other = openProfile("34".repeat(8))
        listOf(context, open, other).forEach(::seed)
        val activeModel = modelFile(open)
        val otherModel = modelFile(other)
        assertTrue(deleteAll(open).first)
        assertFalse(activeModel.exists())
        assertTrue(otherModel.exists())
        assertFalse(prefs(open).contains(consentKey))
        assertFalse(NanoDiagnosticsConsent.granted(open))
        assertTrue(NanoDiagnosticsConsent.granted(other))
        assertTrue(NanoDiagnosticsConsent.granted(context))
        assertMarkers(open, retained = false)
        assertMarkers(context, retained = true)
        assertMarkers(other, retained = true)
        assertTrue(NanoDiagnosticsConsent.allow(open))
        assertTrue(prefs(open).getBoolean(consentKey, false))
    }

    @Test fun failedRevocationCannotClaimCompleteAndOtherSettingsAreStillCleared() = runTest {
        seed(context)
        val configs = SharedPrefsRelayConfigStore(context)
        configs.saveConfig(nanoConfig)
        val wrapped = FailingPhoneRemovals(context) { it == consentKey }

        val (success, notice) = deleteAll(wrapped)
        assertEquals(1, wrapped.failures)
        assertFalse(success)
        assertTrue(notice.orEmpty().contains("model settings"))
        assertNotEquals(ProviderRoute.LOCAL_OFFLINE, configs.loadConfig().route)
        assertFalse(NanoDiagnosticsConsent.granted(context))
        assertMarkers(context, retained = false)
    }

    @Test fun modelDeletionFailureKeepsTheLoadReceiptsUntilARepeatSucceeds() = runTest {
        seed(context)
        val file = modelFile(context)
        val (success, notice) = deleteAll(context) { throw IOException("Synthetic model deletion failure") }
        assertFalse(success)
        assertTrue(notice.orEmpty().contains("saved models"))
        assertFalse(NanoDiagnosticsConsent.granted(context))
        assertTrue(file.exists())
        assertMarkers(context, retained = true)

        assertTrue(deleteAll(context).first)
        assertFalse(file.exists())
        assertMarkers(context, retained = false)
    }

    @Test fun loadReceiptWriteFailureAlsoReportsIncompleteDeletion() = runTest {
        seed(context)
        val file = modelFile(context)
        val wrapped = FailingPhoneRemovals(context) { it == marker || it == secondMarker }
        val (success, notice) = deleteAll(wrapped)
        assertEquals(1, wrapped.failures)
        assertFalse(success)
        assertTrue(notice.orEmpty().contains("saved models"))
        assertFalse(NanoDiagnosticsConsent.granted(context))
        assertFalse(file.exists())
        assertMarkers(context, retained = false)
    }

    private class FailingPhoneRemovals(base: Context, private val failKey: (String?) -> Boolean) : ContextWrapper(base) {
        var failures = 0
            private set
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            val real = super.getSharedPreferences(name, mode)
            if (name != "orbit_phone_load") return real
            return object : SharedPreferences by real {
                override fun edit(): SharedPreferences.Editor {
                    val editor = real.edit()
                    var fail = false
                    return object : SharedPreferences.Editor by editor {
                        override fun remove(key: String?): SharedPreferences.Editor {
                            editor.remove(key)
                            if (failKey(key)) fail = true
                            return this
                        }
                        override fun commit(): Boolean {
                            assertTrue(editor.commit())
                            if (fail) failures++
                            return !fail
                        }
                    }
                }
            }
        }
    }

}
