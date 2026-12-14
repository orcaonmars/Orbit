package com.hydrogen.ai.data

import com.hydrogen.ai.model.ErrorLog
import com.hydrogen.ai.model.ErrorLogEntry
import com.hydrogen.ai.model.ProviderErrorCategory
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileErrorLogStoreTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private fun entry(id: String, at: Long, message: String = "Request failed.") = ErrorLogEntry(
        id = id,
        atEpochMs = at,
        category = ProviderErrorCategory.SERVER_5XX,
        message = message
    )

    @Test fun aMissingFileLoadsAsAnEmptyLog() = runTest {
        val dir = temporaryFolder.newFolder()
        assertTrue(FileErrorLogStore(dir).load().isEmpty())
        assertFalse(File(dir, "orbit_error_log.json").exists())
    }

    @Test fun savedEntriesComeBackNewestFirstWithOneCopyPerId() = runTest {
        val dir = temporaryFolder.newFolder()
        FileErrorLogStore(dir).save(listOf(entry("a", 1L), entry("b", 3L), entry("a", 2L), entry("c", 2L)))

        val loaded = FileErrorLogStore(dir).load()

        assertEquals(listOf("b", "c", "a"), loaded.map { it.id })
        assertEquals(listOf(3L, 2L, 2L), loaded.map { it.atEpochMs })
    }

    @Test fun savingTrimsFieldsAndHidesKeysBeforeTheyReachTheFile() = runTest {
        val dir = temporaryFolder.newFolder()
        val raw = entry("  e1  ", 5L, message = "Rejected key sk-ant-abcdef123456").copy(
            serverHost = "  10.0.2.2:1234  ",
            modelId = " model-x "
        )

        FileErrorLogStore(dir).save(listOf(raw))

        val text = File(dir, "orbit_error_log.json").readText()
        assertFalse(text.contains("sk-ant-abcdef123456"))
        val loaded = FileErrorLogStore(dir).load().single()
        assertEquals("e1", loaded.id)
        assertEquals("Rejected key [hidden]", loaded.message)
        assertEquals("10.0.2.2:1234", loaded.serverHost)
        assertEquals("model-x", loaded.modelId)
    }

    @Test fun theLogKeepsOnlyTheNewestEntriesUpToItsLimit() = runTest {
        val dir = temporaryFolder.newFolder()
        val many = (1..ErrorLog.MAX_ENTRIES + 5).map { entry("e%03d".format(it), it.toLong()) }

        FileErrorLogStore(dir).save(many)

        val loaded = FileErrorLogStore(dir).load()
        assertEquals(ErrorLog.MAX_ENTRIES, loaded.size)
        assertEquals("e205", loaded.first().id)
        assertEquals("e006", loaded.last().id)
    }

    @Test fun aLogWithNothingValidLeftRemovesTheFileAndHalfWrittenCopies() = runTest {
        val dir = temporaryFolder.newFolder()
        val store = FileErrorLogStore(dir)
        store.save(listOf(entry("a", 1L)))
        File(dir, "orbit_error_log.json.tmp").writeText("[{\"id\":")
        File(dir, "orbit_error_log.json.123.tmp").writeText("[")
        File(dir, "other.json").writeText("keep")

        store.save(listOf(entry("   ", 2L)))

        assertTrue(store.load().isEmpty())
        assertEquals(listOf("other.json"), dir.list()!!.sorted())
    }

    @Test fun aDamagedOrForeignFileLoadsAsAnEmptyLog() = runTest {
        val dir = temporaryFolder.newFolder()
        val file = File(dir, "orbit_error_log.json")
        file.writeText("[{\"id\":\"a\",")
        assertTrue(FileErrorLogStore(dir).load().isEmpty())
        file.writeText("{\"id\":\"a\",\"atEpochMs\":1,\"category\":\"SERVER_5XX\",\"message\":\"m\"}")
        assertTrue(FileErrorLogStore(dir).load().isEmpty())
        file.writeText("")
        assertTrue(FileErrorLogStore(dir).load().isEmpty())
    }

    @Test fun theInMemoryStoreAppliesTheSameCleanup() = runTest {
        val store = InMemoryErrorLogStore()
        store.save(listOf(entry("old", 1L), entry(" ", 9L), entry("new", 4L)))
        assertEquals(listOf("new", "old"), store.load().map { it.id })
    }
}
