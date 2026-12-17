package com.hydrogen.ai.companion

import android.content.SharedPreferences
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A pairing consists of strings, one timestamp and the already encrypted session material. */
internal class PairingRecord(
    private val prefs: SharedPreferences,
    private val fields: Map<String, Any>
) {
    private val before = prefs.all.filterKeys(fields::containsKey)

    private fun write(values: Map<String, *>, keys: Set<String>) {
        val editor = prefs.edit()
        for (key in keys) {
            when (val value = values[key]) {
                null -> editor.remove(key)
                is String -> editor.putString(key, value)
                is Long -> editor.putLong(key, value)
                else -> throw IOException("Invalid PC pairing record")
            }
        }
        if (!editor.commit()) throw IOException("Could not save PC pairing")
    }

    fun save() {
        try {
            write(fields, fields.keys)
        } catch (failure: Exception) {
            // Even a false receipt can have changed the in-process SharedPreferences cache.
            restore()
            throw failure
        }
    }

    fun restore() {
        val current = prefs.all
        // Never roll back an independent address edit or a field just removed by Forget.
        val unchanged = fields.filter { (key, value) -> current[key] == value }.keys
        if (unchanged.isNotEmpty()) write(before, unchanged)
    }
}

/** Hold the slot through main-thread publication or rollback, even if the sheet closes mid-write. */
internal class PairingWrites(private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val slot = Mutex()
    private val removals = AtomicLong()

    fun forget(clear: () -> Unit) {
        removals.incrementAndGet()
        clear()
    }

    suspend fun erase(clear: () -> Unit) = slot.withLock { withContext(io) { clear() } }

    suspend fun replace(
        prepare: () -> PairingRecord,
        clear: () -> Unit,
        publish: () -> Boolean
    ): Boolean = slot.withLock {
        val version = removals.get()
        var applied: PairingRecord? = null
        var accepted = false
        try {
            withContext(io) {
                val candidate = prepare()
                currentCoroutineContext().ensureActive()
                candidate.save()
                // Assign before the dispatcher hop: cancellation can drop a withContext result.
                applied = candidate
            }
            currentCoroutineContext().ensureActive()
            accepted = version == removals.get() && publish()
            accepted
        } finally {
            if (!accepted) withContext(NonCancellable + io) {
                try {
                    applied?.restore()
                } finally {
                    // A synchronous Forget may have raced the worker's commit or rollback.
                    if (version != removals.get()) clear()
                }
            }
        }
    }
}
