package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.view.View
import android.view.WindowManager
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule

/** Draws every open window from the bottom up, with the dimming Android puts behind a dialog. */
internal fun ComposeContentTestRule.phoneBitmap(): Bitmap {
    waitForIdle()
    val windows = onAllNodes(isRoot()).fetchSemanticsNodes().map { (it.root as ViewRootForTest).view.rootView }
    return runOnIdle {
        val picture = Bitmap.createBitmap(windows.first().width, windows.first().height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        windows.forEachIndexed { index, window ->
            val params = window.layoutParams as? WindowManager.LayoutParams
            var x = 0f
            var y = 0f
            if (index > 0 && params != null) {
                if (params.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0) {
                    canvas.drawColor(AndroidColor.argb((params.dimAmount * 255).toInt(), 0, 0, 0))
                }
                if (params.width == WindowManager.LayoutParams.WRAP_CONTENT) asOnAPhone(window, picture)
                x = (picture.width - window.width) / 2f
                y = (picture.height - window.height) / 2f
            }
            canvas.save()
            canvas.translate(x, y)
            window.draw(canvas)
            canvas.restore()
        }
        picture
    }
}

/** Android first tries a dialog at its preferred width, 320 dp. The test runtime skips that and uses the whole screen. */
private fun asOnAPhone(dialog: View, screen: Bitmap) {
    val app = dialog.context
    @Suppress("DiscouragedApi")
    val preferred = app.resources.getDimensionPixelSize(app.resources.getIdentifier("config_prefDialogWidth", "dimen", "android"))
    dialog.measure(
        View.MeasureSpec.makeMeasureSpec(minOf(preferred, screen.width), View.MeasureSpec.AT_MOST),
        View.MeasureSpec.makeMeasureSpec(screen.height, View.MeasureSpec.AT_MOST)
    )
    dialog.layout(0, 0, dialog.measuredWidth, dialog.measuredHeight)
}
