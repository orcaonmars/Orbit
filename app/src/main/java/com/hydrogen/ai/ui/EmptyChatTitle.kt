package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import com.hydrogen.ai.ui.theme.OrbitTheme

/** The time the empty chat shows, in epoch milliseconds. Only the demo captures replace it, with a fixed one. */
internal val LocalNow = staticCompositionLocalOf<() -> Long> { System::currentTimeMillis }

/** The Pagoda mark and one title on every empty chat. [contextTitle] names a temporary chat or a project above it. */
@Composable
internal fun EmptyChatTitle(title: String, contextTitle: String?, heroSize: Dp) {
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val type = OrbitTheme.type
    OrbitMark(heroSize, Modifier.testTag("emptyChatMark"))
    Spacer(Modifier.height(space.m))
    if (contextTitle != null) {
        Text(
            text = contextTitle,
            style = type.labelMedium,
            color = colors.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().semantics { heading() }
        )
        Spacer(Modifier.height(space.xs))
    }
    Text(
        text = title,
        style = type.titleLarge,
        color = colors.text,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().semantics { if (contextTitle == null) heading() }
    )
}
