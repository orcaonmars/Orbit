package com.hydrogen.ai.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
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
import org.robolectric.annotation.Config

internal fun picked(n: Int): Uri = Uri.parse("content://orbit.test.shelf/$n")

internal class ShelfPictures : ContentProvider() {
    val reads = mutableListOf<Uri>()
    val threads = mutableSetOf<Thread>()
    var changed = false
    var denied = false

    override fun onCreate() = true
    override fun getType(uri: Uri): String {
        threads += Thread.currentThread()
        return if (uri.lastPathSegment == "10") "video/mp4" else "image/png"
    }

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?
    ): MatrixCursor {
        threads += Thread.currentThread()
        reads += uri
        check(selection == null && selectionArgs == null && sortOrder == null)
        val id = uri.lastPathSegment!!.toInt()
        if (id == 7 || denied) throw SecurityException("private path")
        val name = when (id) {
            8 -> "Camera.png"
            9 -> "截屏.png"
            13 -> "1000013.png"
            else -> "Screenshot_$id.png"
        }
        val date = if (id == 6) null else id.toLong() + if (changed) 10 else 0
        val bytes = if (id == 11) LocalAttachmentStorage.DEFAULT_MAX_PERSIST_BYTES + 1 else 12L
        return MatrixCursor(arrayOf(MediaStore.Images.ImageColumns.DATE_TAKEN, OpenableColumns.DISPLAY_NAME,
            OpenableColumns.SIZE)).apply {
            addRow(arrayOf<Any?>(date, name, bytes))
            if (id == 12) addRow(arrayOf<Any?>(date, name, bytes))
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SelectedScreenshotsTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun selectionIsLocalDistinctChronologicalAndStrictlyNewerThanTheCutoff() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val provider = Robolectric.setupContentProvider(ShelfPictures::class.java, "orbit.test.shelf")
        val caller = Thread.currentThread()
        val chosen = listOf(5, 4, 2, 1, 3, 4, 3).map(::picked)
        val batch = recentScreenshots(app, chosen, since = 2, now = 4)
        assertEquals(listOf(picked(3), picked(4)), batch.shots.map { it.uri })
        assertEquals(chosen.distinct(), provider.reads)
        assertTrue(provider.threads.none { it === caller })
        val empty = recentScreenshots(app, listOf(picked(2)), since = 2, now = 4)
        assertTrue(empty.shots.isEmpty())
        assertEquals("No recent screenshots in your selection.", empty.notice)
    }

    @Test fun inaccessibleUndatedPrivateAmbiguousOversizedAndOtherMediaStayOffTheShelf() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val provider = Robolectric.setupContentProvider(ShelfPictures::class.java, "orbit.test.shelf")
        val internalUri = Uri.parse("content://" + app.packageName + ".fileprovider/1")
        val chosen = (6..13).map(::picked) + internalUri + Uri.parse("file:///not-a-pick")
        val batch = recentScreenshots(app, chosen, since = 2, now = 20)
        assertEquals(listOf(picked(9)), batch.shots.map { it.uri })
        assertFalse(batch.notice.orEmpty().contains("private"))
        assertEquals(listOf(6, 7, 8, 9, 11, 12, 13).map(::picked), provider.reads)
    }

    @Test fun aSystemPickerCanHideTheOriginalFileNameBehindANumericId() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        Robolectric.setupContentProvider(ShelfPictures::class.java, MediaStore.AUTHORITY)
        val uri = Uri.parse("content://media/picker/0/local/media/13")
        assertEquals(uri, recentScreenshots(app, listOf(uri), 0, 14).shots.single().uri)
    }

    @Test fun oversizedFallbackDoesNotQueryOrSilentlyStageAPrefix() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val provider = Robolectric.setupContentProvider(ShelfPictures::class.java, "orbit.test.shelf")
        val batch = recentScreenshots(app, List(SCREENSHOT_LIMIT + 1, ::picked), 0, Long.MAX_VALUE)
        assertTrue(batch.shots.isEmpty())
        assertTrue(batch.notice.orEmpty().contains(SCREENSHOT_LIMIT.toString()))
        assertTrue(provider.reads.isEmpty())
    }

    @Test fun revokedOrChangedBetweenPreviewAndAddLeavesNoDraftFile() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val provider = Robolectric.setupContentProvider(ShelfPictures::class.java, "orbit.test.shelf")
        val source = recentScreenshots(app, listOf(picked(2)), 0, 4).shots.single()
        val files = folder.newFolder()
        val storage = LocalAttachmentStorage(files)
        provider.changed = true
        assertTrue(storage.importScreenshot(app, source, 1) is AttachmentImportResult.Failure)
        provider.changed = false
        provider.denied = true
        val failure = storage.importScreenshot(app, source, 1) as AttachmentImportResult.Failure
        assertFalse(failure.reason.contains("private"))
        assertTrue(files.listFiles().orEmpty().isEmpty())
    }
}
