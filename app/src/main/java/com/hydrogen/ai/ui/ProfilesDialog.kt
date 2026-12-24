package com.hydrogen.ai.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hydrogen.ai.R
import com.hydrogen.ai.data.Profile
import com.hydrogen.ai.data.ProfileContext
import com.hydrogen.ai.data.ProfileProblem
import com.hydrogen.ai.data.Profiles
import com.hydrogen.ai.desktop.DesktopAlertService
import com.hydrogen.ai.restartOrbit
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitIconButton
import com.hydrogen.ai.ui.components.OrbitListRow
import com.hydrogen.ai.ui.components.OrbitTextField
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ends the app, so tests replace it. */
internal val LocalRestart = staticCompositionLocalOf<(Context) -> Unit> { ::restartOrbit }

/** What the chat list's menu, Settings and the profiles window share. */
internal class ProfileSwitcher(
    private val profiles: Profiles,
    private val scope: CoroutineScope,
    /** True when switching now would stop a reply or drop a temporary chat. */
    private val busy: () -> Boolean,
    /** Stops and saves everything in the open profile. False when it could not. */
    private val finish: suspend () -> Boolean,
    private val restart: () -> Unit
) {
    val current get() = profiles.current
    var list by mutableStateOf(emptyList<Profile>())
        private set
    var managing by mutableStateOf(false)
    var problem by mutableStateOf<Int?>(null)
        private set
    var working by mutableStateOf(false)
        private set
    /** The profile to open once the person agrees to stop what is running. */
    var asking by mutableStateOf<Profile?>(null)

    /** One change at a time. A refusal is shown in the profiles window. */
    fun run(done: () -> Unit = {}, work: suspend Profiles.() -> Unit) {
        if (working) return
        working = true
        problem = null
        scope.launch {
            try {
                profiles.work()
                list = withContext(Dispatchers.IO) { profiles.list() }
                done()
            } catch (error: IOException) {
                problem = (error as? ProfileProblem)?.text ?: R.string.profile_problem_storage
                managing = true
            } finally {
                working = false
            }
        }
    }

    fun change(done: () -> Unit = {}, work: Profiles.() -> Unit) = run(done) { withContext(Dispatchers.IO) { work() } }

    fun open(profile: Profile, agreed: Boolean = false) {
        asking = null
        if (profile.id == current) return
        if (!agreed && busy()) {
            asking = profile
            return
        }
        run {
            if (!finish()) throw ProfileProblem(R.string.profile_problem_unsaved)
            withContext(Dispatchers.IO) {
                if (!ProfileContext.savePreferences()) throw ProfileProblem(R.string.profile_problem_unsaved)
                choose(profile.id)
            }
            restart()
        }
    }
}

@Composable
internal fun rememberProfileSwitcher(viewModel: ChatViewModel): ProfileSwitcher {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val restart by rememberUpdatedState(LocalRestart.current)
    val switcher = remember(app, viewModel) {
        ProfileSwitcher(Profiles(app), scope, { viewModel.uiState.value.losesWorkOnRestart }, viewModel::finishForRestart) {
            // The next profile may be paired with another PC, or with none.
            DesktopAlertService.stop(app, clearNotices = true)
            restart(app)
        }
    }
    LaunchedEffect(switcher) { switcher.change {} }
    return switcher
}

internal val ChatUiState.losesWorkOnRestart: Boolean
    get() = isSending || importingPhotoChats.isNotEmpty() || conversations.any { it.temporary && it.messages.isNotEmpty() }

@Composable
internal fun profileName(profile: Profile): String = profile.name.ifEmpty { stringResource(R.string.profile_main) }

/** For the bottom of the chat list. Null while the main profile is open, as before there were profiles. */
@Composable
internal fun ProfileSwitcher.openName(): String? = list.firstOrNull { it.id == current && it.name.isNotEmpty() }
    ?.let { stringResource(R.string.profile_named, it.name) }

/** With one profile there is nothing to switch, so the menu stays short. */
@Composable
internal fun ProfileSwitcher.menu(): List<DrawerMenuAction> = if (list.size < 2) emptyList() else list.map { profile ->
    val open = profile.id == current
    DrawerMenuAction(stringResource(R.string.profile_named, profileName(profile)),
        if (open) OrbitIcons.Check else OrbitIcons.Person, { open(profile) }, selected = open)
}

@Composable
internal fun ProfileDialogs(switcher: ProfileSwitcher) {
    if (switcher.managing) ProfilesDialog(switcher)
    switcher.asking?.let { profile ->
        OrbitDialog(
            visible = true,
            title = stringResource(R.string.profile_open_title, profileName(profile)),
            message = stringResource(R.string.profile_open_busy),
            confirmLabel = stringResource(R.string.profile_open),
            dismissLabel = stringResource(R.string.saved_prompts_cancel),
            onConfirm = { switcher.open(profile, agreed = true) },
            onDismiss = { switcher.asking = null }
        )
    }
}

