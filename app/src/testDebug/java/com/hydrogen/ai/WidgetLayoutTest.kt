package com.hydrogen.ai

import android.appwidget.AppWidgetManager
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import com.hydrogen.ai.model.QuickAction
import com.hydrogen.ai.ui.theme.OrbitAccents
import com.hydrogen.ai.ui.theme.OrbitPalettes
import com.hydrogen.ai.ui.theme.OrbitSpacing
import com.hydrogen.ai.ui.theme.OrbitTypography
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Inflate and reapply the actual launcher RemoteViews, including their accessibility actions. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-night-mdpi")
class WidgetLayoutTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val manager get() = AppWidgetManager.getInstance(context)

    private fun create() = shadowOf(manager).createWidget(AskWidgetProvider::class.java, R.layout.widget_ask)

    private fun resize(id: Int, width: Int, rtl: Boolean = false): TextView {
        val options = Bundle().apply { putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width) }
        manager.updateAppWidgetOptions(id, options)
        val root = shadowOf(manager).getViewFor(id) as ViewGroup
        root.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        root.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(50, MeasureSpec.EXACTLY))
        root.layout(0, 0, width, 50)
        val actions = mapOf(
            R.id.widget_ask_bar to R.string.widget_open_chat,
            R.id.widget_ask_photo to R.string.shortcut_photo_long,
            R.id.widget_ask_voice to R.string.shortcut_voice_long
        )
        val bounds = actions.map { (viewId, label) ->
            val view = root.findViewById<View>(viewId)
            assertTrue(view.hasOnClickListeners())
            assertEquals(context.getString(label), view.contentDescription.toString())
            val rect = Rect(0, 0, view.width, view.height)
            root.offsetDescendantRectToMyCoords(view, rect)
            assertTrue("Target too small: $rect", rect.width() >= 48 && rect.height() >= 48)
            assertTrue("Cropped target: $rect", Rect(0, 0, width, 50).contains(rect))
            rect
        }
        for (a in bounds.indices) for (b in a + 1 until bounds.size) {
            assertFalse("Targets overlap", Rect.intersects(bounds[a], bounds[b]))
        }
        val hint = root.findViewById<TextView>(R.id.widget_ask_hint)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, hint.importantForAccessibility)
        if (hint.visibility == View.VISIBLE) {
            val layout = hint.layout
            assertEquals(1, layout.lineCount)
            assertEquals(0, layout.getEllipsisCount(0))
            assertEquals(hint.text.length, layout.getLineEnd(0))
            assertTrue("Clipped hint", layout.getLineWidth(0) <= hint.width + 0.5f)
            assertTrue("Clipped hint", layout.height <= hint.height)
        }
        return hint
    }

    @Test fun narrowWidgetKeepsAllActionsAndRestoresTheHintAfterResizing() {
        val id = create()
        assertEquals(View.INVISIBLE, resize(id, 180).visibility)
        assertEquals(View.VISIBLE, resize(id, 250).visibility)
        assertEquals(View.INVISIBLE, resize(id, 180, rtl = true).visibility)
    }

    @Test fun largeTextUsesTheMarkInsteadOfCuttingOffTheHint() {
        RuntimeEnvironment.setFontScale(2f)
        val id = create()
        assertEquals(View.INVISIBLE, resize(id, 180).visibility)
        assertEquals(View.INVISIBLE, resize(id, 250).visibility)
        assertEquals(View.VISIBLE, resize(id, 480, rtl = true).visibility)
    }

    @Test fun simultaneousWidgetsKeepTheirOwnWidthsAndLaunchActions() {
        val small = create()
        val large = create()
        resize(small, 180)
        resize(large, 320)
        AskWidgetProvider().onUpdate(context, manager, intArrayOf(small, large))
        val compact = shadowOf(manager).getViewFor(small)
        assertEquals(View.INVISIBLE, compact.findViewById<View>(R.id.widget_ask_hint).visibility)
        assertEquals(View.VISIBLE, shadowOf(manager).getViewFor(large)
            .findViewById<View>(R.id.widget_ask_hint).visibility)
        for ((control, action) in mapOf(
            R.id.widget_ask_bar to QuickAction.NEW_CHAT,
            R.id.widget_ask_photo to QuickAction.ASK_PHOTO,
            R.id.widget_ask_voice to QuickAction.VOICE
        )) {
            assertTrue(compact.findViewById<View>(control).performClick())
            ShadowLooper.idleMainLooper()
            val entry = shadowOf(context).nextStartedActivity
            assertEquals(action.intentAction, entry.action)
            assertEquals(ShortcutActivity::class.java.name, entry.component?.className)
        }
    }

    @Test fun launcherDefaultsUseTheSameDarkColorsSpacingAndTypeAsTheApp() {
        val space = OrbitSpacing()
        val palette = OrbitPalettes.Night
        val res = context.resources
        assertEquals(space.touch.value, res.getDimension(R.dimen.orbit_touch), 0f)
        assertEquals(space.s.value, res.getDimension(R.dimen.orbit_space_s), 0f)
        assertEquals(space.xs.value, res.getDimension(R.dimen.orbit_space_xs), 0f)
        assertEquals(space.touch.value / 2f, res.getDimension(R.dimen.orbit_pill_radius), 0f)
        assertEquals(palette.surface.toArgb(), context.getColor(R.color.widget_surface))
        assertEquals(palette.line.toArgb(), context.getColor(R.color.widget_outline))
        assertEquals(OrbitAccents.Default.nightAccent.toArgb(), context.getColor(R.color.orbit_shortcut_accent))
        val hint = resize(create(), 320)
        assertEquals(palette.muted.toArgb(), hint.currentTextColor)
        assertEquals(OrbitTypography.bodyMedium.fontSize.value, hint.textSize, 0.5f)
    }
}
