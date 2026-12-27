package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitFilterChip
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.data.ChatBackupFile
import com.hydrogen.ai.data.resolveLocalAttachmentFile
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ModelDisplayName
import com.hydrogen.ai.model.PhotoJobCost
import com.hydrogen.ai.model.PictureJob
import com.hydrogen.ai.model.PictureModel
import com.hydrogen.ai.model.PictureShape
import com.hydrogen.ai.model.ShareIntentParser
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonSize
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitTextField
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.components.OrbitPanel
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The open picture sheet. [replaces] is the reply that Try again was tapped on. */
data class PictureSheet(val prompt: String, val job: PictureJob, val models: List<PictureModel>, val replaces: String? = null) {
    // The view model keeps this sheet across rotation. A new sheet, even for the same picture, starts fresh.
    internal val draft = mutableStateOf(prompt.take(PictureModel.MAX_PROMPT))
    internal val options = mutableStateOf(job)
}

/** One picture with the price that was shown for it. It is only good while everything in it is still true. */
data class PictureQuote(
    val prompt: String, val job: PictureJob, val nanoUsd: Long, val service: String,
    val chatId: String?, val spentNanoUsd: Long, val capNanoUsd: Long?
) {
    val reachesCap get() = PhotoJobCost.reachesCap(spentNanoUsd, nanoUsd, capNanoUsd)
}

