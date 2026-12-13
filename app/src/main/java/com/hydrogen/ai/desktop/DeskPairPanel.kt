package com.hydrogen.ai.desktop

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.hydrogen.ai.ui.OrbitButtonShape
import com.hydrogen.ai.ui.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.delay

@Composable
internal fun DeskPairPanel(controller: DeskController, active: Boolean) {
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
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(space.l),
        verticalArrangement = Arrangement.spacedBy(space.l)
    ) {
        when {
            controller.connecting -> {
                DeskHeading("Connecting securely")
                DeskHint("Keep Orbit Desktop open on your PC.")
                OutlinedButton(controller::disconnect, shape = OrbitButtonShape) { Text("Cancel connection") }
            }
            controller.busy -> DeskHint("Checking for a saved pairing…")
            saved != null || controller.unreadable -> {
                if (saved != null) {
                    DeskCard {
                        DeskHeading(saved.name)
                        DeskHint(saved.host)
                        Text("PC fingerprint", style = OrbitTheme.type.labelLarge)
                        Text(saved.pcPrint, fontFamily = FontFamily.Monospace)
                        Text("Phone fingerprint", style = OrbitTheme.type.labelLarge)
                        Text(saved.phonePrint, fontFamily = FontFamily.Monospace)
                    }
                    Button({ controller.connect() }, Modifier.fillMaxWidth(), shape = OrbitButtonShape) { Text("Connect to PC") }
                }
                DeskHint("To revoke this phone, open Phone on the PC and choose Revoke next to the matching fingerprint.")
                TextButton({ forget = true }) { Text("Forget this PC", color = OrbitTheme.colors.negative) }
            }
            preview != null -> {
                var selected by remember(preview) { mutableStateOf(preview.addresses.firstOrNull { !it.tailnet }) }
                var check by remember(preview) { mutableStateOf("") }
                DeskHeading("Pair with ${preview.name}?")
                DeskHint("Only use a code you opened yourself on a trusted PC. This phone will be able to review and approve changes in shared folders.")
                DeskCard {
                    Text("PC fingerprint", style = OrbitTheme.type.labelLarge)
                    Text(preview.fingerprint.dropLast(4) + "••••", fontFamily = FontFamily.Monospace)
                    DeskHint("Compare the first three groups with the PC fingerprint next to the QR code. Enter the last group from your PC.")
                    OutlinedTextField(check, { value ->
                        if (value.length <= 4 && value.all { it in "0123456789abcdefABCDEF" }) check = value.uppercase()
                    }, Modifier.fillMaxWidth(), label = { Text("Last four characters") }, singleLine = true,
                        isError = check.length == 4 && !preview.matchesFingerprint(check))
                    if (check.length == 4 && !preview.matchesFingerprint(check)) {
                        Text("Fingerprint mismatch. Check the code on your PC.", color = OrbitTheme.colors.negative)
                    }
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
                }, modifier = Modifier.fillMaxWidth(), enabled = selected != null && preview.matchesFingerprint(check), shape = OrbitButtonShape) { Text("Pair this phone") }
                TextButton(::reset) { Text("Use another code") }
            }
            else -> {
                Text("Bring your tasks along", style = OrbitTheme.type.headlineSmall)
                DeskHint("Start a plan, follow progress and review changes in the folders you share from Orbit Desktop.")
                DeskCard {
                    DeskHeading("On your computer")
                    Text("Open Phone in Orbit Desktop. Turn on phone access and choose Show pairing code.", style = OrbitTheme.type.bodyMedium)
                    DeskHint("Use the same local network. Each code is private and expires in five minutes.")
                }
                val cameraAvailable = LocalContext.current.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
                if (cameraAvailable) {
                    OutlinedButton(camera, Modifier.fillMaxWidth(), shape = OrbitButtonShape) {
                        Icon(OrbitIcons.Camera, null, Modifier.padding(end = space.s))
                        Text("Photograph the QR code")
                    }
                    DeskHint("Take a close photo with your camera app. Orbit reads it locally and deletes the temporary photo.")
                }
                OutlinedButton(pickImage, Modifier.fillMaxWidth(), shape = OrbitButtonShape) { Text("Choose QR image") }
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        if (it.length <= DeskOffer.MAX_LENGTH) {
                            input = it
                            issue = null
                        } else issue = "That code is too long. Copy just the pairing code."
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Paste pairing code") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(),
                    shape = OrbitTheme.shapes.m
                )
                issue?.let { Text(it, color = OrbitTheme.colors.negative, style = OrbitTheme.type.bodyMedium) }
                Button({ review(input) }, Modifier.fillMaxWidth(), enabled = input.isNotBlank(), shape = OrbitButtonShape) {
                    Text("Review code")
                }
                DeskHint("Preview for Orbit Desktop with phone link v1. Keep using Orbit PC Companion for the Python app.")
            }
        }
    }
    if (forget) AlertDialog(
        onDismissRequest = { forget = false },
        title = { Text("Forget this PC?") },
        text = { Text("This deletes the pairing key on this phone. Revoke the phone on the PC too. Running tasks will continue.") },
        confirmButton = { TextButton({ forget = false; controller.forget() }) { Text("Forget PC") } },
        dismissButton = { TextButton({ forget = false }) { Text("Cancel") } }
    )
}
