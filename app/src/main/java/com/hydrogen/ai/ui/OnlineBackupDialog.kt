package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitNote
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydrogen.ai.R
import com.hydrogen.ai.backup.BackupCopy
import com.hydrogen.ai.backup.FolderTrouble
import com.hydrogen.ai.backup.OnlineBackup
import com.hydrogen.ai.backup.OnlineBackupState
import com.hydrogen.ai.backup.OnlineNote
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitIconButton
import com.hydrogen.ai.ui.components.OrbitTextField
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

/** Settings, Online backup. [onOpened] gets a decrypted backup and shows the usual restore preview. */
@Composable
internal fun OnlineBackupDialog(
    backup: OnlineBackup, chats: () -> List<Conversation>?, onOpened: (ByteArray) -> Unit, onDismiss: () -> Unit
) {
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    val resources = LocalResources.current
    val state by backup.state.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf(false) }
    LaunchedEffect(backup) { backup.load() }
    val close = { backup.dismissQuestions(); onDismiss() }
    fun open(copy: BackupCopy, password: String? = null) = backup.start { fetch(copy, password)?.let(onOpened) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = OrbitTheme.width.sheet).fillMaxWidth().padding(space.l).imePadding(),
            color = colors.surface, contentColor = colors.text, shape = OrbitTheme.shapes.xl) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = space.l),
                verticalArrangement = Arrangement.spacedBy(space.s)) {
                Row(Modifier.fillMaxWidth().padding(start = space.l, end = space.s, top = space.s),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.online_backup), Modifier.weight(1f).semantics { heading() }, style = OrbitTheme.type.titleMedium)
                    OrbitIconButton(OrbitIcons.Close, stringResource(R.string.ui_close), close)
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = space.l), verticalArrangement = Arrangement.spacedBy(space.s)) {
                    OrbitNote(stringResource(R.string.online_backup_note), stringResource(R.string.online_backup_note_details))
                    state.note?.let { note ->
                        Text(noteText(note, resources), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = OrbitTheme.type.bodyMedium, color = if (note == OnlineNote.Saved) colors.text else colors.negative)
                    }
                    if (state.loaded) {
                        if (state.address == null) ConnectFolder(backup, state)
                        else ConnectedFolder(state, { backup.start { save(chats()) } }, ::open) { removing = true }
                    }
                }
            }
        }
    }
    if (state.unknownThere) OrbitDialog(
        visible = true,
        title = stringResource(R.string.online_backup_replace_title),
        message = stringResource(R.string.online_backup_replace_note),
        details = stringResource(R.string.online_backup_replace_note_details),
        confirmLabel = stringResource(R.string.online_backup_replace),
        dismissLabel = stringResource(R.string.saved_prompts_cancel),
        onConfirm = { backup.start { save(chats(), replace = true) } },
        onDismiss = backup::dismissQuestions
    )
    if (removing) OrbitDialog(
        visible = true,
        title = stringResource(R.string.online_backup_remove_title),
        message = stringResource(R.string.online_backup_remove_note),
        confirmLabel = stringResource(R.string.online_backup_remove),
        dismissLabel = stringResource(R.string.saved_prompts_cancel),
        destructive = true,
        onConfirm = { removing = false; backup.start { disconnect() } },
        onDismiss = { removing = false }
    )
}

