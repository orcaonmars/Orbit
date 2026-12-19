package com.hydrogen.ai.desktop

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
    controller: DeskController, active: Boolean, alertHint: String? = null, onOpenPcFiles: (() -> Unit)? = null
) {
    val uiResources = LocalResources.current
    val context = LocalContext.current
    val saved = controller.saved
    val space = OrbitTheme.space
    var input by remember { mutableStateOf("") }
    var offer by remember { mutableStateOf<DeskOffer?>(null) }
    var issue by remember { mutableStateOf<String?>(null) }
    var forget by remember { mutableStateOf(false) }
    fun reset() {
        input = ""
        offer?.destroy()
        offer = null
        issue = null
    }
    fun review(raw: String) {
        reset()
        try {
            offer = DeskOffer.read(raw)
        } catch (failure: DeskFailure) {
            issue = failure.description
        }
    }
    val camera = rememberDeskCamera(::review) { issue = it }
    val pickImage = rememberDeskPicker(::review) { issue = it }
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
        controller.problem?.let { DeskProblem(it) }
        if (onOpenPcFiles != null && !controller.busy && preview == null && saved == null) {
            DeskFileLink(onOpenPcFiles)
        }
        when {
            controller.connecting -> DeskConnectionProgress(controller.reconnecting, controller::disconnect)
            controller.busy -> DeskLoading("Checking for a saved pairing…")
            saved != null || controller.unreadable -> {
                if (saved != null) {
                    DeskIntro(OrbitIcons.Computer, "Paired PC", saved.name, saved.host) {
                        OrbitButton("Connect to PC", { controller.connect() }, Modifier.fillMaxWidth(),
                            leadingIcon = OrbitIcons.Lock, size = OrbitButtonSize.L)
                    }
                    DeskHint("To set up a local model, connect over your home Wi-Fi and open Projects.")
                    if (onOpenPcFiles != null) DeskFileLink(onOpenPcFiles)
                    DeskCard {
                        Text(uiResources.getString(R.string.ui_pc_fingerprint), style = OrbitTheme.type.labelLarge)
                        Text(saved.pcPrint, style = OrbitCodeStyle)
                        Text(uiResources.getString(R.string.ui_phone_fingerprint), style = OrbitTheme.type.labelLarge)
                        Text(saved.phonePrint, style = OrbitCodeStyle)
                    }
                }
                DeskHint("To revoke this phone, open Phone on the PC and choose Revoke next to the matching fingerprint.")
                TextButton({ forget = true }) { Text(uiResources.getString(R.string.ui_forget_this_pc), color = OrbitTheme.colors.negative) }
            }
            preview != null -> {
                var selected by remember(preview) { mutableStateOf(preview.addresses.firstOrNull { !it.tailnet }) }
                var check by remember(preview) { mutableStateOf("") }
                val keyboard = LocalSoftwareKeyboardController.current
                DeskIntro(OrbitIcons.Shield, "Step 2 of 2: Verify", "Pair with ${preview.name}?",
                    "This phone can review and approve changes in shared folders.")
                DeskCard {
                    Text(uiResources.getString(R.string.ui_pc_fingerprint), style = OrbitTheme.type.labelLarge)
                    Text(preview.fingerprint.dropLast(4) + "••••", style = OrbitCodeStyle)
                    DeskHint("Check that the first three groups match the PC fingerprint next to the QR code. Then enter the last group from your PC.")
                    Text(uiResources.getString(R.string.ui_last_four_characters), style = OrbitTheme.type.labelLarge)
                    OutlinedTextField(check, { value ->
                        if (value.length <= 4 && value.all { it in "0123456789abcdefABCDEF" }) check = value.uppercase()
                    }, Modifier.fillMaxWidth().semantics { contentDescription = uiResources.getString(R.string.ui_last_four_characters) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
                        // Keep focus here: with a hardware keyboard, clearing it let the same Enter press reach Close.
                        keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
                        shape = OrbitTheme.shapes.m,
                        isError = check.length == 4 && !preview.matchesFingerprint(check))
                    if (check.length == 4 && !preview.matchesFingerprint(check)) {
                        DeskProblem("Those characters don’t match. Check the code on your PC.")
                    }
                    Text(uiResources.getString(R.string.ui_pc_address), style = OrbitTheme.type.labelLarge)
                    Column(Modifier.selectableGroup()) {
                        for (address in preview.addresses) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = space.touch).selectable(
                                    selected = selected == address, role = Role.RadioButton, onClick = { selected = address }
                                ), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(space.s)
                            ) {
                                RadioButton(selected == address, null)
                                Text(if (address.tailnet) "Tailscale ${address.host}" else address.host)
                            }
                        }
                    }
                }
                if (selected?.tailnet == true) DeskHint("Use this address only if both devices are on your Tailscale network.")
                Button(onClick = {
                    val address = selected ?: return@Button
                    offer = null
                    controller.connect(preview, address)
                }, modifier = Modifier.fillMaxWidth(), enabled = selected != null && preview.matchesFingerprint(check), shape = OrbitButtonShape) { Text(uiResources.getString(R.string.ui_pair_this_phone)) }
                TextButton(::reset) { Text(uiResources.getString(R.string.ui_use_another_code)) }
            }
            else -> {
                val cameraAvailable = LocalContext.current.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
                PairingStart(cameraAvailable, camera, pickImage)
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        if (it.length <= DeskOffer.MAX_LENGTH) {
                            input = it
                            issue = null
                        } else issue = "That code is too long. Copy just the pairing code."
                    },
                    // A hidden code has no readable text, so name the field for TalkBack the way the fingerprint check is.
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = uiResources.getString(R.string.ui_pairing_code) },
                    label = { Text(uiResources.getString(R.string.ui_pairing_code)) },
                    singleLine = true,
                    // Enter reviews the code, so the keyboard never has to close to reach the button below it.
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { if (input.isNotBlank()) review(input) }),
                    visualTransformation = PasswordVisualTransformation(),
                    shape = OrbitTheme.shapes.m
                )
                issue?.let { DeskProblem(it) }
                Button({ review(input) }, Modifier.fillMaxWidth(), enabled = input.isNotBlank(), shape = OrbitButtonShape) {
                    Text(uiResources.getString(R.string.ui_review_code))
                }
                DeskHint("Pair only with a PC you control. You can disconnect or revoke access at any time.")
            }
        }
    }
    if (forget) AlertDialog(
        onDismissRequest = { forget = false },
        title = { Text(uiResources.getString(R.string.ui_forget_this_pc_bf7bd0)) },
        text = { Text(uiResources.getString(R.string.ui_this_deletes_the_pairing_key_on_this_phone_revoke)) },
        confirmButton = {
            TextButton({
                forget = false
                DesktopAlertService.stop(context, clearNotices = true)
                controller.forget()
            }) { Text(uiResources.getString(R.string.ui_forget_pc)) }
        },
        dismissButton = { TextButton({ forget = false }) { Text(uiResources.getString(R.string.saved_prompts_cancel)) } }
    )
}

