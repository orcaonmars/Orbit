package com.hydrogen.ai.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.R
import com.hydrogen.ai.model.offline.FitVerdict
import com.hydrogen.ai.model.offline.PhoneModelRating
import com.hydrogen.ai.ui.components.PhoneModelRatingLines
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitDivider
import com.hydrogen.ai.ui.components.OrbitListRow
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The file identifier belongs to the reviewed revision. Estimates are localized by the caller. */
internal data class BrowserFile(
    val filename: String,
    val label: String,
    val bytes: Long,
    val fit: String,
    val speed: String,
    val allowed: Boolean,
    val rating: PhoneModelRating? = null
) {
    val selectable get() = allowed && bytes > 0 && filename.isNotBlank()
}

internal sealed interface BrowserFiles {
    data object Gated : BrowserFiles
    data object Unavailable : BrowserFiles
    data class Available(
        val revision: String,
        val licence: String?,
        val licencePage: URI,
        val variants: List<BrowserFile>,
        val projectors: List<BrowserFile>,
        val checkFit: ((BrowserFile, BrowserFile?) -> FitVerdict?)? = null,
        val onDownload: (variant: BrowserFile, projector: BrowserFile?) -> Unit
    ) : BrowserFiles
}

private const val USUAL = "Q4_K_M"
private data class FitReview(val verdict: FitVerdict?)

@Composable
internal fun ModelFilePicker(repo: String, files: BrowserFiles, openPage: (URI) -> Unit, onBack: () -> Unit) {
    val space = OrbitTheme.space
    if (files !is BrowserFiles.Available) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(space.m)) {
            ModelHeading(repo)
            val message = if (files == BrowserFiles.Gated) R.string.hub_browser_gated else R.string.hub_browser_unavailable
            OrbitProblem(stringResource(message), warning = true)
            BrowseOtherModels(onBack)
        }
        return
    }

    // A path must resolve to one file in this revision, including across add-ons.
    val paths = remember(files) { (files.variants + files.projectors).groupingBy { it.filename }.eachCount() }
    val variants = remember(files) { files.variants.filter { paths[it.filename] == 1 } }
    val projectors = remember(files) { files.projectors.filter { paths[it.filename] == 1 } }
    val labels = remember(files) { (variants + projectors).groupingBy { it.label }.eachCount() }
    val preferred = variants.firstOrNull { it.selectable && it.label == USUAL } ?: variants.firstOrNull { it.selectable }
    var choice by rememberSaveable(repo, files.revision) { mutableStateOf(preferred?.filename) }
    var extra by rememberSaveable(repo, files.revision) { mutableStateOf<String?>(null) }
    val selected = variants.singleOrNull { it.selectable && it.filename == choice }
    val projector = projectors.singleOrNull { it.selectable && it.filename == extra }
    var reviewed by remember(files, selected, projector) { mutableStateOf<FitReview?>(null) }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // On short screens, keep the actions in the list so they cannot cover the file choices.
        val rows = if (files.checkFit != null) 10 else 7
        val pin = maxHeight >= space.row * rows && LocalDensity.current.fontScale <= 1.5f
        Column {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = space.l),
                verticalArrangement = Arrangement.spacedBy(space.m)
            ) {
                item { ModelHeading(repo) }
                if (variants.isNotEmpty()) item {
                    Text(stringResource(R.string.hub_browser_variants), style = OrbitTheme.type.labelMedium,
                        color = OrbitTheme.colors.muted)
                }
                items(variants, key = { it.filename }) { file ->
                    val row = if (file == selected && reviewed != null) {
                        file.copy(fit = stringResource(fitCopy(reviewed?.verdict)))
                    } else file
                    FileRow(row, file == selected, labels[file.label] != 1, usual = file.label == USUAL) {
                        choice = file.filename
                    }
                }
                if (selected == null) {
                    item { OrbitProblem(stringResource(R.string.hub_browser_no_files), warning = true) }
                    item { BrowseOtherModels(onBack) }
                    return@LazyColumn
                }
                if (projectors.isNotEmpty()) {
                    item { OrbitDivider() }
                    item {
                        Text(stringResource(R.string.hub_browser_vision), Modifier.semantics { heading() },
                            style = OrbitTheme.type.titleSmall)
                    }
                    item {
                        Text(stringResource(R.string.hub_browser_vision_hint), color = OrbitTheme.colors.muted,
                            style = OrbitTheme.type.bodySmall)
                    }
                    items(projectors, key = { it.filename }) { file ->
                        FileRow(file, file == projector, labels[file.label] != 1) {
                            extra = if (extra == file.filename) null else file.filename
                        }
                    }
                }
                if (!pin) item { DownloadReview(files, selected, projector, openPage, reviewed) { reviewed = it } }
            }
            if (pin && selected != null) DownloadReview(files, selected, projector, openPage, reviewed) { reviewed = it }
        }
    }
}

