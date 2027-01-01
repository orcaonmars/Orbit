package com.hydrogen.ai.desktop

import com.hydrogen.ai.ui.components.orbitChoice
import com.hydrogen.ai.ui.components.OrbitTextField
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import com.hydrogen.ai.ui.theme.OrbitCodeStyle
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonSize
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.theme.OrbitIcons
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.hydrogen.ai.ui.OrbitButtonShape
import com.hydrogen.ai.ui.orbitArrival
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.delay

@Composable
internal fun DeskPairPanel(
    controller: DeskController, active: Boolean, alertHint: String? = null, onOpenPcFiles: (() -> Unit)? = null,
    onForget: () -> Unit = {}, chatSync: (@Composable () -> Unit)? = null
) {
    val uiResources = LocalResources.current
    val context = LocalContext.current
    val saved = controller.saved
    val space = OrbitTheme.space
    var input by remember { mutableStateOf("") }
    var offer by remember { mutableStateOf<DeskOffer?>(null) }
    // Photographed from the PC's own screen, so comparing the fingerprint by eye is enough.
    var photographed by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf<String?>(null) }
    var forget by remember { mutableStateOf(false) }
    fun reset() {
        input = ""
        offer?.destroy()
        offer = null
        issue = null
        photographed = false
    }
    fun review(raw: String, photo: Boolean = false) {
        reset()
        try {
            offer = DeskOffer.read(raw)
            photographed = photo
        } catch (failure: DeskFailure) {
            issue = failure.description
        }
    }
    val camera = rememberDeskCamera({ review(it, photo = true) }) { issue = it }
    val pickImage = rememberDeskPicker({ review(it) }) { issue = it }
    val preview = offer
    LaunchedEffect(active) { if (!active) reset() }
    DisposableEffect(Unit) { onDispose { offer?.destroy() } }
    LaunchedEffect(preview) {
        if (preview != null) {
            delay((preview.expires - System.currentTimeMillis()).coerceAtLeast(0))
            if (offer === preview) {
                reset()
                issue = "That code expired. Show a new code on your PC."
            }
        }
    }
    // State can change while the user is at the bottom of the form. Start each stage at its heading.
    val scroll = rememberScrollState()
    LaunchedEffect(preview, saved, controller.connecting, controller.problem) { scroll.scrollTo(0) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(scroll).padding(space.l)
            .orbitArrival(controller.connecting to (preview != null)),
        verticalArrangement = Arrangement.spacedBy(space.l)
    ) {
        alertHint?.let { DeskProblem(it) }
        controller.problem?.let { DeskProblem(deskProblemCopy(uiResources, it)) }
        if (onOpenPcFiles != null && !controller.busy && preview == null && saved == null) {
            DeskFileLink(onOpenPcFiles)
        }
        when {
            controller.connecting -> DeskConnectionProgress(controller.reconnecting, controller::disconnect)
            controller.busy -> DeskLoading(uiResources.getString(R.string.ui_checking_for_a_saved_pairing))
            saved != null || controller.unreadable -> {
                if (saved != null) {
                    DeskIntro(OrbitIcons.Computer, uiResources.getString(R.string.ui_paired_pc), saved.name, saved.host) {
                        OrbitButton(uiResources.getString(R.string.ui_connect_to_pc), { controller.connect() }, Modifier.fillMaxWidth(),
                            leadingIcon = OrbitIcons.Lock, size = OrbitButtonSize.L)
                    }
                    DeskHint(uiResources.getString(R.string.ui_to_set_up_a_local_model_connect_over_your))
                    if (onOpenPcFiles != null) DeskFileLink(onOpenPcFiles)
                    chatSync?.invoke()
                    DeskCard {
                        Text(uiResources.getString(R.string.ui_pc_fingerprint), style = OrbitTheme.type.labelMedium)
                        Text(saved.pcPrint, style = OrbitCodeStyle)
                        Text(uiResources.getString(R.string.ui_phone_fingerprint), style = OrbitTheme.type.labelMedium)
                        Text(saved.phonePrint, style = OrbitCodeStyle)
                    }
                }
                DeskHint(uiResources.getString(R.string.ui_to_revoke_this_phone_open_phone_on_the_pc))
                TextButton({ forget = true }) { Text(uiResources.getString(R.string.ui_forget_this_pc), color = OrbitTheme.colors.negative) }
            }
            preview != null -> DeskOfferReview(preview, photographed, onPair = { address ->
                offer = null
                controller.connect(preview, address)
            }, onReset = ::reset)
            else -> {
                val cameraAvailable = LocalContext.current.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
                PairingStart(cameraAvailable, camera, pickImage)
                OrbitTextField(
                    value = input,
                    onValueChange = {
                        if (it.length <= DeskOffer.MAX_LENGTH) {
                            input = it
                            issue = null
                        } else issue = "That code is too long. Copy just the pairing code."
                    },
                    // A hidden code has no readable text, so name the field for TalkBack the way the fingerprint check is.
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = uiResources.getString(R.string.ui_pairing_code) },
                    label = uiResources.getString(R.string.ui_pairing_code),
                    // Enter reviews the code, so the keyboard never has to close to reach the button below it.
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { if (input.isNotBlank()) review(input) }),
                    visualTransformation = PasswordVisualTransformation()
                )
                issue?.let { DeskProblem(deskProblemCopy(uiResources, it)) }
                Button({ review(input) }, Modifier.fillMaxWidth(), enabled = input.isNotBlank(), shape = OrbitButtonShape) {
                    Text(uiResources.getString(R.string.ui_review_code))
                }
                DeskHint(uiResources.getString(R.string.ui_pair_only_with_a_pc_you_control_you_can))
            }
        }
    }
    if (forget) OrbitDialog(
        title = uiResources.getString(R.string.ui_forget_this_pc_bf7bd0),
        onDismiss = { forget = false },
        confirm = OrbitDialogAction(uiResources.getString(R.string.ui_forget_pc), destructive = true) {
            forget = false
            DesktopAlertService.stop(context, clearNotices = true)
            onForget()
            controller.forget()
        },
        dismiss = OrbitDialogAction(uiResources.getString(R.string.saved_prompts_cancel)) { forget = false }
    ) {
        Text(uiResources.getString(R.string.ui_this_deletes_the_pairing_key_on_this_phone_revoke))
    }
}

