package com.hydrogen.ai.data

import com.hydrogen.ai.model.Project
import com.hydrogen.ai.model.Projects
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Where projects (their instructions and file text) are kept. Device-local only. */
interface ProjectStore {
    suspend fun load(): List<Project>
    suspend fun readForDisplay(): List<Project> = load()
    suspend fun save(projects: List<Project>)
}

class InMemoryProjectStore(private var projects: List<Project> = emptyList()) : ProjectStore {
    override suspend fun load(): List<Project> = projects
    override suspend fun save(projects: List<Project>) {
        this.projects = projects
    }
}

/** JSON in [dir]/orbit_projects.json, written through a temp file; no projects removes the file and any half-written copy. */
class FileProjectStore(private val dir: File) : ProjectStore {
    private val file get() = File(dir, "orbit_projects.json")
    private val mutex = Mutex()

    override suspend fun load(): List<Project> = read(strict = false)
    override suspend fun readForDisplay(): List<Project> = read(strict = true)

    private suspend fun read(strict: Boolean): List<Project> = mutex.withLock {
        withContext(Dispatchers.IO) {
            panelSnapshot(file, emptyList(), strict, Projects::decodeOrNull)
        }
    }

    override suspend fun save(projects: List<Project>) = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (projects.isEmpty()) {
                SafeFileReplace.deleteSnapshot(file)
                return@withContext
            }
            SafeFileReplace.writeText(file, Projects.encode(projects))
            Unit
        }
    }
}
