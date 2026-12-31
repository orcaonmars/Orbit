package com.hydrogen.ai.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hydrogen.ai.model.offline.ModelPriority
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhoneModelPriorityStoreTest {
    @Test fun newInstallUsesBalancedAndOtherScreensReadTheSavedChoice() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("orbit_phone_choices", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val picker = PhoneModelPriorityStore(ctx)
        val catalog = PhoneModelPriorityStore(ctx)
        assertEquals(ModelPriority.BALANCED, picker.read())
        val observed = mutableListOf<ModelPriority>()
        val stop = catalog.observe { observed += it }
        picker.write(ModelPriority.FASTEST)
        assertEquals(ModelPriority.FASTEST, catalog.read())
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(ModelPriority.FASTEST, observed.last())
        stop()
        picker.write(ModelPriority.QUALITY)
        assertEquals(ModelPriority.QUALITY, PhoneModelPriorityStore(ctx).read())
        assertEquals(ModelPriority.FASTEST, observed.last())
        prefs.edit().putString("model_priority", "old choice").commit()
        assertEquals(ModelPriority.BALANCED, PhoneModelPriorityStore(ctx).read())
    }
}
