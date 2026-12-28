package com.hydrogen.ai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.orbitLift
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * Every bottom sheet: the raised surface, 20 dp top corners with a hairline, a small handle, and room for
 * [OrbitNotices]. It opens in full, so nothing hides under the edge.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrbitSheet(
    onDismiss: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    properties: ModalBottomSheetProperties = ModalBottomSheetProperties(),
    content: @Composable () -> Unit
) {
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val insets = BottomSheetDefaults.windowInsets
    val handle = LocalResources.current.getString(R.string.sheet_handle)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.orbitLift(),
        sheetState = sheetState,
        shape = OrbitTheme.shapes.sheet,
        containerColor = colors.raised,
        contentColor = colors.text,
        tonalElevation = 0.dp,
        scrimColor = colors.scrim,
        properties = properties,
        // Applied below instead, so the hairline stays on the sheet's own edge under a status bar.
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        dragHandle = {
            Box(
                Modifier.fillMaxWidth().topHairline(colors.line).windowInsetsPadding(insets.only(WindowInsetsSides.Top))
                    .semantics { contentDescription = handle },
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.padding(vertical = space.m).size(width = 32.dp, height = 4.dp)
                    .background(colors.line, OrbitTheme.shapes.pill))
            }
        }
    ) {
        OrbitNoticesOver(Modifier.windowInsetsPadding(insets.only(WindowInsetsSides.Bottom))) { content() }
    }
}

/** One line that follows the 20 dp corners of a sheet's top edge. */
private fun Modifier.topHairline(color: Color) = drawBehind {
    val half = 0.5.dp.toPx()
    val corner = 40.dp.toPx() - 2 * half
    val end = size.width - half
    drawPath(Path().apply {
        moveTo(half, 20.dp.toPx())
        arcTo(Rect(half, half, half + corner, half + corner), 180f, 90f, false)
        arcTo(Rect(end - corner, half, end, half + corner), 270f, 90f, false)
    }, color, style = Stroke(1.dp.toPx()))
}
