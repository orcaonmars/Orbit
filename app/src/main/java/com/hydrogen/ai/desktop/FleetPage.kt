package com.hydrogen.ai.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal const val PAGE_LIMIT = 511

private val hostLabel = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
private val numericEnding = Regex("[0-9]+|0x[0-9a-f]*")
private val pagePath = Regex("[A-Za-z0-9_~./-]*")
private val privateEndings = setOf(
    "localhost", "local", "internal", "lan", "home", "corp", "intranet",
    "onion", "arpa", "invalid", "test", "example"
)

/** Syntax only. Never resolve, fetch or preview a page on the phone. Desktop checks DNS after review. */
internal fun fleetPageAddress(value: String): String? {
    if (value.length > PAGE_LIMIT || !value.startsWith("https://", ignoreCase = true) ||
        value.any { it.code !in 33..126 }) return null
    val rest = value.drop(8)
    val host = rest.substringBefore('/').lowercase()
    val labels = host.split('.')
    if (host.length > 253 || labels.size < 2 || labels.any { !hostLabel.matches(it) } ||
        labels.last() in privateEndings || numericEnding.matches(labels.last())) return null
    val path = rest.substringAfter('/', "")
    if (!pagePath.matches(path) || path.split('/').any { it == "." || it == ".." }) return null
    return "https://$host/$path"
}

internal fun fleetPageProvider(provider: String) = provider in fleetProviders && provider != "any" && provider != "custom"

internal fun fleetPageModel(model: String): Boolean =
    model.length <= 256 && model.isNotBlank() && model.trim().all { it.code in 32..126 }

/** In-memory form identity. A fresh form can never send a prior choice. */
internal class FleetPageReview {
    var address by mutableStateOf("")
        private set
    var tooLong by mutableStateOf(false)
        private set

    fun edit(value: String) {
        // Never silently shorten a pasted address into another valid destination.
        tooLong = value.length > PAGE_LIMIT
        address = if (tooLong) "" else value
    }
}
