package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.components.OrbitNotices
import kotlinx.coroutines.delay

/** A copy answers where it was asked for: the button shows a check for a moment. Only a failure needs a notice. */
@Stable
internal class CopyMark {
    internal var at by mutableLongStateOf(0L)
    val on: Boolean get() = at != 0L

    fun after(copied: Boolean) {
        at = if (copied) System.nanoTime().coerceAtLeast(1L) else 0L
        if (!copied) OrbitNotices.show(R.string.markdown_copy_failed)
    }
}

@Composable
internal fun rememberCopyMark(key: Any? = null): CopyMark {
    val mark = remember(key) { CopyMark() }
    LaunchedEffect(mark, mark.at) {
        if (mark.on) {
            delay(COPIED_MS)
            mark.at = 0L
        }
    }
    return mark
}

/** Copy in a menu. The row says "Copied" before [CloseAfterCopy] closes the menu. */
@Composable
internal fun CopyMenuItem(copied: Boolean, onCopy: () -> Unit) = OrbitMenuItem(
    text = { Text(stringResource(if (copied) R.string.reply_code_copied else R.string.reply_code_copy)) },
    leadingIcon = { Icon(if (copied) OrbitIcons.Check else OrbitIcons.Copy, contentDescription = null) },
    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    onClick = onCopy
)

/** Closes a menu shortly after its Copy row turned into a check. */
@Composable
internal fun CloseAfterCopy(copied: Boolean, onClose: () -> Unit) {
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_MENU_MS)
            onClose()
        }
    }
}

private const val COPIED_MS = 1_500L
private const val COPIED_MENU_MS = 700L