/** The last check before pairing. A photo of the PC's screen needs a look; a pasted code could come from anywhere, so it needs the PC. */
@Composable
internal fun DeskOfferReview(preview: DeskOffer, photographed: Boolean, onPair: (DeskAddress) -> Unit, onReset: () -> Unit) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    var selected by remember(preview) { mutableStateOf(preview.addresses.singleOrNull() ?: preview.addresses.firstOrNull { !it.tailnet }) }
    var check by remember(preview) { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    DeskIntro(OrbitIcons.Shield, uiResources.getString(R.string.pair_step_verify), uiResources.getString(R.string.ui_pair_with, preview.name),
        uiResources.getString(R.string.ui_this_phone_can_review_and_approve_changes_in_shared))
    DeskCard {
        Text(uiResources.getString(R.string.ui_pc_fingerprint), style = OrbitTheme.type.labelMedium)
        Text(if (photographed) preview.fingerprint else preview.fingerprint.dropLast(4) + "••••", style = OrbitCodeStyle)
        DeskHint(uiResources.getString(if (photographed) R.string.pair_compare_fingerprint
            else R.string.ui_check_that_the_first_three_groups_match_the_pc))
        if (!photographed) {
            Text(uiResources.getString(R.string.ui_last_four_characters), style = OrbitTheme.type.labelMedium)
            OrbitTextField(check, { value ->
                if (value.length <= 4 && value.all { it in "0123456789abcdefABCDEF" }) check = value.uppercase()
            }, label = null, Modifier.fillMaxWidth().semantics { contentDescription = uiResources.getString(R.string.ui_last_four_characters) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
                // Keep focus here: with a hardware keyboard, clearing it let the same Enter press reach Close.
                keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
                isError = check.length == 4 && !preview.matchesFingerprint(check))
            if (check.length == 4 && !preview.matchesFingerprint(check)) {
                DeskProblem(uiResources.getString(R.string.ui_those_characters_don_t_match_check_the_code_on))
            }
        }
        Text(uiResources.getString(R.string.ui_pc_address), style = OrbitTheme.type.labelMedium)
        Column(Modifier.selectableGroup()) {
            for (address in preview.addresses) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = space.touch).orbitChoice(
                        selected = selected == address, role = Role.RadioButton, onClick = { selected = address }
                    ), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(space.s)
                ) {
                    RadioButton(selected == address, null)
                    Text(if (address.tailnet) "Tailscale ${address.host}" else address.host)
                }
            }
        }
    }
    if (selected?.tailnet == true) DeskHint(uiResources.getString(R.string.ui_use_this_address_only_if_both_devices_are_on))
    Button(onClick = { selected?.let(onPair) }, modifier = Modifier.fillMaxWidth(), enabled = selected != null && (photographed || preview.matchesFingerprint(check)), shape = OrbitButtonShape) { Text(uiResources.getString(R.string.ui_pair_this_phone)) }
    TextButton(onReset) { Text(uiResources.getString(R.string.ui_use_another_code)) }
}

