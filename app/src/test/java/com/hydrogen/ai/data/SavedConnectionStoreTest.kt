package com.hydrogen.ai.data

import org.junit.Assert.assertNull
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.SavedConnection
import com.hydrogen.ai.model.SavedConnections
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SavedConnectionStoreTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private fun connection(host: String, model: String, at: Long = 0L) = SavedConnection(
        route = ProviderRoute.GEMINI_HYDROGEN_RELAY,
        baseUrl = "https://$host",
        modelId = model,
        lastUsedAtEpochMs = at
    )

    private fun newFile(): File = File(temporaryFolder.newFolder(), "saved_connections.json")

    @Test fun aMissingFileLoadsAsAnEmptyListWithoutCreatingIt() {
        val file = newFile()
        assertTrue(SavedConnectionStore(file).load().isEmpty())
        assertFalse(file.exists())
    }

    @Test fun savedConnectionsComeBackInTheSameOrder() {
        val file = newFile()
        val list = listOf(connection("b.example.com", "m-b", 2L), connection("a.example.com", "m-a", 1L))
        SavedConnectionStore(file).save(list)

        assertEquals(list, SavedConnectionStore(file).load())
    }

    @Test fun updatePersistsTheTransformedListAndReturnsIt() {
        val file = newFile()
        val store = SavedConnectionStore(file)
        val a = connection("a.example.com", "m-a", 1L)
        val b = connection("b.example.com", "m-b", 2L)
        store.save(listOf(a))

        val returned = store.update { SavedConnections.remember(it, b) }
        val renamed = store.update { SavedConnections.setPinned(SavedConnections.rename(it, a, "  Work  "), a, true) }

        assertEquals(listOf("m-b", "m-a"), returned.map { it.modelId })
        val reloaded = SavedConnectionStore(file).load()
        assertEquals(renamed, reloaded)
        assertEquals(listOf("", "Work"), reloaded.map { it.label })
        assertEquals(listOf(false, true), reloaded.map { it.pinned })
    }

    @Test fun switcherCanDistinguishMissingEmptyAndUnreadableFiles() {
        val file = newFile()
        val store = SavedConnectionStore(file)
        assertEquals(emptyList<SavedConnection>(), store.readForDisplay())
        file.writeText("[]")
        assertEquals(emptyList<SavedConnection>(), store.readForDisplay())
        file.writeText("[")
        assertNull(store.readForDisplay())
        assertEquals("[", file.readText())
    }

    @Test fun refreshingTheSwitcherDoesNotReplaceAnUnreadableFile() {
        val file = newFile()
        val store = SavedConnectionStore(file)
        val active = connection("models.example.org", "oak")
        file.writeText("[")
        val problem = runCatching {
            store.update(requireReadable = true) { SavedConnections.remember(it, active) }
        }.exceptionOrNull()
        assertTrue(problem is java.io.IOException)
        assertEquals("[", file.readText())
        file.writeText("[]")
        assertEquals(listOf(active), store.update(requireReadable = true) { it + active })
        assertEquals(listOf(active), store.readForDisplay())
    }

    @Test fun aDamagedFileLoadsEmptyAndTheNextUpdateReplacesIt() {
        val file = newFile()
        file.writeText("[{\"route\":")
        val store = SavedConnectionStore(file)
        assertTrue(store.load().isEmpty())

        val a = connection("a.example.com", "m-a")
        store.update { it + a }

        assertEquals(listOf(a), SavedConnectionStore(file).load())
    }

    @Test fun loadingDropsUnusableAndRepeatedEntriesAndTidiesTheRest() {
        val file = newFile()
        file.writeText(
            """[""" +
                """{"route":"GEMINI_HYDROGEN_RELAY","baseUrl":"https://ok.example.com/v1/","modelId":" m "},""" +
                """{"route":"LOCAL_OFFLINE","baseUrl":"https://offline.example.com","modelId":"m"},""" +
                """{"route":"GEMINI_HYDROGEN_RELAY","baseUrl":"https://ok.example.com","modelId":"m"},""" +
                """{"route":"GEMINI_HYDROGEN_RELAY","baseUrl":"https://user:pw@evil.example.com","modelId":"m"},""" +
                """{"route":"GEMINI_HYDROGEN_RELAY","baseUrl":"https://two.example.com","modelId":"n","pinned":true,"label":"  Team  "}""" +
                """]"""
        )

        val loaded = SavedConnectionStore(file).load()

        assertEquals(listOf("https://ok.example.com", "https://two.example.com"), loaded.map { it.baseUrl })
        assertEquals(listOf("m", "n"), loaded.map { it.modelId })
        assertEquals("Team", loaded.last().label)
        assertTrue(loaded.last().pinned)
    }

    @Test fun savingMoreThanTheLimitKeepsTheFirstEntries() {
        val file = newFile()
        val many = (0 until SavedConnections.MAX + 4).map { connection("h$it.example.com", "m", it.toLong()) }
        SavedConnectionStore(file).save(many)

        val loaded = SavedConnectionStore(file).load()

        assertEquals(SavedConnections.MAX, loaded.size)
        assertEquals(many.take(SavedConnections.MAX), loaded)
    }

    @Test fun deleteAllRemovesTheFileAndHalfWrittenCopiesOnly() {
        val file = newFile()
        val store = SavedConnectionStore(file)
        store.save(listOf(connection("a.example.com", "m-a")))
        val dir = file.parentFile!!
        File(dir, "saved_connections.json.tmp").writeText("[")
        File(dir, "saved_connections.json.42.tmp").writeText("[")
        File(dir, "other.json").writeText("[]")

        store.deleteAll()

        assertTrue(store.load().isEmpty())
        assertEquals(listOf("other.json"), dir.list()!!.sorted())
    }
}
