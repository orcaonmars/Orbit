package com.hydrogen.ai.data

import com.hydrogen.ai.model.Personal
import com.hydrogen.ai.model.PersonalProfile
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreConcurrencyTest {

    @Test
    fun filePersonalStoreConcurrentSaveAndLoad() = runBlocking {
        val dir = Files.createTempDirectory("personal_store_test").toFile()
        try {
            val backingFile = File(dir, "orbit_personal.json")
            backingFile.writeText("{}")
            val store = FilePersonalStore(dir)
            val jobs = (0 until 32).map { index ->
                async(Dispatchers.Default) {
                    if (index % 2 == 0) {
                        store.save(PersonalProfile())
                    } else {
                        val loaded = store.load()
                        assertEquals(Personal.clean(loaded), loaded)
                    }
                }
            }
            jobs.awaitAll()
            assertFalse(backingFile.exists())
            assertTrue(store.load().isEmpty)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun fileProjectStoreConcurrentSaveAndLoad() = runBlocking {
        val dir = Files.createTempDirectory("project_store_test").toFile()
        try {
            val backingFile = File(dir, "orbit_projects.json")
            backingFile.writeText("[]")
            val store = FileProjectStore(dir)
            val jobs = (0 until 32).map { index ->
                async(Dispatchers.Default) {
                    if (index % 2 == 0) {
                        store.save(emptyList())
                    } else {
                        val loaded = store.load()
                        assertTrue(loaded.isEmpty())
                    }
                }
            }
            jobs.awaitAll()
            assertFalse(backingFile.exists())
            assertTrue(store.load().isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun inMemoryPersonalStoreCleansProfileOnSave() = runBlocking {
        val store = InMemoryPersonalStore()
        val profile = PersonalProfile()
        store.save(profile)
        assertEquals(Personal.clean(profile), store.load())
    }
}
