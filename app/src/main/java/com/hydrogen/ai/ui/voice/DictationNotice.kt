package com.hydrogen.ai.ui.voice

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * A short note above the composer when dictation stopped early or changed how it listens. [onKeepTalking] starts a
 * new dictation that adds to what is already in the message box; it is null for a note that needs no action.
 */
internal class DictationNotice(val message: String, val onKeepTalking: (() -> Unit)?, val onDismiss: () -> Unit)

@Composable
internal fun DictationNoticeRow(notice: DictationNotice, modifier: Modifier = Modifier) {
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    Column(
        modifier
            .fillMaxWidth()
            .background(colors.surface2, OrbitTheme.shapes.m)
            .padding(start = space.m, end = space.xs, top = space.s)
    ) {
        Text(
            notice.message,
            Modifier.fillMaxWidth().padding(end = space.s).semantics { liveRegion = LiveRegionMode.Polite },
            color = colors.text,
            style = OrbitTheme.type.bodySmall
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = notice.onDismiss) {
                Text(stringResource(R.string.dictation_dismiss_notice), color = colors.muted, style = OrbitTheme.type.labelLarge)
            }
            notice.onKeepTalking?.let { keepTalking ->
                TextButton(onClick = keepTalking) {
                    Text(stringResource(R.string.dictation_keep_talking), color = colors.accent, style = OrbitTheme.type.labelLarge)
                }
            }
        }
    }
}
