package com.hydrogen.ai

import android.app.Activity
import android.app.Instrumentation
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.model.*
import java.io.File
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*

/** Large-history memory/timing measurement on the Android heap; never a user profile. */
class ReleasePersistenceInstrumentation : Instrumentation() {
    private var disposable = false
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); disposable = arguments?.getString("disposableSynthetic") == "true"; start() }
    private fun digest(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> val buffer = ByteArray(8192); while (true) { val n = input.read(buffer); if (n < 0) break; md.update(buffer, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
    private fun writeFixture(root: File) = runBlocking {
        val chats = (0 until 2000).map { chat -> Conversation("chat-$chat", "Synthetic $chat", 1L, chat.toLong(),
            messages = (0 until 50).map { turn ->
                val id = "$chat-$turn"
                ChatMessage(id, id, if (turn % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT,
                    "Synthetic content $id", turn.toLong(), otherVersions = if (turn == 0) listOf(MessageBranch(listOf(
                        ChatMessage("old-$id", id, MessageRole.USER, "Earlier version $id", 0L)
                    ))) else emptyList(), versionIndex = if (turn == 0) 1 else 0)
            }) }
        FileConversationStore(root).saveConversations(chats)
    }
    override fun onStart() {
        super.onStart()
        val result = Bundle()
        val metrics = linkedMapOf<String, JsonElement>()
        val reportFile = File(targetContext.filesDir, "release-persistence.json")
        var root: File? = null
        fun record(phase: String) {
            val runtime = Runtime.getRuntime()
            metrics["phase"] = JsonPrimitive(phase)
            metrics["heapMaxBytes"] = JsonPrimitive(runtime.maxMemory())
            metrics["heapUsedBytes"] = JsonPrimitive(runtime.totalMemory() - runtime.freeMemory())
            metrics["pssKiB"] = JsonPrimitive(Debug.getPss())
            // Keep every phase; the top-level fields remain the last observation for older readers.
            val samples = (metrics["memoryByPhase"] as? JsonObject)?.toMutableMap() ?: linkedMapOf()
            samples[phase] = buildJsonObject {
                put("heapMaxBytes", metrics.getValue("heapMaxBytes"))
                put("heapUsedBytes", metrics.getValue("heapUsedBytes"))
                put("pssKiB", metrics.getValue("pssKiB"))
            }
            metrics["memoryByPhase"] = JsonObject(samples)
            reportFile.writeText(JsonObject(metrics).toString())
        }
        try {
            check(disposable && Build.HARDWARE in listOf("ranchu", "goldfish") &&
                targetContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) { "Disposable debug emulator required" }
            root = File(targetContext.filesDir, "release-history-${System.nanoTime()}")
            // Native D1 positive control: repair a legacy partial kept file through the real atomic/fsync path.
            val draftRoot = File(root, "draft-recovery").apply { check(mkdirs()) }
            val damaged = File(draftRoot, "orbit_drafts.json").apply { writeText("SYNTHETIC_DAMAGED_DRAFT_NATIVE") }
            val original = damaged.readBytes()
            val kept = File(draftRoot, "orbit_drafts.unreadable-${digest(damaged)}.json").apply { writeBytes(original.copyOf(8)) }
            val draftStore = com.hydrogen.ai.data.FileChatDraftStore(draftRoot)
            runBlocking {
                check(draftStore.load().isEmpty())
                check(draftStore.lastLoadNotice().orEmpty().contains("A copy is kept"))
                check(damaged.readBytes().contentEquals(original) && kept.readBytes().contentEquals(original))
                val fresh = mapOf("synthetic" to com.hydrogen.ai.data.StoredChatDraft("NATIVE_DRAFT_AFTER_RECOVERY"))
                draftStore.save(fresh)
                check(com.hydrogen.ai.data.FileChatDraftStore(draftRoot).load() == fresh)
                check(kept.readBytes().contentEquals(original))
                draftStore.clearForPrivacy(); check(draftRoot.listFiles().orEmpty().isEmpty())
            }
            metrics["nativeDraftLegacyCopyRepair"] = JsonPrimitive(true)
            record("beforeFixture")
            val start = SystemClock.elapsedRealtime()
            writeFixture(root)
            metrics["fixtureSaveMs"] = JsonPrimitive(SystemClock.elapsedRealtime() - start)
            val file = File(root, "conversations.json")
            metrics["fileBytes"] = JsonPrimitive(file.length())
            val expected = digest(file)
            metrics["fileSha256"] = JsonPrimitive(expected)
            System.gc() // Measurement only: discard fixture-construction objects before simulating startup load.
            record("beforeLoad")
            val loadAt = SystemClock.elapsedRealtime()
            val chats = runBlocking { FileConversationStore(root).loadConversations() }
            metrics["loadMs"] = JsonPrimitive(SystemClock.elapsedRealtime() - loadAt)
            check(chats.size == 2000 && chats.sumOf { MessageVersions.everyMessage(it.messages).count() } == 102000)
            record("loaded")
            val saveAt = SystemClock.elapsedRealtime()
            runBlocking { FileConversationStore(root).saveConversations(chats) }
            metrics["resaveMs"] = JsonPrimitive(SystemClock.elapsedRealtime() - saveAt)
            check(digest(file) == expected) { "Large history changed after roundtrip" }
            // The external harness force-stops this fixture process before loading the exact bytes in the real UI.
            val uiDir = File(targetContext.filesDir, "hydrogen_chats").apply { check(isDirectory || mkdirs()) }
            val uiFile = File(uiDir, "conversations.json")
            Files.copy(file.toPath(), uiFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            check(digest(uiFile) == expected)
            com.hydrogen.ai.data.SharedPrefsRelayConfigStore(targetContext).saveConfig(
                RelayConfig(baseUrl = "http://127.0.0.1:1", modelId = "synthetic-large-history"))
            com.hydrogen.ai.data.SharedPrefsAppVersionStore(targetContext).recordSeen(BuildConfig.VERSION_CODE)
            metrics["uiFixtureSha256"] = JsonPrimitive(expected)
            metrics["uiFixtureBytes"] = JsonPrimitive(uiFile.length())
            // Fixture setup must finish persisting its marker before instrumentation terminates the process.
            check(targetContext.getSharedPreferences("orbit_app", android.content.Context.MODE_PRIVATE).edit()
                .putInt("last_seen_version_code", BuildConfig.VERSION_CODE).commit())
            metrics["uiFixtureVersionSeen"] = JsonPrimitive(BuildConfig.VERSION_CODE)
            metrics["passed"] = JsonPrimitive(true)
            record("complete")
            check((metrics["memoryByPhase"] as? JsonObject)?.keys ==
                setOf("beforeFixture", "beforeLoad", "loaded", "complete")) {
                "Persistence measurements lost one or more phases"
            }
            result.putString("stream", "ORBIT_RELEASE_PERSISTENCE_PASS: 2000 chats, 102000 messages, byte-identical roundtrip")
            finish(Activity.RESULT_OK, result)
        } catch (failure: Throwable) {
            metrics["passed"] = JsonPrimitive(false)
            metrics["failure"] = JsonPrimitive(failure.javaClass.simpleName + ": " + failure.message)
            runCatching { record("failed") }
            result.putString("stream", "ORBIT_RELEASE_PERSISTENCE_FAIL: ${failure.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, result)
        } finally { root?.deleteRecursively() }
    }
}
