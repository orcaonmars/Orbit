package com.hydrogen.ai.data

import com.hydrogen.ai.model.MemoryItem
import com.hydrogen.ai.model.UserMemory
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileUserMemoryStoreTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun aFreshFolderLoadsAsEmptyMemoryThatIsSwitchedOn() = runTest {
        val dir = temporaryFolder.newFolder()
        assertEquals(UserMemoryState(items = emptyList(), enabled = true), FileUserMemoryStore(dir).load())
    }

    @Test fun savedNotesComeBackInTheSameOrder() = runTest {
        val dir = temporaryFolder.newFolder()
        val items = listOf(
            MemoryItem("b", "Prefers metric units", 20L),
            MemoryItem("a", "Lives near the coast", 10L, pinned = true)
        )
        FileUserMemoryStore(dir).save(UserMemoryState(items = items, enabled = true))

        val loaded = FileUserMemoryStore(dir).load()

        assertEquals(items, loaded.items)
        assertTrue(loaded.enabled)
        assertFalse(File(dir, "orbit_memory_off").exists())
    }

    @Test fun loadingCleansTextAndDropsBlankOrRepeatedNotes() = runTest {
        val dir = temporaryFolder.newFolder()
        File(dir, "orbit_memory.json").writeText(
            """[""" +
                """{"id":"a","text":"  likes   tea \n","createdAt":1},""" +
                """{"id":"a","text":"repeated id","createdAt":2},""" +
                """{"id":"","text":"no id","createdAt":3},""" +
                """{"id":"b","text":"   ","createdAt":4}""" +
                """]"""
        )

        assertEquals(listOf(MemoryItem("a", "likes tea", 1L)), FileUserMemoryStore(dir).load().items)
    }

    @Test fun overTheLimitTheOldestUnpinnedNoteIsDroppedAndPinnedOnesSurvive() = runTest {
        val dir = temporaryFolder.newFolder()
        val count = UserMemory.MAX_ITEMS + 1
        val items = (0 until count).map { i ->
            MemoryItem("m$i", "note $i", createdAt = (1_000 - i).toLong(), pinned = i == count - 1)
        }
        FileUserMemoryStore(dir).save(UserMemoryState(items = items))

        val loaded = FileUserMemoryStore(dir).load().items

        assertEquals(UserMemory.MAX_ITEMS, loaded.size)
        assertEquals("m0", loaded.first().id)
        assertEquals("m${count - 1}", loaded.last().id)
        assertTrue(loaded.last().pinned)
        assertFalse(loaded.any { it.id == "m${count - 2}" })
    }

    @Test fun aDamagedNotesFileStillHonoursTheOffSwitch() = runTest {
        val dir = temporaryFolder.newFolder()
        File(dir, "orbit_memory.json").writeText("{bad")
        File(dir, "orbit_memory_off").writeText("off")

        assertEquals(UserMemoryState(items = emptyList(), enabled = false), FileUserMemoryStore(dir).load())
    }

    @Test fun clearingNotesWithMemoryOnLeavesNoMemoryFilesBehind() = runTest {
        val dir = temporaryFolder.newFolder()
        val store = FileUserMemoryStore(dir)
        store.save(UserMemoryState(items = listOf(MemoryItem("a", "A note", 1L)), enabled = false))
        assertTrue(File(dir, "orbit_memory_off").exists())
        File(dir, "orbit_memory.json.tmp").writeText("[")
        File(dir, "orbit_memory.json.55.tmp").writeText("[")
        File(dir, "notes.txt").writeText("unrelated")

        store.save(UserMemoryState(items = emptyList(), enabled = true))

        assertEquals(UserMemoryState(items = emptyList(), enabled = true), store.load())
        assertEquals(listOf("notes.txt"), dir.list()!!.sorted())
    }

    @Test fun clearingNotesWithMemoryOffKeepsOnlyTheOffMarker() = runTest {
        val dir = temporaryFolder.newFolder()
        val store = FileUserMemoryStore(dir)
        store.save(UserMemoryState(items = listOf(MemoryItem("a", "A note", 1L)), enabled = true))

        store.save(UserMemoryState(items = emptyList(), enabled = false))

        assertEquals(UserMemoryState(items = emptyList(), enabled = false), FileUserMemoryStore(dir).load())
        assertEquals(listOf("orbit_memory_off"), dir.list()!!.sorted())
    }
}