@Composable
private fun ConnectFolder(backup: OnlineBackup, state: OnlineBackupState) {
    // Passwords are not saved with the screen, so they can't end up in Android's saved state.
    var address by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val differs = again.isNotEmpty() && !secret.startsWith(again)
    OrbitTextField(address, { address = it.take(2048) }, stringResource(R.string.online_backup_address), Modifier.fillMaxWidth(),
        enabled = !state.busy, placeholder = "https://", supportingText = stringResource(R.string.online_backup_address_note),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
    OrbitTextField(user, { user = it.take(256) }, stringResource(R.string.online_backup_user), Modifier.fillMaxWidth(),
        enabled = !state.busy, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
    Password(password, { password = it }, R.string.online_backup_password, !state.busy, stringResource(R.string.online_backup_password_note))
    Password(secret, { secret = it }, R.string.online_backup_secret, !state.busy,
        stringResource(R.string.online_backup_secret_note, OnlineBackup.MIN_SECRET))
    Password(again, { again = it }, R.string.online_backup_secret_again, !state.busy,
        if (differs) stringResource(R.string.online_backup_secret_differs) else null, isError = differs)
    OrbitButton(stringResource(R.string.online_backup_connect), { backup.start { connect(address, user, password, secret) } },
        Modifier.fillMaxWidth(), loading = state.busy,
        enabled = !state.busy && address.isNotBlank() && user.isNotBlank() && password.isNotEmpty() &&
            secret.length >= OnlineBackup.MIN_SECRET && secret == again)
}

@Composable
private fun ConnectedFolder(state: OnlineBackupState, onSave: () -> Unit, onOpen: (BackupCopy, String?) -> Unit, onRemove: () -> Unit) {
    val colors = OrbitTheme.colors
    val context = LocalContext.current
    val asked = state.asksFor
    var typed by remember(asked) { mutableStateOf("") }
    Text(state.address.orEmpty(), style = OrbitTheme.type.bodyMedium)
    Text(state.lastAt?.let {
        stringResource(R.string.online_backup_last, DateUtils.formatDateTime(context, it,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME))
    } ?: stringResource(R.string.online_backup_never), style = OrbitTheme.type.bodySmall, color = colors.muted)
    if (asked != null) {
        Password(typed, { typed = it }, R.string.online_backup_secret, !state.busy, stringResource(R.string.online_backup_other_secret))
        OrbitButton(stringResource(R.string.online_backup_open), { onOpen(asked, typed) }, Modifier.fillMaxWidth(),
            enabled = !state.busy && typed.isNotEmpty())
    }
    OrbitButton(stringResource(R.string.online_backup_now), onSave, Modifier.fillMaxWidth(), enabled = !state.busy, loading = state.busy,
        style = if (asked == null) OrbitButtonStyle.Primary else OrbitButtonStyle.Secondary)
    OrbitButton(stringResource(R.string.online_backup_restore), { onOpen(BackupCopy.LATEST, null) }, Modifier.fillMaxWidth(),
        style = OrbitButtonStyle.Secondary, enabled = !state.busy)
    OrbitButton(stringResource(R.string.online_backup_restore_earlier), { onOpen(BackupCopy.EARLIER, null) }, Modifier.fillMaxWidth(),
        style = OrbitButtonStyle.Secondary, enabled = !state.busy)
    OrbitButton(stringResource(R.string.online_backup_remove), onRemove, Modifier.fillMaxWidth(),
        style = OrbitButtonStyle.Ghost, enabled = !state.busy)
}

@Composable
private fun Password(value: String, onChange: (String) -> Unit, label: Int, enabled: Boolean, note: String?, isError: Boolean = false) =
    OrbitTextField(value, { onChange(it.take(1024)) }, stringResource(label), Modifier.fillMaxWidth(), enabled = enabled,
        supportingText = note, isError = isError,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        visualTransformation = PasswordVisualTransformation())

private fun noteText(note: OnlineNote, resources: android.content.res.Resources): String = when (note) {
    is OnlineNote.Chats -> note.notice.localizedText(resources)
    is OnlineNote.Folder -> resources.getString(when (note.trouble) {
        FolderTrouble.SIGN_IN -> R.string.online_backup_refused
        FolderTrouble.NO_FOLDER -> R.string.online_backup_no_folder
        FolderTrouble.MOVED -> R.string.online_backup_moved
        FolderTrouble.UNREACHABLE -> R.string.online_backup_unreachable
        FolderTrouble.FULL -> R.string.online_backup_full
        FolderTrouble.CHANGED -> R.string.online_backup_changed
        FolderTrouble.SERVER -> R.string.online_backup_server
        FolderTrouble.TOO_LARGE -> R.string.online_backup_not_ours
    })
    OnlineNote.Address -> resources.getString(R.string.online_backup_bad_address)
    OnlineNote.Saved -> resources.getString(R.string.ui_chats_backed_up)
    OnlineNote.NotVerified -> resources.getString(R.string.online_backup_not_verified)
    OnlineNote.NoneYet -> resources.getString(R.string.online_backup_none_yet)
    OnlineNote.NotABackup -> resources.getString(R.string.online_backup_not_ours)
    OnlineNote.Newer -> resources.getString(R.string.online_backup_newer)
    OnlineNote.WrongPassword -> resources.getString(R.string.online_backup_wrong_secret)
    OnlineNote.Storage -> resources.getString(R.string.online_backup_storage)
}
