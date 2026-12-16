package com.hydrogen.ai.data

import com.hydrogen.ai.model.Personal
import com.hydrogen.ai.model.PersonalProfile
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Where Settings → Personal is kept. Device-local only. */
interface PersonalStore {
    suspend fun load(): PersonalProfile
    suspend fun readForDisplay(): PersonalProfile = load()
    suspend fun save(profile: PersonalProfile)
}

class InMemoryPersonalStore(private var profile: PersonalProfile = PersonalProfile()) : PersonalStore {
    override suspend fun load(): PersonalProfile = profile
    override suspend fun save(profile: PersonalProfile) {
        this.profile = Personal.clean(profile)
    }
}

/** JSON in [dir]/orbit_personal.json; an empty profile removes the file, and any half-written copy. */
class FilePersonalStore(private val dir: File) : PersonalStore {
    private val file get() = File(dir, "orbit_personal.json")
    private val mutex = Mutex()

    override suspend fun load(): PersonalProfile = read(strict = false)
    override suspend fun readForDisplay(): PersonalProfile = read(strict = true)

    private suspend fun read(strict: Boolean): PersonalProfile = mutex.withLock {
        withContext(Dispatchers.IO) {
            panelSnapshot(file, PersonalProfile(), strict, Personal::decodeOrNull)
        }
    }

    override suspend fun save(profile: PersonalProfile) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val cleaned = Personal.clean(profile)
            if (cleaned.isEmpty) {
                // Also the temp copy a save killed mid-way could leave, so "delete all" leaves nothing of you behind.
                SafeFileReplace.deleteSnapshot(file)
                return@withContext
            }
            SafeFileReplace.writeText(file, Personal.encode(cleaned))
            Unit
        }
    }
}
