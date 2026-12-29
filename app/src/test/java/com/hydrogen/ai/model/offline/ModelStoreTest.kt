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

    @Test fun rejectsOtherOriginsAndAmbiguousPathsWithoutAnyNetworkAccess() {
        for (url in listOf("http://hf.co/a/b","https://hf.co.example/a/b","https://me@hf.co/a/b","https://hf.co:8443/a/b",
            "https://hf.co/datasets/a/b","https://hf.co/a/b/tree/main","https://hf.co/a/b?x=1",
            "https://hf.co/a/b/blob/main/%2e%2e/t.gguf","https://hf.co/a/b/resolve/main/a%2fb",
            "https://hf.co/a/b/resolve/main/%5cdir","https://hf.co/a/b/resolve/main/a%252fb",
            "https://hf.co/a/b#other","https://huggingface.co/a/b/blob/main/")) {
            assertNull(url, HubModelLink.parse(url))
        }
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
