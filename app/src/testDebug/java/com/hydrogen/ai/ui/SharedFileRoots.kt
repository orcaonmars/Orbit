package com.hydrogen.ai.ui

import androidx.core.content.FileProvider

/**
 * FileProvider keeps its folders for the life of the process, but every Robolectric test gets new ones. Without this,
 * the second test in a run that shares a file is told its folder is not allowed.
 */
internal fun forgetSharedFileRoots() {
    val cache = FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null) as MutableMap<*, *>
    synchronized(cache) { cache.clear() }
}
