package com.hydrogen.ai.ui.theme

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** Observe once per themed root. Changing accessibility settings also stops custom loops in place. */
@Composable
internal fun rememberOrbitMotion(): OrbitMotionTokens {
    val resolver = LocalContext.current.contentResolver
    val scale = Settings.Global.ANIMATOR_DURATION_SCALE
    fun read() = OrbitMotionTokens(reduced = Settings.Global.getFloat(resolver, scale, 1f) <= 0f)
    var motion by remember(resolver) { mutableStateOf(read()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { motion = read() }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(scale), false, observer)
        motion = read()
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return motion
}
