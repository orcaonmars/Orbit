package com.hydrogen.ai.ui

import com.hydrogen.ai.model.download.ModelDownload
import com.hydrogen.ai.model.download.ModelFileRef
import java.util.UUID

/** Restore the reviewed immutable pair only for the same profile and an existing work ID.
 * A configuration change must never be treated as a fresh tap on Download.
 */
internal data class BrowserTransfer(val plan: ModelDownload, val work: UUID? = null) {
    fun save(profile: String): List<String> {
        val id = work ?: return emptyList()
        val model = plan.model
        return buildList {
            addAll(listOf(profile, id.toString(), model.repo, model.revision, model.path, model.size.toString(),
                model.sha256, plan.licence.orEmpty()))
            plan.vision?.let { addAll(listOf(it.path, it.size.toString(), it.sha256)) }
        }
    }

    companion object {
        fun restore(profile: String, saved: List<String>): BrowserTransfer? {
            if (saved.size !in setOf(8, 11) || saved.first() != profile) return null
            return try {
                val id = UUID.fromString(saved[1])
                require(id.toString() == saved[1])
                fun file(i: Int) = ModelFileRef(saved[2], saved[3], saved[i], saved[i + 1].toLong(), saved[i + 2])
                val extra = if (saved.size == 11) file(8) else null
                BrowserTransfer(ModelDownload(file(4), saved[7].ifEmpty { null }, extra), id)
            } catch (_: IllegalArgumentException) { null }
        }
    }
}
