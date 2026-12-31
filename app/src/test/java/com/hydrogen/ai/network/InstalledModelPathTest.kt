package com.hydrogen.ai.network

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstalledModelPathTest {
    private val digest = "a".repeat(64) + ".gguf"

    // Delete the symlink itself, never recurse into its target during cleanup.
    private fun withProfileAlias(test: (actual: File, alias: File) -> Unit) {
        val scratch = Files.createTempDirectory("orbit-input-alias")
        val actual = Files.createDirectory(scratch.resolve("profile")).toFile()
        val alias = Files.createSymbolicLink(scratch.resolve("alias"), actual.toPath()).toFile()
        try {
            test(actual, alias)
        } finally {
            Files.deleteIfExists(alias.toPath())
            actual.deleteRecursively()
            Files.deleteIfExists(scratch)
        }
    }

    @Test fun theTrustedRootAliasMapsToTheExactInstalledFile() = withProfileAlias { actual, alias ->
        val installed = File(File(actual, "orbit_models").apply { mkdir() }, digest).apply { writeText("fixture") }
        val requested = File(File(alias, "orbit_models"), digest)
        assertTrue(Files.isSameFile(installed.toPath(), requested.toPath()))
        assertEquals(installed.absolutePath, installedModelPathForEngine(alias, requested.absolutePath))
        assertEquals(installed.absolutePath, installedModelPathForEngine(alias, installed.absolutePath))
    }

    @Test fun anotherDirectoryAndTraversalAreNotNormalized() = withProfileAlias { actual, alias ->
        val unrelated = File(actual, digest).absolutePath
        val traversal = File(alias, "orbit_models/../" + digest).absolutePath
        assertEquals(unrelated, installedModelPathForEngine(alias, unrelated))
        assertEquals(traversal, installedModelPathForEngine(alias, traversal))
    }

    @Test fun aSymlinkAtTheModelLeafIsNeverResolvedToItsTarget() = withProfileAlias { actual, alias ->
        val target = File(actual, "private-fixture").apply { writeText("synthetic") }
        val leaf = File(File(actual, "orbit_models").apply { mkdir() }, digest)
        Files.createSymbolicLink(leaf.toPath(), target.toPath())
        try {
            val requested = File(File(alias, "orbit_models"), digest)
            val translated = File(installedModelPathForEngine(alias, requested.absolutePath))
            assertEquals(leaf.absolutePath, translated.absolutePath)
            assertTrue(Files.isSymbolicLink(translated.toPath()))
            assertNotEquals(target.canonicalPath, translated.absolutePath)
        } finally {
            Files.deleteIfExists(leaf.toPath())
        }
    }
}
