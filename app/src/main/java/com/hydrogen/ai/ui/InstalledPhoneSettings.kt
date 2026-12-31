package com.hydrogen.ai.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.hydrogen.ai.model.offline.ModelStore
import java.io.File

internal fun readInstalledPhoneSettings(filesDir: File): List<ReadyPhoneFile> =
    ModelStore(filesDir).available().map { ReadyPhoneFile("gguf:${it.sha256}", it.file, it.size) }

@Composable
internal fun WithInstalledPhoneSettings(canSelect: Boolean, content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val read = remember(context) { { readInstalledPhoneSettings(context.filesDir) } }
    CompositionLocalProvider(LocalPhoneSettingsRegistry provides PhoneSettingsRegistry(read, canSelect), content = content)
}
