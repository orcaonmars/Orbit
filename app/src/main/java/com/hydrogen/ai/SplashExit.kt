package com.hydrogen.ai

/** Leave ownership with the system when the app has no exit animation to draw. */
internal fun <Screen> configureSplashExit(
    motionEnabled: () -> Boolean,
    onExit: ((Screen) -> Unit) -> Unit,
    remove: (Screen) -> Unit,
    fade: (Screen) -> Unit,
) {
    if (!motionEnabled()) return
    onExit { screen -> if (motionEnabled()) fade(screen) else remove(screen) }
}
