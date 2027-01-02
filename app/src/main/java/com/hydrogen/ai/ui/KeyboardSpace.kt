package com.hydrogen.ai.ui

import android.os.Build
import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Before Android 11 the keyboard animation is imitated, and Compose can miss the keyboard closing while Pagoda starts,
 * for example when Pagoda is opened from the launcher's search. The space for the keyboard then stays empty.
 * So as long as the two disagree, the insets are asked for again.
 */
@Composable
internal fun KeepKeyboardSpace() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return
    val view = LocalView.current
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    DisposableEffect(view, density, ime) {
        lateinit var space: KeyboardSpace
        val check = Runnable { space.check() }
        space = KeyboardSpace(
            android = { ViewCompat.getRootWindowInsets(view)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom },
            compose = { ime.getBottom(density) },
            ask = { view.requestApplyInsets() },
            checkLater = { view.postDelayed(check, KeyboardSpace.CHECK_MS) }
        )
        val layout = ViewTreeObserver.OnGlobalLayoutListener { space.onLayout() }
        view.viewTreeObserver.addOnGlobalLayoutListener(layout)
        onDispose {
            view.viewTreeObserver.removeOnGlobalLayoutListener(layout)
            view.removeCallbacks(check)
        }
    }
}

internal class KeyboardSpace(
    private val android: () -> Int?,
    private val compose: () -> Int,
    private val ask: () -> Unit,
    private val checkLater: () -> Unit
) {
    private var seen: Int? = null
    private var waiting = false
    private var left = 0

    fun onLayout() {
        val now = android() ?: return
        if (now != seen) { seen = now; left = MAX_ASKS }
        if (now != compose()) scheduleCheck()
    }

    fun check() {
        waiting = false
        val now = android() ?: return
        if (now == compose()) return
        ask()
        scheduleCheck()
    }

    private fun scheduleCheck() {
        if (waiting || left == 0) return
        waiting = true
        left--
        checkLater()
    }

    companion object {
        /** Longer than the imitated animation, which takes 160 ms. */
        const val CHECK_MS = 300L
        const val MAX_ASKS = 20
    }
}
