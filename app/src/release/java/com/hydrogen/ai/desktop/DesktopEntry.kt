package com.hydrogen.ai.desktop

import android.content.Context
import androidx.compose.runtime.Composable

/** Phone link is excluded until the published desktop protocol has physical-device verification. */
@Suppress("UNUSED_PARAMETER")
internal object DesktopEntry {
    const val enabled = false
    fun forget(context: Context) = Unit
    @Composable fun Panel(onClose: () -> Unit) = Unit
}
