package com.hydrogen.ai.model.offline

import com.hydrogen.ai.data.LocalDataCleanup
import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val sha = "49".repeat(32)
    private val entry = InstalledModel("demo/files", "q/tiny.gguf", sha, 3, "MIT", "Q4", 100, "vision.gguf", 6.5)

    @Test fun confirmedRemovalClearsOnlyItsLoadReceipt() {
        val store = ModelStore(tmp.root)
        val other = "a5".repeat(32)
        val receipts = mutableSetOf(sha, other, "nano_diagnostics_consent_v1")
        store.put(entry)
        val bytes = File(File(tmp.root, ModelStore.FOLDER), "$sha.gguf").also { it.writeText("abc") }
        assertFalse(store.remove(entry.copy(repo = "another/model")) { receipts.remove(it) })
        assertTrue(receipts.contains(sha))
        requireNotNull(PhoneModelFileUse.claim(sha)).use {
            assertThrows(IOException::class.java) { store.remove(entry) { receipts.remove(it) } }
            assertTrue(bytes.exists())
            assertTrue(receipts.contains(sha))
        }
        assertTrue(store.remove(entry) { receipts.remove(it) })
        assertFalse(bytes.exists())
        assertEquals(setOf(other, "nano_diagnostics_consent_v1"), receipts)
    }

    @Test fun removingAnInstalledFileKeepsOtherModelsAndOriginalImports() {
        val store = ModelStore(tmp.root)
        val folder = File(tmp.root, ModelStore.FOLDER).also { it.mkdirs() }
        val original = File(tmp.root, "tiny.gguf").also { it.writeText("abc") }
        val installed = original.copyTo(File(folder, "$sha.gguf"))
        val other = entry.copy(sha256 = "a5".repeat(32))
        val untouched = original.copyTo(File(folder, "${other.sha256}.gguf"))
        store.put(entry)
        store.put(other)
        assertFalse(store.remove(entry.copy(repo = "other/repo")))
        assertTrue(installed.isFile)
        assertTrue(store.remove(entry))
        assertFalse(installed.exists())
        assertFalse(store.remove(entry))
        assertEquals("abc", original.readText())
        assertEquals("abc", untouched.readText())
        val reopened = ModelStore(tmp.root)
        assertNull(reopened.resolve(sha))
        assertEquals(listOf(other), reopened.available())
        assertEquals(listOf(other), reopened.list())
    }

    @Test fun failedRemovalNeverRecursivelyDeletesOrDropsTheRecord() {
        val store = ModelStore(tmp.root)
        store.put(entry)
        val invalid = File(File(tmp.root, ModelStore.FOLDER), "$sha.gguf").also { it.mkdir() }
        val unrelated = File(invalid, "keep").also { it.writeText("unrelated") }
        assertThrows(IOException::class.java) { store.remove(entry) }
        assertEquals("unrelated", unrelated.readText())
        assertEquals(listOf(entry), store.list())
    }

    @Test fun pickerContainsOnlyRegisteredCompleteFilesAndRefreshesAfterRemoval() {
        val store = ModelStore(tmp.root)
        val folder = File(tmp.root, ModelStore.FOLDER).also { it.mkdirs() }
        val file = File(folder, "$sha.gguf")
        file.writeBytes(byteArrayOf(1, 2, 3))
        assertTrue(store.available().isEmpty())
        store.put(entry)
        assertEquals(listOf(entry), store.available())
        file.appendBytes(byteArrayOf(4))
        assertTrue(store.available().isEmpty())
        assertNull(store.resolve(sha))
        assertTrue(file.delete())
        assertTrue(store.available().isEmpty())
    }

    @Test fun acceptsRepositoryAndPinnedFileLinksOnEitherOfficialHost() {
        for (host in listOf("huggingface.co","hf.co")) {
            assertEquals(HubModelLink("demo/files"), HubModelLink.parse("https://$host/demo/files/"))
            for (form in listOf("blob","resolve")) {
                assertEquals(HubModelLink("demo/files","v1","q/tiny model.gguf"),
                    HubModelLink.parse("https://$host/demo/files/$form/v1/q/tiny%20model.gguf?download=true"))
            }
            assertEquals(HubModelLink("gpt2"), HubModelLink.parse("https://$host/gpt2"))
        }
    }

    @Test fun canonicalRepositoryNameWinsOverOnePartLegacyRoute() {
        for (host in listOf("huggingface.co", "hf.co")) {
            for (repo in listOf("blob", "resolve")) {
                assertEquals(HubModelLink("demo/$repo"), HubModelLink.parse("https://$host/demo/$repo"))
                for (form in listOf("blob", "resolve")) {
                    assertEquals(HubModelLink("demo/$repo", "main", "q/model.gguf"),
                        HubModelLink.parse("https://$host/demo/$repo/$form/main/q/model.gguf"))
                    assertEquals(HubModelLink("gpt2", "main", "model.gguf"),
                        HubModelLink.parse("https://$host/gpt2/$form/main/model.gguf"))
                }
            }
        }
    }

    @Test fun rejectsOtherOriginsAndAmbiguousPathsWithoutAnyNetworkAccess() {
        for (url in listOf("http://hf.co/a/b","https://hf.co.example/a/b","https://me@hf.co/a/b","https://hf.co:8443/a/b",
            "https://hf.co/datasets/a/b","https://hf.co/a/b/tree/main","https://hf.co/a/b?x=1",
            "https://hf.co/a/b/blob/main/%2e%2e/t.gguf","https://hf.co/a/b/resolve/main/a%2fb",
            "https://hf.co/a/b/resolve/main/%5cdir","https://hf.co/a/b/resolve/main/a%252fb",
            "https://hf.co/a/b#other","https://huggingface.co/a/b/blob/main/",
            "https://hf.co/demo/blob/resolve/main/model.gguf/","https://hf.co/demo/resolve/blob/main/../model.gguf",
            "https://hf.co/demo/resolve/blob/main/a%2Fb")) {
            assertNull(url, HubModelLink.parse(url))
        }
    }

    @Test fun preservesExpertCountsAndExplicitActiveParametersWithoutGuessingFromRoutingRatio() {
        val root = tmp.newFolder("files")
        val store = ModelStore(root)
        // Without a measured rate, routed metadata alone must not imply the active parameter count.
        val routed = entry.copy(parameters = 8_000_000_000L, experts = MoeExperts(64, 4), measuredSpeed = null)
        store.put(routed)
        val reopened = ModelStore(root)
        assertEquals(routed, reopened.list().single())
        assertEquals(1.5, SpeedEstimator.estimate("SM8750", reopened.list().single()).tokensPerSecond, 0.0)
        val withActive = routed.copy(activeParameters = 2_000_000_000L)
        reopened.put(withActive)
        assertEquals(withActive, ModelStore(root).list().single())
        assertEquals(6.0, SpeedEstimator.estimate("SM8750", reopened.list().single()).tokensPerSecond, 0.0)
        assertEquals(SpeedSource.BENCHMARK,
            SpeedEstimator.estimate("SM8750", withActive, benchmark = DecodeTiming(50, 10_000)).source)
        assertThrows(IllegalArgumentException::class.java) { store.put(withActive.copy(activeParameters = 9_000_000_000L)) }
    }

    @Test fun indexSurvivesReopenChecksSizeAndCleanupOnlyDeletesOwnedFiles() {
        val root = tmp.newFolder("files")
        val external = tmp.newFile("original.gguf").also { it.writeText("abc") }
        val store = ModelStore(root)
        store.put(entry); assertNull(store.resolve(sha))
        val weights = File(File(root, ModelStore.FOLDER), "$sha.gguf")
        external.copyTo(weights)
        val reopened = ModelStore(root)
        assertEquals(listOf(entry), reopened.list())
        assertEquals(weights, reopened.resolve(sha))
        reopened.put(entry.copy(measuredSpeed=8.0)); assertEquals(1, store.list().size)
        assertEquals(8.0, store.list().single().measuredSpeed!!, 0.0)
        weights.appendText("x"); assertNull(store.resolve(sha))
        assertNull(store.resolve("../other"))
        LocalDataCleanup.deleteScreenFiles(root, tmp.newFolder("cache"))
        assertTrue(store.list().isEmpty()); assertFalse(weights.exists()); assertEquals("abc", external.readText())
    }

    @Test fun rejectsBadRecordsAndDoesNotOverwriteCorruptIndex() {
        val root = tmp.newFolder("files")
        val store = ModelStore(root)
        assertThrows(IllegalArgumentException::class.java) { store.put(entry.copy(sha256="../model")) }
        assertThrows(IllegalArgumentException::class.java) { store.put(entry.copy(file="../original")) }
        assertThrows(IllegalArgumentException::class.java) { store.put(entry.copy(measuredSpeed=Double.NaN)) }
        store.put(entry)
        val index = File(File(root, ModelStore.FOLDER), "models.json").also { it.writeText("incomplete") }
        assertThrows(IOException::class.java) { store.put(entry) }
        assertEquals("incomplete",index.readText())
    }
}
