package com.hydrogen.ai.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AttachmentMetadataTest {
    @get:Rule val folder = TemporaryFolder()

    class Photos : ContentProvider() {
        val threads = mutableListOf<Thread>()
        override fun onCreate() = true
        override fun getType(uri: Uri): String {
            threads += Thread.currentThread()
            if (uri.lastPathSegment == "no-type") throw SecurityException("expired permission")
            return "image/jpeg"
        }

        override fun query(
            uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?
        ): MatrixCursor {
            threads += Thread.currentThread()
            if (uri.lastPathSegment == "no-name") throw SecurityException("expired permission")
            return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
                addRow(arrayOf<Any>("original.jpg", 3L))
            }
        }

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    }

    @Test fun revokedPhotoAccessDoesNotCrashOrLeaveCopies() = runBlocking {
        val provider = Robolectric.setupContentProvider(Photos::class.java, "orbit.test.photos")
        val dir = folder.newFolder()
        val storage = LocalAttachmentStorage(dir)
        for (name in listOf("no-name", "no-type")) {
            val result = storage.importContentUri(RuntimeEnvironment.getApplication(), Uri.parse("content://orbit.test.photos/$name"))
            assertTrue(result is AttachmentImportResult.Failure)
            val reason = (result as AttachmentImportResult.Failure).reason
            assertTrue(reason.contains("access"))
            assertFalse(reason.contains("expired permission"))
            assertTrue(dir.listFiles().orEmpty().isEmpty())
        }
        assertFalse(provider.threads.isEmpty())
    }

    @Test fun nameAndTypeAreReadOffTheCallingThreadAndBytesAreCopied() = runBlocking {
        val caller = Thread.currentThread()
        val provider = Robolectric.setupContentProvider(Photos::class.java, "orbit.test.photos")
        val context = RuntimeEnvironment.getApplication()
        val uri = Uri.parse("content://orbit.test.photos/ready")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { byteArrayOf(1, 2, 3).inputStream() }
        val result = LocalAttachmentStorage(folder.newFolder()).importContentUri(context, uri)
        assertTrue(result.toString(), result is AttachmentImportResult.Success)
        val item = (result as AttachmentImportResult.Success).item
        assertEquals("original.jpg", item.displayName)
        assertEquals("image/jpeg", item.mimeType)
        assertEquals(3L, item.sizeBytes)
        assertTrue(provider.threads.size >= 2)
        assertTrue(provider.threads.none { it == caller })
    }
}
