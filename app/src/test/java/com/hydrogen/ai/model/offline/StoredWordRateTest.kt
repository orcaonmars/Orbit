package com.hydrogen.ai.model.offline

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoredWordRateTest {
    @get:Rule val tmp = TemporaryFolder()
    private val digest = "1f".repeat(32)
    private val entry = InstalledModel("demo/model", "a.gguf", digest, 3, "MIT", "Q4", 100, measuredSpeed = 14.0)

    @Test fun newSpeedDoesNotInvalidateRemovalOfTheSameReviewedFile() {
        val store = ModelStore(tmp.root)
        store.put(entry)
        val bytes = File(File(tmp.root, ModelStore.FOLDER), "$digest.gguf").also { it.writeText("abc") }
        assertTrue(store.recordWordsPerSecond(digest, 5.0))
        assertFalse(store.remove(entry.copy(repo = "different/repo")))
        assertTrue(store.remove(entry))
        assertFalse(bytes.exists())
        assertFalse(store.recordWordsPerSecond(digest, 4.0))
        assertTrue(store.list().isEmpty())
    }

    @Test fun oldTokenRatesStaySeparateAndTheExactDigestSurvivesReopen() {
        val store = ModelStore(tmp.root)
        store.put(entry)
        val other = entry.copy(sha256 = "bc".repeat(32))
        store.put(other)
        val bytes = File(File(tmp.root, ModelStore.FOLDER), "$digest.gguf").also { it.writeText("abc") }
        assertEquals(listOf(entry to bytes), store.availableFiles())
        assertNull(store.list().first().measuredWordsPerSecond)
        assertTrue(store.recordWordsPerSecond(digest, 6.5))
        val records = ModelStore(tmp.root).list()
        assertEquals(listOf(entry.copy(measuredWordsPerSecond = 6.5), other), records)
        store.put(entry.copy(licence = "updated"))
        assertEquals(6.5, store.available().single().measuredWordsPerSecond!!, 0.0)
        assertTrue(bytes.delete())
        assertFalse(store.recordWordsPerSecond(digest, 10.0))
        assertFalse(store.recordWordsPerSecond("a".repeat(64), 10.0))
        assertEquals(6.5, store.list().find { it.sha256 == digest }!!.measuredWordsPerSecond!!, 0.0)
        for (bad in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) { store.recordWordsPerSecond(digest, bad) }
        }
    }
}
