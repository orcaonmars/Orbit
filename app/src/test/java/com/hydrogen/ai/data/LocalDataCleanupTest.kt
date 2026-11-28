package com.hydrogen.ai.data

import java.io.File
import java.io.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalDataCleanupTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun removesSnapshotsTempCopiesAndAllKnownPrivateCaches() {
        val files = temporaryFolder.newFolder("files")
        val cache = temporaryFolder.newFolder("cache")
        val targets = listOf(
            File(files, "hydrogen_connections.json"),
            File(files, "hydrogen_connections.json.copy.tmp"),
            File(files, "hydrogen_prompts.json"),
            File(files, "hydrogen_personas.json"),
            File(files, "hydrogen_attachments/photo.png"),
            File(cache, "camera/photo.jpg"),
            File(cache, "documents/export.pdf"),
            File(cache, "orbit_grids/nested/grid.png")
        )
        targets.forEach { it.parentFile!!.mkdirs(); it.writeText("private") }
        val notOwned = File(cache, "unrelated.txt").apply { writeText("keep") }
        LocalDataCleanup.deleteScreenFiles(files, cache)
        targets.forEach { assertFalse(it.exists()) }
        assertTrue(notOwned.exists())
    }

    @Test fun reportsFailureAndStillAttemptsOtherRemovals() {
        val files = temporaryFolder.newFolder("files")
        val cache = temporaryFolder.newFolder("cache")
        val blocked = File(files, "hydrogen_connections.json").apply { mkdirs() }
        File(blocked, "cannot-delete-nonempty-dir").writeText("keep")
        val prompt = File(files, "hydrogen_prompts.json").apply { writeText("private") }
        val pdf = File(cache, "documents/export.pdf").apply { parentFile!!.mkdirs(); writeText("private") }
        var failure = false
        try { LocalDataCleanup.deleteScreenFiles(files, cache) } catch (_: IOException) { failure = true }
        assertTrue(failure)
        assertFalse(prompt.exists())
        assertFalse(pdf.exists())
    }
}
