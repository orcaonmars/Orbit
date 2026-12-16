package com.hydrogen.ai

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import com.hydrogen.ai.model.QuickAction
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShortcutActivityTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Test fun shortcutUsesAPrivateSeparateTaskAndForwardsOnlyAReviewableDraftAction() {
        val component = ComponentName(app, ShortcutActivity::class.java)
        @Suppress("DEPRECATION")
        val details = app.packageManager.getActivityInfo(component, 0)
        assertFalse(details.exported)
        // Android normalizes explicitly empty taskAffinity to null.
        assertTrue(details.taskAffinity.isNullOrEmpty())
        for (action in QuickAction.entries) {
            val entry = QuickActionIntents.entry(app, action).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            val controller = Robolectric.buildActivity(ShortcutActivity::class.java, entry).create()
            val activity = controller.get()
            assertTrue(activity.isFinishing)
            val next = shadowOf(activity).nextStartedActivity
            assertEquals(MainActivity::class.java.name, next.component?.className)
            assertTrue(next.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
            assertTrue(next.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
            assertTrue(next.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0)
            assertFalse(next.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0)
            assertNull(next.extras)
            assertEquals(action, QuickActionIntents.take(next))
            assertNull(QuickActionIntents.take(next))
            controller.destroy()
        }
    }

    @Test fun malformedAndRestoredEntryIntentsDoNotForward() {
        val invalid = Robolectric.buildActivity(ShortcutActivity::class.java,
            Intent(app, ShortcutActivity::class.java).setAction(Intent.ACTION_SEND)).create()
        assertTrue(invalid.get().isFinishing)
        assertNull(shadowOf(invalid.get()).nextStartedActivity)
        invalid.destroy()
        val restored = Robolectric.buildActivity(ShortcutActivity::class.java,
            QuickActionIntents.entry(app, QuickAction.VOICE)).create(Bundle())
        assertTrue(restored.get().isFinishing)
        assertNull(shadowOf(restored.get()).nextStartedActivity)
        restored.destroy()
    }

    @Test fun exportedChatCannotBeAskedToOpenTheMicOrCameraWithoutTheShortLivedHandoff() {
        assertNull(QuickActionIntents.take(Intent(QuickAction.VOICE.intentAction)))
        assertNull(QuickActionIntents.take(Intent(QuickAction.ASK_PHOTO.intentAction)))
        val issued = QuickActionIntents.forward(app, QuickAction.VOICE)
        val changed = Intent(issued).setAction(QuickAction.ASK_PHOTO.intentAction)
        assertNull(QuickActionIntents.take(changed))
        assertEquals(QuickAction.VOICE, QuickActionIntents.take(issued))
        val stale = QuickActionIntents.forward(app, QuickAction.ASK_PHOTO)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(16))
        assertNull(QuickActionIntents.take(stale))
        assertEquals(QuickAction.NEW_CHAT, QuickActionIntents.take(Intent(QuickAction.SYSTEM_ASSIST)))
    }
}
