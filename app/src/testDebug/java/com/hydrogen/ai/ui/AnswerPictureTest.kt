package com.hydrogen.ai.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.ui.math.MathDrawings
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** An answer shared as an image. With ORBIT_CAPTURE_DIR set the pictures are kept in its `answer` folder. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
class AnswerPictureTest {
    @get:Rule val compose = createNamedComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()
    private val shared get() = File(app.cacheDir, "documents/shared-chats").listFiles().orEmpty()
    private val usual = MathDrawings.mainThreadNanos

    @Before fun newFolders() = forgetSharedFileRoots()
    @Before fun drawFormulasAtOnce() { MathDrawings.mainThreadNanos = Long.MAX_VALUE / 4 }
    @After fun restore() { MathDrawings.mainThreadNanos = usual }

    private fun message(content: String, status: MessageStatus = MessageStatus.COMPLETED, role: MessageRole = MessageRole.ASSISTANT) =
        ChatMessage("answer", "turn", role, content, 1L, "Demo Model", status = status)

    private fun drawWindows() {
        val views = compose.onAllNodes(isRoot()).fetchSemanticsNodes().map { (it.root as ViewRootForTest).view.rootView }
        compose.runOnIdle {
            views.forEach { view ->
                val screen = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(screen))
                keep(screen, "preview")
            }
        }
    }

    private fun keep(picture: Bitmap, name: String) {
        val root = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it) }
            ?: File("../ci-results").takeIf { it.isDirectory && name != "preview" } ?: return
        val folder = File(root, "answer").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { check(picture.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    /** Taps the button and returns the picture that goes to the share sheet, or null when there is none. */
    private fun share(markdown: String, dark: Boolean): Bitmap? {
        val taken = AtomicReference<Bitmap>()
        var closed = false
        compose.setContent {
            HydrogenAITheme(darkTheme = dark) {
                AnswerPictureDialog(markdown, prepare = { _, picture -> taken.set(picture); Intent(Intent.ACTION_SEND) }) { closed = true }
            }
        }
        compose.waitForIdle()
        assertNull("Opening the preview shares nothing", taken.get())
        if (markdown == ANSWER) {
            compose.onNodeWithText("print(total)", substring = true).assertExists()
            compose.onNodeWithText("Pagoda").assertExists()
        }
        compose.onNodeWithText("Share image").assertIsDisplayed().performClick()
        val end = System.nanoTime() + 60_000_000_000L
        while (!closed && compose.onAllNodesWithText(TOO_LONG).fetchSemanticsNodes().isEmpty() && System.nanoTime() < end) {
            compose.waitForIdle()
            if (taken.get() == null) drawWindows()
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        assertEquals("The preview closes only after sharing", taken.get() != null, closed)
        if (closed) assertEquals(Intent.ACTION_CHOOSER, shadowOf(app).nextStartedActivity.action)
        return taken.get()
    }

    @Config(shadows = [SharedFilePaths::class])
    @Test fun onlyThePictureIsHandedOverAndOnlyToRead() {
        val send = AnswerPicture.prepare(app, Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888))
        assertEquals("image/png", send.type)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, send.flags)
        assertNull(send.getStringExtra(Intent.EXTRA_TEXT))
        val uri = requireNotNull(send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals(uri, send.clipData?.getItemAt(0)?.uri)
        assertEquals(app.packageName + ".fileprovider", uri.authority)
        val file = shared.single()
        assertEquals(listOf("documents", "shared-chats", file.name), uri.pathSegments)
        // Native decoding can keep the file open on Windows until the bitmap is collected.
        val bytes = file.readBytes()
        val saved = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        try {
            assertEquals(4, saved.width)
            assertEquals(3, saved.height)
        } finally {
            saved.recycle()
        }
        ChatShare.clearOld(app, file.lastModified() + 25L * 60 * 60 * 1000)
        assertEquals(0, shared.size)
    }

    /** Columns at the right edge, inside the page's margin, that hold anything but the page color. */
    private fun inkInRightMargin(picture: Bitmap): Int {
        val page = picture.getPixel(1, 1)
        return (picture.width - 24 until picture.width).count { x -> (0 until picture.height).any { picture.getPixel(x, it) != page } }
    }

    @Test fun theWholeAnswerIsInThePictureThoughOnlyPartIsOnScreen() {
        val picture = requireNotNull(share(ANSWER, dark = true))
        keep(picture, "answer-dark")
        assertTrue("Taller than the screen: ${picture.height}", picture.height > 1280)
        assertEquals("Nothing runs into the margin", 0, inkInRightMargin(picture))
        val page = picture.getPixel(1, 1)
        assertEquals(255, Color.alpha(page))
        assertTrue("The last lines are drawn", (picture.height - 120 until picture.height).any { y ->
            (0 until picture.width).any { picture.getPixel(it, y) != page }
        })
    }

    @Test fun thePictureFollowsTheTheme() {
        val picture = requireNotNull(share(ANSWER, dark = false))
        keep(picture, "answer-light")
        assertTrue(Color.luminance(picture.getPixel(1, 1)) > 0.8f)
    }

    @Test fun largerTextFitsTheDarkPicture() = shareWithLargerText(dark = true)

    @Test fun largerTextFitsTheLightPicture() = shareWithLargerText(dark = false)

    private fun shareWithLargerText(dark: Boolean) {
        RuntimeEnvironment.setFontScale(1.3f)
        val picture = requireNotNull(share(ANSWER, dark))
        val theme = if (dark) "dark" else "light"
        keep(picture, "answer-$theme-1.3")
        assertTrue(picture.height > 1280)
        assertEquals("Code stays inside the margin", 0, inkInRightMargin(picture))
        val page = picture.getPixel(1, 1)
        assertEquals(255, Color.alpha(page))
        assertEquals(dark, Color.luminance(page) < 0.5f)
        assertTrue("The footer is drawn", (picture.height - 120 until picture.height).any { y ->
            (0 until picture.width).any { picture.getPixel(it, y) != page }
        })
    }

    @Test fun anAnswerTooLongForOnePictureSaysSo() {
        assertNull(share("A line of the answer.\n\n".repeat(1_500), dark = true))
        // Said in the preview itself, which stays open.
        compose.onNodeWithText(TOO_LONG).assertIsDisplayed()
    }

    @Test fun onlyAFinishedSavedAnswerCanBeAPicture() {
        assertEquals("Hello", AnswerPicture.markdown(message("Hello"), temporaryChat = false))
        assertNull("A temporary chat never becomes a file", AnswerPicture.markdown(message("Hello"), temporaryChat = true))
        assertNull(AnswerPicture.markdown(message("Hel", MessageStatus.STREAMING), temporaryChat = false))
        assertNull(AnswerPicture.markdown(message("Hello", role = MessageRole.USER), temporaryChat = false))
        assertNull(AnswerPicture.markdown(message("  "), temporaryChat = false))
        assertEquals("Here it is.\n\n# Notes", AnswerPicture.markdown(
            message("Here it is.\n<pdf title=\"Notes\">\n# Notes\n</pdf>"), temporaryChat = false))
    }

    @Test fun aLongPictureShrinksUntilItWouldBeHardToRead() {
        assertEquals(1f, AnswerPicture.scale(1080, 10_000))
        val shrunk = requireNotNull(AnswerPicture.scale(1080, 40_000))
        assertTrue(shrunk in 0.5f..0.99f)
        assertTrue(1080L * 40_000 * shrunk * shrunk <= 16_000_000 * 1.001)
        assertNull(AnswerPicture.scale(1080, 80_000))
        assertNull(AnswerPicture.scale(0, 100))
        assertNotNull(AnswerPicture.scale(1, 1))
        assertNotEquals(1f, AnswerPicture.scale(1080, 20_000))
    }

    @Test fun aWideTableNarrowsOnlyAsFarAsItsWordsAllow() {
        val widths = listOf(100.dp, 200.dp)
        assertEquals("On screen nothing gives", widths, squeezedColumns(widths, widths, 150.dp))
        assertEquals("Enough room", widths, squeezedColumns(widths, listOf(50.dp, 50.dp), 300.dp))
        assertEquals(listOf(75.dp, 125.dp), squeezedColumns(widths, listOf(50.dp, 50.dp), 200.dp))
        assertEquals("The rest is shrunk", listOf(60.dp, 90.dp), squeezedColumns(widths, listOf(60.dp, 90.dp), 100.dp))
    }

    private companion object {
        const val TOO_LONG = "This reply is too long for one image. Share it as text instead."
        val ANSWER = """
            ## Two ways to total it

            Use **sum** when the readings fit in memory, and see [the guide](https://example.com/guide).

            ```python
            total = sum(reading.value for reading in readings if reading.station == "ridge" and reading.valid)
            print(total)
            ```

            | Station | Morning reading | Evening reading | Checked by | Notes from the field |
            | --- | ---: | ---: | --- | --- |
            | Ridge | 12.4 | 13.1 | North team | Wind from the west after noon |
            | Valley | 9.8 | 10.2 | South team | Sensor cleaned |

            The mean of all of them:

            ${'$'}${'$'}\bar{x} = \frac{x_1 + x_2 + x_3 + x_4 + x_5 + x_6 + x_7 + x_8 + x_9 + x_{10} + x_{11} + x_{12}}{12} = \frac{1}{12}\sum_{i=1}^{12} x_i${'$'}${'$'}

            > Check the units before you compare stations.

            1. Read the file once.
            2. Skip rows without a station.
            3. Round only at the end.
        """.trimIndent()
    }
}
