package com.hydrogen.ai.data

import com.hydrogen.ai.model.Project
import com.hydrogen.ai.model.ProjectFile
import com.hydrogen.ai.model.Projects
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileProjectStoreTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun aMissingFileLoadsAsNoProjects() = runTest {
        val dir = temporaryFolder.newFolder()
        assertTrue(FileProjectStore(dir).load().isEmpty())
        assertFalse(File(dir, "orbit_projects.json").exists())
    }

    @Test fun projectsAreCleanedOnSaveAndComeBackInTheSameOrder() = runTest {
        val dir = temporaryFolder.newFolder()
        val messy = Project(
            id = "p2",
            name = "  My   project  ",
            instructions = " Do X\r\nthen Y ",
            files = listOf(
                ProjectFile(id = "f1", name = "a\"b.txt", text = "hello"),
                ProjectFile(id = "f1", name = "duplicate.txt", text = "again"),
                ProjectFile(id = "f2", name = "blank.txt", text = "   ")
            )
        )
        FileProjectStore(dir).save(listOf(messy, Project(id = "p1", name = "Second")))

        val loaded = FileProjectStore(dir).load()

        assertEquals(listOf("p2", "p1"), loaded.map { it.id })
        val first = loaded.first()
        assertEquals("My project", first.name)
        assertEquals("Do X\nthen Y", first.instructions)
        assertEquals(listOf("f1"), first.files.map { it.id })
        assertEquals("a b.txt", first.files.single().name)
        assertEquals("hello", first.files.single().text)
        assertFalse(first.files.single().truncated)
        assertEquals(Projects.clean(messy), first)
    }

    @Test fun anOverlongFileIsCutAndMarkedTruncated() = runTest {
        val dir = temporaryFolder.newFolder()
        val long = "x".repeat(Projects.MAX_FILE_CHARS + 5)
        FileProjectStore(dir).save(
            listOf(Project(id = "p", name = "Notes", files = listOf(ProjectFile(id = "f", name = "big.txt", text = long))))
        )

        val file = FileProjectStore(dir).load().single().files.single()

        assertEquals(Projects.MAX_FILE_CHARS, file.text.length)
        assertTrue(file.truncated)
    }

    @Test fun loadingKeepsAtMostTheProjectLimit() = runTest {
        val dir = temporaryFolder.newFolder()
        val many = (0 until Projects.MAX_PROJECTS + 5).map { Project(id = "p$it", name = "Project $it") }
        FileProjectStore(dir).save(many)

        val loaded = FileProjectStore(dir).load()

        assertEquals(Projects.MAX_PROJECTS, loaded.size)
        assertEquals("p0", loaded.first().id)
        assertEquals("p${Projects.MAX_PROJECTS - 1}", loaded.last().id)
    }

    @Test fun loadingDropsBlankAndRepeatedIdsAndNamesUntitledProjects() = runTest {
        val dir = temporaryFolder.newFolder()
        File(dir, "orbit_projects.json").writeText(
            """{"version":1,"projects":[""" +
                """{"id":"a","name":"First"},""" +
                """{"id":" ","name":"Blank id"},""" +
                """{"id":"a","name":"Repeated"},""" +
                """{"id":"b","name":"","extra":true}""" +
                """]}"""
        )

        val loaded = FileProjectStore(dir).load()

        assertEquals(listOf("a", "b"), loaded.map { it.id })
        assertEquals(listOf("First", "Untitled project"), loaded.map { it.name })
    }

    @Test fun aDamagedFileLoadsAsNoProjects() = runTest {
        val dir = temporaryFolder.newFolder()
        val file = File(dir, "orbit_projects.json")
        file.writeText("{\"version\":1,\"projects\":[{\"id\":\"a\"")
        assertTrue(FileProjectStore(dir).load().isEmpty())
        file.writeText("[]")
        assertTrue(FileProjectStore(dir).load().isEmpty())
    }

    @Test fun savingNoProjectsRemovesTheFileAndHalfWrittenCopies() = runTest {
        val dir = temporaryFolder.newFolder()
        val store = FileProjectStore(dir)
        store.save(listOf(Project(id = "p", name = "Keep me")))
        File(dir, "orbit_projects.json.tmp").writeText("{")
        File(dir, "orbit_projects.json.987.tmp").writeText("{")
        File(dir, "unrelated.txt").writeText("stay")

        store.save(emptyList())

        assertTrue(store.load().isEmpty())
        assertEquals(listOf("unrelated.txt"), dir.list()!!.sorted())
    }
}
