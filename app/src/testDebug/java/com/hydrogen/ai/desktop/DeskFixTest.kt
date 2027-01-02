package com.hydrogen.ai.desktop

import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class DeskFixTest {
    @get:Rule val folder = TemporaryFolder()
    private val app get() = RuntimeEnvironment.getApplication()

    private fun targets() = app.packageManager.queryIntentActivities(Intent(Intent.ACTION_SEND).setType("image/png").setPackage(app.packageName), 0)
        .map { it.activityInfo.name }
    private fun share(uri: String?, name: String = DeskFix.ENTRY, action: String = Intent.ACTION_SEND) = Intent(action).setType("image/png")
        .setComponent(ComponentName(app.packageName, name)).apply { if (uri != null) putExtra(Intent.EXTRA_STREAM, Uri.parse(uri)) }

    private fun png(width: Int, height: Int): ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
    }.toByteArray()
    private fun read(bytes: ByteArray) = DeskFix.read(app, File(folder.root, "shot.png").apply { writeBytes(bytes) }.toURI().toString())

    @Test fun theShareEntryIsThereOnlyWhileAPcTakesScreenshots() {
        assertTrue(DeskFix.ENTRY !in targets())
        DeskFix.offer(app, true)
        assertTrue(DeskFix.ENTRY in targets())
        DeskFix.offer(app, false)
        assertTrue(DeskFix.ENTRY !in targets())
    }

    @Test fun takesOnePictureFromItsOwnEntryOnly() {
        val picture = "content://media/external/images/1"
        assertEquals(picture, DeskFix.shared(share(picture), app.packageName))
        assertNull(DeskFix.shared(share(picture, "com.hydrogen.ai.MainActivity"), app.packageName))
        assertNull(DeskFix.shared(share(picture, action = Intent.ACTION_SEND_MULTIPLE), app.packageName))
        // Another app must not make Pagoda read its own files.
        assertNull(DeskFix.shared(share("file:///data/data/${app.packageName}/files/key"), app.packageName))
        assertNull(DeskFix.shared(share("content://${app.packageName}.files/key"), app.packageName))
        assertNull(DeskFix.shared(share(null), app.packageName))
        assertNull(DeskFix.shared(null, app.packageName))
    }

    @Test fun drawsThePictureAgainSmallEnoughForThePc() {
        val jpeg = read(png(1440, 3200))!!.jpeg
        assertEquals(listOf(0xFF, 0xD8), jpeg.take(2).map { it.toInt() and 0xFF })
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, it) }
        assertEquals(DeskFix.EDGE, size.outHeight)
        assertTrue(size.outWidth in 700..710)
        assertTrue(jpeg.size <= 2_500_000)
    }

    @Test fun aBusyPictureIsMadeSmallerForMobileData() {
        val random = java.util.Random(7)
        val noisy = Bitmap.createBitmap(900, 1500, Bitmap.Config.ARGB_8888).apply {
            // Blocks keep some of it compressible, like a photo inside a screenshot.
            val row = IntArray(900)
            for (y in 0 until 1500) {
                if (y % 2 == 0) for (x in row.indices) if (x % 2 == 0) row[x] = random.nextInt() or (0xFF shl 24) else row[x] = row[x - 1]
                setPixels(row, 0, 900, 0, y, 900, 1)
            }
        }
        val full = com.hydrogen.ai.data.AndroidImageCodec.encodeJpeg(noisy)!!
        val jpeg = read(ByteArrayOutputStream().also { noisy.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray())!!.jpeg
        assertTrue("${full.size} bytes", full.size > 600_000)
        assertTrue("${jpeg.size} of ${full.size} bytes", jpeg.size < full.size)
    }

    @Test fun aDamagedOrMissingPictureIsRefused() {
        val whole = png(200, 400)
        assertNotNull(read(whole))
        assertNull(read(whole.copyOf(whole.size - 20)))
        assertNull(read("not a picture".toByteArray()))
        assertNull(DeskFix.read(app, File(folder.root, "gone.png").toURI().toString()))
        assertNull(DeskFix.read(app, "content://nobody.example/1"))
    }
}
