package com.hydrogen.ai.ui

import androidx.compose.runtime.staticCompositionLocalOf

internal data class ReadyPhoneFile(val id: String, val title: String, val bytes: Long)

/** A local-only, profile-scoped read. Null means this build has no runtime, not an empty registry. */
internal data class PhoneSettingsRegistry(val read: () -> List<ReadyPhoneFile>, val canSelect: Boolean)
internal val LocalPhoneSettingsRegistry = staticCompositionLocalOf<PhoneSettingsRegistry?> { null }
