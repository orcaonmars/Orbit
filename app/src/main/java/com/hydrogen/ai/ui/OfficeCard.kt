package com.hydrogen.ai.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.model.OfficeKind
import com.hydrogen.ai.model.ReplyPart
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitNotices
import com.hydrogen.ai.ui.document.OfficeExport
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.ui.visual.LocalVisualMessage
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface OfficeState {
    data object Working : OfficeState
    class Ready(val made: OfficeExport.Made) : OfficeState
    class Mistake(val where: String) : OfficeState
    data object Failed : OfficeState
}

/** A deck or a workbook the model wrote. The file is made as soon as the reply has all of it, so a mistake shows at once. */
@Composable
fun OfficeCard(part: ReplyPart.Office, streaming: Boolean) {
    val context = LocalContext.current
    val slides = part.kind == OfficeKind.SLIDES
    val title = part.title.ifEmpty { stringResource(if (slides) R.string.office_presentation else R.string.office_spreadsheet) }
    val chart = stringResource(R.string.office_chart)
    val writing = streaming && !part.complete
    var state by remember(part) { mutableStateOf<OfficeState>(OfficeState.Working) }
    if (!writing) LaunchedEffect(part, title) {
        state = try {
            OfficeState.Ready(OfficeExport.writeToCache(context, part.kind, title, part.json, chart))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (mistake: OfficeExport.Mistake) {
            OfficeState.Mistake(mistake.message)
        } catch (_: Exception) {
            OfficeState.Failed
        }
    }
    OfficeCardBody(part, title, state, writing, cutOff = !part.complete && !streaming)
}

@Composable
internal fun OfficeCardBody(part: ReplyPart.Office, title: String, state: OfficeState, writing: Boolean, cutOff: Boolean) {
    val resources = LocalResources.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val orbit = OrbitTheme.colors
    val send = LocalVisualMessage.current
    val slides = part.kind == OfficeKind.SLIDES
    val made = (state as? OfficeState.Ready)?.made
    var showContents by rememberSaveable { mutableStateOf(false) }
    // Kept with the screen, because Android may end Orbit while the file picker is open.
    var savePath by rememberSaveable { mutableStateOf<String?>(null) }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(part.kind.mime)) { uri ->
        val file = savePath?.let(::File)
        savePath = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = file != null && withContext(Dispatchers.IO) { copyTo(context, file, uri) }
            OrbitNotices.show(resources.getString(if (saved) R.string.reply_code_saved else R.string.office_not_saved))
        }
    }
    val subtitle = when {
        writing -> stringResource(if (slides) R.string.office_writing_slides else R.string.office_writing_sheets)
        made != null -> pluralStringResource(if (slides) R.plurals.office_slides else R.plurals.office_sheets, made.count, made.count)
        state is OfficeState.Mistake -> stringResource(if (slides) R.string.office_slides_mistake else R.string.office_sheets_mistake)
        state is OfficeState.Failed -> stringResource(R.string.office_failed)
        else -> stringResource(R.string.office_making)
    }
    val wrong = state is OfficeState.Mistake || state is OfficeState.Failed
    Surface(shape = OrbitTheme.shapes.l, color = orbit.surface, border = BorderStroke(1.dp, orbit.line),
        modifier = Modifier.fillMaxWidth().widthIn(max = OrbitTheme.width.prose)) {
        Column(Modifier.padding(OrbitTheme.space.m), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)) {
                if (writing || state is OfficeState.Working) OrbitIndicator(spinning = true, size = 20.dp)
                else Icon(OrbitIcons.File, contentDescription = null, tint = orbit.muted, modifier = Modifier.size(OrbitTheme.icon.m))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xxs)) {
                    Text(title, Modifier.semantics { heading() }, style = OrbitTheme.type.titleSmall)
                    if (wrong) OrbitProblem(subtitle, style = OrbitTheme.type.bodySmall)
                    else Text(subtitle, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = OrbitTheme.type.bodySmall, color = orbit.muted)
                    if (state is OfficeState.Mistake) Text(state.where, style = OrbitTheme.type.bodySmall, color = orbit.muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (cutOff) Text(stringResource(R.string.ui_the_reply_stopped_early_so_the_end_may_be), style = OrbitTheme.type.bodySmall, color = orbit.muted)
                }
            }
            val compact = PaddingValues(horizontal = OrbitTheme.space.l, vertical = OrbitTheme.space.s)
            val apart = Arrangement.spacedBy(OrbitTheme.space.s)
            if (made != null) FlowRow(horizontalArrangement = apart, verticalArrangement = apart) {
                OrbitButton(stringResource(R.string.ui_open), { openFile(context, made.file, part.kind.mime, R.string.office_no_app_opens) },
                    contentPadding = compact, style = OrbitButtonStyle.Tonal,
                    modifier = Modifier.semantics { contentDescription = resources.getString(R.string.ui_open_e19306, title) })
                OrbitButton(stringResource(R.string.reply_share), { shareFile(context, made.file, part.kind.mime, R.string.office_share, R.string.office_no_app_shares) },
                    contentPadding = compact, style = OrbitButtonStyle.Secondary,
                    modifier = Modifier.semantics { contentDescription = resources.getString(R.string.ui_share, title) })
                OrbitButton(stringResource(R.string.reply_code_save), {
                    try {
                        savePath = made.file.path
                        saveLauncher.launch(made.file.name)
                    } catch (_: ActivityNotFoundException) {
                        OrbitNotices.show(resources.getString(R.string.ui_no_file_picker_is_available_try_share_instead))
                    }
                }, contentPadding = compact, style = OrbitButtonStyle.Secondary,
                    modifier = Modifier.semantics { contentDescription = resources.getString(R.string.ui_save, title) })
            }
            if (state is OfficeState.Mistake && send != null) {
                val request = stringResource(if (slides) R.string.office_fix_slides_request else R.string.office_fix_sheets_request, title, state.where)
                OrbitButton(stringResource(if (slides) R.string.office_fix_slides else R.string.office_fix_sheets), { send(request) },
                    contentPadding = compact, style = OrbitButtonStyle.Secondary)
            }
            if (made != null) {
                TextButton(onClick = { showContents = !showContents }, contentPadding = PaddingValues(horizontal = OrbitTheme.space.xs)) {
                    Text(stringResource(if (showContents) R.string.office_hide_contents else R.string.office_show_contents))
                }
                if (showContents) MarkdownMessage(content = made.contents, modifier = Modifier.padding(horizontal = OrbitTheme.space.xs))
            }
        }
    }
}
