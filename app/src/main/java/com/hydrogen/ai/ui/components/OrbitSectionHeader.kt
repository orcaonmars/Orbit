package com.hydrogen.ai.ui.components

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.hydrogen.ai.ui.theme.LocalOrbitPalette
import com.hydrogen.ai.ui.theme.OrbitPalettes
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * Reusable section label, using Pagoda's text roles and 24dp top / 8dp bottom rhythm.
 * The heading semantic lets accessibility services navigate sections by heading.
 */
@Composable
fun OrbitSectionHeader(
    label: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = label,
        color = OrbitTheme.colors.muted,
        style = MaterialTheme.typography.labelMedium,
        modifier = modifier
            .semantics { heading() }
            .padding(top = OrbitTheme.space.xxl, bottom = OrbitTheme.space.s)
            .fillMaxWidth(),
    )
}

@Preview(name = "Pagoda section: Paper", showBackground = true)
@Composable
private fun OrbitSectionHeaderPaperPreview() {
    val uiResources = LocalResources.current
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Paper) {
        OrbitSectionHeader(label = uiResources.getString(R.string.ui_recent_conversations))
    }
}

@Preview(name = "Pagoda section: Night", showBackground = true)
@Composable
private fun OrbitSectionHeaderNightPreview() {
    val uiResources = LocalResources.current
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Night) {
        OrbitSectionHeader(label = uiResources.getString(R.string.ui_recent_conversations))
    }
}

@Preview(name = "Pagoda section: large text", showBackground = true, fontScale = 1.5f)
@Composable
private fun OrbitSectionHeaderLargeTextPreview() {
    val uiResources = LocalResources.current
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Paper) {
        OrbitSectionHeader(label = uiResources.getString(R.string.ui_recent_conversations))
    }
}