@Composable
internal fun DeskConnectionProgress(reconnecting: Boolean, cancel: () -> Unit) {
    val uiResources = LocalResources.current
    if (reconnecting) {
        DeskLoading(uiResources.getString(R.string.ui_reconnecting_to_your_pc))
        DeskHint(uiResources.getString(R.string.ui_check_wi_fi_or_tailscale_and_keep_orbit_desktop))
    } else {
        DeskLoading(uiResources.getString(R.string.ui_connecting_securely))
        DeskHint(uiResources.getString(R.string.ui_keep_orbit_desktop_open_on_your_pc))
    }
    OutlinedButton(cancel, shape = OrbitButtonShape) { Text(uiResources.getString(R.string.ui_cancel_connection)) }
}

@Composable
internal fun PairingStart(hasCamera: Boolean, camera: () -> Unit, pickImage: () -> Unit) {
    val uiResources = LocalResources.current
    DeskIntro(OrbitIcons.Phone, uiResources.getString(R.string.pair_step_connect), uiResources.getString(R.string.ui_pair_with_your_pc),
        uiResources.getString(R.string.ui_follow_tasks_send_guidance_and_review_changes_without_leaving))
    DeskCard {
        DeskHeading(uiResources.getString(R.string.ui_on_your_computer))
        Text(uiResources.getString(R.string.ui_open_phone_in_orbit_desktop_turn_on_phone_access),
            style = OrbitTheme.type.bodyMedium)
        DeskHint(uiResources.getString(R.string.ui_use_the_same_local_network_or_tailscale_keep_the))
    }
    DeskHeading(uiResources.getString(R.string.ui_on_this_phone))
    if (hasCamera) {
        OrbitButton(uiResources.getString(R.string.ui_photograph_qr_code), camera, Modifier.fillMaxWidth(),
            size = OrbitButtonSize.L, leadingIcon = OrbitIcons.Camera)
        DeskHint(uiResources.getString(R.string.ui_orbit_reads_the_photo_here_then_deletes_its_temporary))
    }
    OrbitButton(uiResources.getString(R.string.ui_choose_qr_image), pickImage, Modifier.fillMaxWidth(), leadingIcon = OrbitIcons.Image,
        style = if (hasCamera) OrbitButtonStyle.Secondary else OrbitButtonStyle.Primary)
    DeskHint(uiResources.getString(R.string.ui_or_paste_the_pairing_code_from_your_pc))
}

/** An existing Companion link is a separate grant, even if both links point to the same computer. */
@Composable
internal fun DeskFileLink(open: () -> Unit, hasDesktopFiles: Boolean = false) {
    val uiResources = LocalResources.current
    DeskCard {
        DeskHeading(uiResources.getString(R.string.ui_pc_files))
        DeskHint(uiResources.getString(R.string.ui_read_files_in_folders_your_pc_shares_your_pc))
        OrbitButton(uiResources.getString(R.string.ui_open_pc_files), open,
            Modifier.fillMaxWidth(), leadingIcon = OrbitIcons.Folder,
            style = OrbitButtonStyle.Secondary, size = OrbitButtonSize.L)
    }
}