@Composable
private fun ProfilesDialog(switcher: ProfileSwitcher) {
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    var newName by rememberSaveable { mutableStateOf("") }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<Profile?>(null) }
    val close = { switcher.managing = false }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = OrbitTheme.width.sheet).fillMaxWidth().padding(space.l).imePadding(),
            color = colors.surface, contentColor = colors.text, shape = OrbitTheme.shapes.xl) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = space.l),
                verticalArrangement = Arrangement.spacedBy(space.s)) {
                Row(Modifier.fillMaxWidth().padding(start = space.l, end = space.s, top = space.s),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.profiles), Modifier.weight(1f).semantics { heading() }, style = OrbitTheme.type.titleMedium)
                    OrbitIconButton(OrbitIcons.Close, stringResource(R.string.ui_close), close)
                }
                Text(stringResource(R.string.profiles_note), Modifier.padding(horizontal = space.l),
                    style = OrbitTheme.type.bodySmall, color = colors.muted)
                switcher.problem?.let {
                    Text(stringResource(it), Modifier.padding(horizontal = space.l).semantics { liveRegion = LiveRegionMode.Polite },
                        style = OrbitTheme.type.bodyMedium, color = colors.negative)
                }
                switcher.list.forEach { profile ->
                    if (renaming == profile.id) {
                        NameField(stringResource(R.string.profile_name), profile.name, stringResource(R.string.reply_code_save),
                            !switcher.working, onCancel = { renaming = null }) { name ->
                            switcher.change({ renaming = null }) { rename(profile.id, name) }
                        }
                    } else ProfileRow(profile, switcher, { renaming = profile.id }, { deleting = profile })
                }
                if (switcher.list.size < Profiles.MAX_PROFILES) NameField(stringResource(R.string.profile_new), newName,
                    stringResource(R.string.profile_add), !switcher.working, onChange = { newName = it }) { name ->
                    switcher.change({ newName = "" }) { create(name) }
                }
            }
        }
    }
    deleting?.let { profile ->
        OrbitDialog(
            visible = true,
            title = stringResource(R.string.ui_delete, profileName(profile)),
            message = stringResource(R.string.profile_delete_note),
            confirmLabel = stringResource(R.string.saved_prompts_delete),
            dismissLabel = stringResource(R.string.saved_prompts_cancel),
            destructive = true,
            onConfirm = { deleting = null; switcher.change { delete(profile.id) } },
            onDismiss = { deleting = null }
        )
    }
}

@Composable
private fun ProfileRow(profile: Profile, switcher: ProfileSwitcher, rename: () -> Unit, delete: () -> Unit) {
    val name = profileName(profile)
    val open = profile.id == switcher.current
    Row(Modifier.fillMaxWidth().padding(end = OrbitTheme.space.s), verticalAlignment = Alignment.CenterVertically) {
        OrbitListRow(name, { switcher.open(profile) }, Modifier.weight(1f),
            subtitle = stringResource(if (open) R.string.profile_open_now else R.string.profile_tap),
            leadingIcon = if (open) OrbitIcons.Check else OrbitIcons.Person, enabled = !switcher.working, selected = open)
        if (profile.id != Profiles.MAIN) {
            OrbitIconButton(OrbitIcons.Edit, stringResource(R.string.profile_rename_named, name), rename, enabled = !switcher.working)
            if (!open) OrbitIconButton(OrbitIcons.Delete, stringResource(R.string.profile_delete_named, name), delete, enabled = !switcher.working)
        }
    }
}

/** With [onChange] the caller keeps the text; without it the field starts from [value] and keeps its own. */
@Composable
private fun NameField(label: String, value: String, action: String, enabled: Boolean, onChange: ((String) -> Unit)? = null,
    onCancel: (() -> Unit)? = null, onDone: (String) -> Unit) {
    val space = OrbitTheme.space
    var own by rememberSaveable { mutableStateOf(value) }
    val text = if (onChange == null) own else value
    Column(Modifier.fillMaxWidth().padding(horizontal = space.l), verticalArrangement = Arrangement.spacedBy(space.s)) {
        OrbitTextField(text, { new -> new.take(Profiles.MAX_NAME).let { onChange?.invoke(it) ?: run { own = it } } }, label,
            Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(space.s)) {
            OrbitButton(action, { onDone(text) }, style = OrbitButtonStyle.Secondary, enabled = enabled && text.isNotBlank())
            onCancel?.let { OrbitButton(stringResource(R.string.saved_prompts_cancel), it, style = OrbitButtonStyle.Ghost) }
        }
    }
}
