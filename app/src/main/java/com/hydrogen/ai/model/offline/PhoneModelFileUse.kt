package com.hydrogen.ai.model.offline

import android.content.Context
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** A live load and a file change must not clear each other's durable crash receipt. */
internal object PhoneModelFileUse {
    private val active = ConcurrentHashMap<String, Any>()

    fun claim(digest: String): Closeable? {
        val owner = Any()
        if (active.putIfAbsent(digest, owner) != null) return null
        return Closeable { active.remove(digest, owner) }
    }

    fun clearReceipt(context: Context, digest: String) {
        require(digest.matches(Regex("[0-9a-f]{64}")))
        val receipts = context.getSharedPreferences("orbit_phone_load", Context.MODE_PRIVATE)
        if (!receipts.edit().remove(digest).commit()) throw IOException("Could not clear the load receipt")
    }
}
