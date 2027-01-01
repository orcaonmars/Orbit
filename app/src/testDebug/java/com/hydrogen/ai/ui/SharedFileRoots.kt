package com.hydrogen.ai.ui

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.io.File

/**
 * FileProvider keeps its folders for the life of the process, but every Robolectric test gets new ones. Without this,
 * the second test in a run that shares a file is told its folder is not allowed.
 */
internal fun forgetSharedFileRoots() {
    val cache = FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null) as MutableMap<*, *>
    synchronized(cache) { cache.clear() }
}

/**
 * AndroidX compares the canonical file name with the configured root followed by a slash.
 * On Windows, keep the actual root and give just its descendants Android separators.
 * FileProvider still loads the manifest, checks the root and builds the URI.
 */
@Implements(FileProvider::class, isInAndroidSdk = false)
class SharedFilePaths {
    companion object {
        @JvmStatic
        @Implementation
        fun getUriForFile(context: Context, authority: String, file: File): Uri {
            val source = if (File.separatorChar == '/') file else object : File(file.path) {
                override fun getCanonicalPath(): String {
                    val path = super.getCanonicalPath()
                    val root = File(context.cacheDir, "documents").canonicalPath
                    if (!path.startsWith(root + File.separator)) return path
                    return root + path.substring(root.length).replace(File.separatorChar, '/')
                }
            }
            return Shadow.directlyOn(
                FileProvider::class.java, "getUriForFile",
                ClassParameter.from(Context::class.java, context),
                ClassParameter.from(String::class.java, authority),
                ClassParameter.from(File::class.java, source)
            )
        }
    }
}