@Composable
private fun ModelHeading(repo: String) {
    Text(repo, Modifier.semantics { heading() }, style = OrbitTheme.type.titleMedium)
}

@Composable
private fun DownloadReview(
    files: BrowserFiles.Available,
    selected: BrowserFile,
    projector: BrowserFile?,
    openPage: (URI) -> Unit,
    reviewed: FitReview?,
    onReview: (FitReview) -> Unit
) {
    val licence = files.licence?.takeIf { it.isNotBlank() }
    val extra = projector?.bytes ?: 0
    if (selected.bytes > Long.MAX_VALUE - extra) return
    val total = selected.bytes + extra
    Column(Modifier.fillMaxWidth().padding(bottom = OrbitTheme.space.m),
        verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
        OrbitDivider()
        OrbitButton(
            text = if (licence == null) stringResource(R.string.hub_browser_licence_check)
                else stringResource(R.string.hub_browser_licence, licence),
            onClick = { openPage(files.licencePage) },
            modifier = Modifier.fillMaxWidth(), style = OrbitButtonStyle.Ghost
        )
        key(files, selected, projector) {
            val check = files.checkFit
            var checking by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            if (check != null && reviewed == null) {
                Text(stringResource(R.string.hub_browser_preview), style = OrbitTheme.type.bodySmall,
                    color = OrbitTheme.colors.muted)
                OrbitButton(stringResource(R.string.hub_browser_check), {
                    checking = true
                    scope.launch {
                        val verdict = withContext(Dispatchers.IO) { check(selected, projector) }
                        onReview(FitReview(verdict))
                        checking = false
                    }
                }, Modifier.fillMaxWidth(), loading = checking)
            } else {
                if (reviewed != null) Text(stringResource(fitCopy(reviewed.verdict)), style = OrbitTheme.type.bodyMedium)
                if (reviewed?.verdict != FitVerdict.WONT_FIT) {
                    OrbitButton(
                        text = stringResource(R.string.hub_browser_download, Formatter.formatFileSize(LocalContext.current, total)),
                        onClick = { files.onDownload(selected, projector) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun BrowseOtherModels(onBack: () -> Unit) {
    OrbitButton(stringResource(R.string.hub_browser_more), onBack, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Secondary)
}

@Composable
private fun FileRow(
    file: BrowserFile,
    selected: Boolean,
    showName: Boolean,
    usual: Boolean = false,
    onClick: () -> Unit
) {
    val label = if (usual) stringResource(R.string.hub_browser_usual, file.label) else file.label
    val size = Formatter.formatFileSize(LocalContext.current, file.bytes).replace(' ', '\u00a0')
    OrbitListRow(
        title = label,
        subtitle = stringResource(R.string.hub_browser_size, size, file.fit),
        trailingText = when {
            showName && file.speed.isNotEmpty() -> stringResource(R.string.hub_browser_file_detail, file.speed, file.filename)
            showName -> file.filename
            else -> file.speed.ifBlank { null }
        },
        leadingIcon = if (selected) OrbitIcons.Check else null,
        enabled = file.selectable, selected = selected, onClick = onClick
    )
    file.rating?.let { PhoneModelRatingLines(it, Modifier.padding(horizontal = OrbitTheme.space.m)) }
}

internal fun fitCopy(verdict: FitVerdict?) = when (verdict) {
    FitVerdict.RUNS_WELL -> R.string.phone_model_fit_runs_well
    FitVerdict.TIGHT -> R.string.phone_model_fit_tight
    FitVerdict.WONT_FIT -> R.string.phone_model_fit_wont_fit
    null -> R.string.phone_rating_fit_unknown
}
