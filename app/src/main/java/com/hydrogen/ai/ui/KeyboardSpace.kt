package com.hydrogen.ai.ui

import android.os.Build
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Before Android 11 the keyboard animation is imitated, and Compose can miss the keyboard closing while Orbit starts,
 * for example when Orbit is opened from the launcher's search. The space for the keyboard then stays empty.
 * So the insets are asked for once more after each change, when that animation (160 ms) is over.
 */
internal class KeyboardSpace(private val height: () -> Int, private val askLater: () -> Unit) {
    private var last = 0

    fun onLayout() {
        val now = height()
        if (now == last) return
        last = now
        askLater()
    }

    companion object {
        private const val AFTER_ANIMATION_MS = 300L

        fun watch(view: View, sdk: Int = Build.VERSION.SDK_INT) {
            if (sdk >= Build.VERSION_CODES.R) return
            val ask = Runnable { view.requestApplyInsets() }
            val space = KeyboardSpace(
                height = { ViewCompat.getRootWindowInsets(view)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0 },
                askLater = { view.removeCallbacks(ask); view.postDelayed(ask, AFTER_ANIMATION_MS) }
            )
            view.viewTreeObserver.addOnGlobalLayoutListener { space.onLayout() }
        }
    }
}
