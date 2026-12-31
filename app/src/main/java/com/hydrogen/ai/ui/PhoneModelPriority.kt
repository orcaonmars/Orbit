package com.hydrogen.ai.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.hydrogen.ai.model.offline.ModelPriority

/** The picker and catalog deliberately use the same, device-local preference. */
internal class PhoneModelPriorityStore(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("orbit_phone_choices", Context.MODE_PRIVATE)
    private val key = "model_priority"

    fun read(): ModelPriority = ModelPriority.entries.firstOrNull { it.name == prefs.all[key] } ?: ModelPriority.BALANCED

    fun write(priority: ModelPriority) = prefs.edit().putString(key, priority.name).apply()

    fun observe(update: (ModelPriority) -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == key || changed == null) update(read())
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        update(read())
        return { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
}

@Composable
internal fun rememberPhoneModelPriority(): Pair<ModelPriority, (ModelPriority) -> Unit> {
    val ctx = LocalContext.current.applicationContext
    val store = remember(ctx) { PhoneModelPriorityStore(ctx) }
    var value by remember(store) { mutableStateOf(store.read()) }
    DisposableEffect(store) {
        val unregister = store.observe { value = it }
        onDispose(unregister)
    }
    return value to store::write
}