@Composable
internal fun DeskConnectionProgress(reconnecting: Boolean, cancel: () -> Unit) {
    val uiResources = LocalResources.current
    if (reconnecting) {
        DeskLoading("Reconnecting to your PC…")
        DeskHint("Check Wi-Fi or Tailscale and keep Orbit Desktop open. Orbit won’t resend any actions.")
    } else {
        DeskLoading("Connecting securely…")
        DeskHint("Keep Orbit Desktop open on your PC.")
    }
    OutlinedButton(cancel, shape = OrbitButtonShape) { Text(uiResources.getString(R.string.ui_cancel_connection)) }
}

@Composable
internal fun PairingStart(hasCamera: Boolean, camera: () -> Unit, pickImage: () -> Unit) {
    val uiResources = LocalResources.current
    DeskIntro(OrbitIcons.Phone, "Step 1 of 2: Connect", "Pair with your PC",
        "Follow tasks, send guidance and review changes without leaving your phone.")
    DeskCard {
        DeskHeading("On your computer")
        Text(uiResources.getString(R.string.ui_open_phone_in_orbit_desktop_turn_on_phone_access),
            style = OrbitTheme.type.bodyMedium)
        DeskHint("Use the same local network or Tailscale. Keep the code private. It expires in five minutes.")
    }
    DeskHeading("On this phone")
    if (hasCamera) {
        OrbitButton("Photograph QR code", camera, Modifier.fillMaxWidth(),
            size = OrbitButtonSize.L, leadingIcon = OrbitIcons.Camera)
        DeskHint("Orbit reads the photo here, then deletes its temporary copy.")
    }
    OrbitButton("Choose QR image", pickImage, Modifier.fillMaxWidth(), leadingIcon = OrbitIcons.Image,
        style = if (hasCamera) OrbitButtonStyle.Secondary else OrbitButtonStyle.Primary)
    DeskHint("Or paste the pairing code from your PC.")
}

/** An existing Companion link is a separate grant, even if both links point to the same computer. */
@Composable
internal fun DeskFileLink(open: () -> Unit, hasDesktopFiles: Boolean = false) {
    DeskCard {
        DeskHeading("PC files")
        DeskHint("Read files in folders your PC shares. Your PC approves each read.")
        OrbitButton("Open PC files", open,
            Modifier.fillMaxWidth(), leadingIcon = OrbitIcons.Folder,
            style = OrbitButtonStyle.Secondary, size = OrbitButtonSize.L)
    }
}