/** To a tenth of a cent, and never rounded down. */
internal fun pictureDollars(nanoUsd: Long): String =
    BigDecimal.valueOf(nanoUsd, 9).setScale(3, RoundingMode.UP).toPlainString()

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PictureDialog(sheet: PictureSheet, quote: (String, PictureJob) -> PictureQuote?, onMake: (PictureQuote) -> Unit, onDismiss: () -> Unit) {
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    val type = OrbitTheme.type
    var prompt by sheet.draft
    var job by sheet.options
    val model = sheet.models.first { it.id == job.model }
    val offer = quote(prompt, job)
    // A stray tap beside the sheet must not lose a long description.
    OrbitPanel(onDismiss, strayTaps = false) {
        BoxWithConstraints {
            // When the keyboard or larger text leaves little room, a fixed quote can hide the entire form.
            val short = maxHeight / LocalDensity.current.fontScale.coerceAtLeast(1f) < 440.dp
            val scroll = rememberScrollState()
            val panel = if (short) Modifier.verticalScroll(scroll) else Modifier
            Column(panel.padding(space.l), verticalArrangement = Arrangement.spacedBy(space.m)) {
                val fields = if (short) Modifier else Modifier.weight(1f, fill = false).verticalScroll(scroll)
                Column(fields, verticalArrangement = Arrangement.spacedBy(space.m)) {
                    Text(stringResource(R.string.picture_title), Modifier.semantics { heading() }, style = type.titleMedium)
                    OrbitTextField(prompt, { prompt = it.take(PictureModel.MAX_PROMPT) }, stringResource(R.string.picture_prompt), singleLine = false)
                    Choices(stringResource(R.string.picture_model), sheet.models, model, { ModelDisplayName.friendly(it.id) }) { chosen ->
                        job = job.copy(model = chosen.id, detail = job.detail.takeIf { it in chosen.details } ?: chosen.details.keys.first())
                    }
                    Choices(stringResource(R.string.picture_shape), PictureShape.entries, job.shape, { shapeName(it) }) { job = job.copy(shape = it) }
                    if (model.details.size > 1) {
                        Choices(stringResource(R.string.picture_detail), model.details.keys.toList(), job.detail, { detailName(it) }) { job = job.copy(detail = it) }
                    }
                }
                if (offer != null) {
                    Text(stringResource(R.string.picture_cost, pictureDollars(offer.nanoUsd), offer.service),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = type.bodyMedium)
                    if (offer.reachesCap) OrbitProblem(stringResource(R.string.picture_cap, PhotoJobCost.dollars(offer.spentNanoUsd), PhotoJobCost.capText(offer.capNanoUsd ?: 0)), warning = true)
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(space.s, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(space.s)) {
                    OrbitButton(stringResource(R.string.photo_job_not_now), onDismiss, style = OrbitButtonStyle.Ghost, size = OrbitButtonSize.M)
                    OrbitButton(stringResource(R.string.picture_make), { offer?.let(onMake) }, enabled = offer != null, size = OrbitButtonSize.M)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choices(label: String, all: List<T>, chosen: T, name: @Composable (T) -> String, onChoose: (T) -> Unit) {
    val space = OrbitTheme.space
    Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
        Text(label, Modifier.semantics { heading() }, style = OrbitTheme.type.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(space.xs), verticalArrangement = Arrangement.spacedBy(space.xs)) {
            all.forEach { item ->
                OrbitFilterChip(selected = item == chosen, onClick = { onChoose(item) }, label = { Text(name(item)) })
            }
        }
    }
}

@Composable
private fun shapeName(shape: PictureShape) = stringResource(when (shape) {
    PictureShape.SQUARE -> R.string.picture_square
    PictureShape.WIDE -> R.string.picture_wide
    PictureShape.TALL -> R.string.picture_tall
})

@Composable
private fun detailName(detail: String) = when (detail) {
    "low" -> stringResource(R.string.picture_low)
    "medium" -> stringResource(R.string.picture_medium)
    "high" -> stringResource(R.string.picture_high)
    else -> detail
}

/** A picture an image model made, large enough to look at, with a way to keep it outside Orbit. */
@Composable
internal fun MadePicture(photos: List<AttachmentManifestItem>) {
    val photo = photos.firstOrNull() ?: return
    val preview = rememberPhotoPreview(photo.localUri, 1024)
    Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
        PhotoTarget(photos, 0) {
            val bitmap = preview?.bitmap
            if (bitmap != null) {
                val ratio = bitmap.width.toFloat() / bitmap.height
                Image(bitmap, stringResource(R.string.picture_made),
                    Modifier.widthIn(max = OrbitTheme.width.prose * ratio).fillMaxWidth().aspectRatio(ratio).clip(OrbitTheme.shapes.m))
            } else {
                Text(stringResource(if (preview == null) R.string.ui_loading_photo else R.string.ui_this_photo_isn_t_available_on_this_phone),
                    style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.muted)
            }
        }
        if (preview?.bitmap != null) {
            Text(stringResource(R.string.picture_illustration), style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted)
            SavePictureButton(photo)
        }
    }
}

@Composable
private fun SavePictureButton(photo: AttachmentManifestItem) {
    val resources = LocalResources.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(photo.id) { mutableStateOf(false) }
    var notice by remember(photo.id) { mutableStateOf<String?>(null) }
    var kept by remember(photo.id) { mutableStateOf(false) }
    val contract = remember(photo.mimeType) { ActivityResultContracts.CreateDocument(photo.mimeType) }
    val picker = rememberLauncherForActivityResult(contract) { uri ->
        if (uri == null) { busy = false; return@rememberLauncherForActivityResult }
        if (!isExternalDocument(uri, context.packageName) || !ShareIntentParser.isAcceptableStream(uri.toString(), context.packageName)) {
            busy = false
            notice = resources.getString(R.string.ui_choose_another_location)
            return@rememberLauncherForActivityResult
        }
        busy = true
        scope.launch {
            val saved = try {
                withContext(Dispatchers.IO) {
                    val bytes = resolveLocalAttachmentFile(photo.localUri)?.readBytes()
                    bytes != null && ChatBackupFile.Ready(listOf(bytes)).writeVerified(
                        output = { ensureActive(); context.contentResolver.openOutputStream(uri, "wt") },
                        readBack = { context.contentResolver.openInputStream(uri) }
                    )
                }
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (_: Exception) {
                false
            } finally {
                busy = false
            }
            kept = saved
            notice = resources.getString(if (saved) R.string.ui_file_saved else R.string.ui_couldn_t_verify_the_file_try_another_location)
        }
    }
    OrbitButton(stringResource(R.string.picture_save), {
        busy = true
        notice = null
        kept = false
        try {
            picker.launch(photo.displayName)
        } catch (_: RuntimeException) {
            busy = false
            notice = resources.getString(R.string.ui_couldn_t_open_the_file_picker)
        }
    }, enabled = !busy, style = OrbitButtonStyle.Secondary, size = OrbitButtonSize.M)
    notice?.let {
        if (kept) Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = OrbitTheme.type.bodySmall)
        else OrbitProblem(it, style = OrbitTheme.type.bodySmall)
    }
}
