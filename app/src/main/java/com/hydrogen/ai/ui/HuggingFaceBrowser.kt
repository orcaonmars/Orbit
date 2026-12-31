package com.hydrogen.ai.ui

import android.icu.text.CompactDecimalFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.core.net.toUri
import com.hydrogen.ai.R
import com.hydrogen.ai.model.offline.HubModelLink
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitIconButton
import com.hydrogen.ai.ui.components.OrbitListRow
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.components.OrbitSearchField
import com.hydrogen.ai.ui.components.OrbitSheet
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.net.URI
import java.text.NumberFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal data class BrowserModel(val repo: String, val downloads: Long)

/** Receives only public GGUF results. Search and file lookup run off the main thread. */
internal interface BrowserCatalog {
    fun search(query: String, maxParameters: Long): List<BrowserModel>
    fun webSearch(query: String, maxParameters: Long): URI
    fun files(repo: String): BrowserFiles
    fun files(link: HubModelLink): BrowserFiles = files(link.repo)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HuggingFaceBrowser(
    catalog: BrowserCatalog,
    maxParameters: Long,
    initialLink: String = "",
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val space = OrbitTheme.space
    var input by rememberSaveable(initialLink) { mutableStateOf(initialLink) }
    val query = input.trim()
    val link = remember(query) { HubModelLink.parse(query) }
    var repo by rememberSaveable(initialLink, maxParameters) { mutableStateOf<String?>(null) }
    var linkError by remember(repo, query) { mutableStateOf(false) }
    fun open(uri: URI?) {
        linkError = uri?.scheme != "https" || uri.rawAuthority != "huggingface.co" ||
            !openWebPage(context, uri.toASCIIString())
    }
    val scroll = rememberLazyListState()
    LaunchedEffect(query, maxParameters) { scroll.scrollToItem(0) }

    OrbitSheet(onDismiss = onDismiss) {
        val current = repo
        val focus = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        val review: (String) -> Unit = {
            keyboard?.hide()
            focus.clearFocus()
            repo = it
        }
        BackHandler(enabled = current != null) { repo = null }
        Column(Modifier.widthIn(max = OrbitTheme.width.page).fillMaxSize().imePadding().padding(horizontal = space.l),
            verticalArrangement = Arrangement.spacedBy(space.m)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (current != null) {
                    OrbitIconButton(OrbitIcons.ArrowBack, stringResource(R.string.hub_browser_results), { repo = null })
                }
                Text(stringResource(R.string.hub_browser_title), Modifier.weight(1f).semantics { heading() },
                    style = OrbitTheme.type.titleLarge)
                OrbitIconButton(OrbitIcons.Close, stringResource(R.string.ui_close), onDismiss)
            }
            if (linkError) OrbitProblem(stringResource(R.string.hub_browser_web_error))
            if (maxParameters <= 0L) {
                OrbitProblem(stringResource(R.string.hub_browser_unknown_limit))
            } else if (current != null) {
                key(current, catalog, maxParameters) {
                    val page = readPage {
                        if (link?.repo == current) catalog.files(link) else catalog.files(current)
                    }
                    val files = page.result?.getOrNull()
                    if (files == null) PageStatus(page)
                    else ModelFilePicker(current, files, ::open) { repo = null }
                }
            } else {
                OrbitSearchField(input, { input = it.take(4097).dropLastWhile(Char::isHighSurrogate) },
                    stringResource(R.string.hub_browser_search), stringResource(R.string.ui_clear_search))
                if (link != null) {
                    // Sharing or pasting a link is not consent to contact a server.
                    key(link) {
                        Column(
                            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(space.m)
                        ) {
                            Text(link.repo, style = OrbitTheme.type.titleSmall)
                            link.file?.let { Text(it, style = OrbitTheme.type.bodySmall) }
                        }
                    }
                    OrbitButton(stringResource(R.string.hub_browser_review), { review(link.repo) },
                        Modifier.fillMaxWidth().padding(bottom = space.s))
                } else if (looksLikeLink(query)) {
                    OrbitProblem(stringResource(R.string.hub_browser_link_error))
                } else if (query.length > 120) {
                    OrbitProblem(stringResource(R.string.hub_browser_long))
                } else key(query, maxParameters, catalog) {
                    ModelResults(catalog, query, maxParameters, scroll, ::open, review)
                }
            }
        }
    }
}

internal fun looksLikeLink(query: String) = "://" in query || '/' in query && (
    query.startsWith("hf.co", true) || query.startsWith("huggingface.co", true)) ||
    query.startsWith("https:", true) || query.startsWith("http:", true) || query.startsWith("www.", true)

@Composable
private fun ModelResults(
    catalog: BrowserCatalog,
    query: String,
    maxParameters: Long,
    scroll: LazyListState,
    open: (URI?) -> Unit,
    select: (String) -> Unit
) {
    val page = readPage(debounce = query.isNotEmpty()) {
        catalog.search(query, maxParameters).sortedByDescending { it.downloads }.distinctBy { it.repo }
    }
    val models = page.result?.getOrNull()
    val locale = LocalResources.current.configuration.locales[0]
    val cap = remember(maxParameters, locale) {
        CompactDecimalFormat.getInstance(locale, CompactDecimalFormat.CompactStyle.SHORT).format(maxParameters)
    }
    val count = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val space = OrbitTheme.space
    LazyColumn(state = scroll, verticalArrangement = Arrangement.spacedBy(space.s),
        contentPadding = PaddingValues(bottom = space.l)) {
        item {
            Text(stringResource(R.string.hub_browser_scope, cap), color = OrbitTheme.colors.muted,
                style = OrbitTheme.type.bodySmall)
        }
        item {
            OrbitButton(stringResource(R.string.hub_browser_web),
                { open(publicResults(catalog.webSearch(query, maxParameters))) },
                Modifier.fillMaxWidth(), style = OrbitButtonStyle.Secondary)
        }
        when {
            models == null -> item { PageStatus(page) }
            models.isEmpty() -> item {
                val message = if (query.isEmpty()) R.string.hub_browser_empty else R.string.hub_browser_none
                Text(stringResource(message), color = OrbitTheme.colors.muted, style = OrbitTheme.type.bodyMedium)
            }
            else -> items(models, key = { it.repo }) { model ->
                OrbitListRow(model.repo, onClick = { select(model.repo) },
                    subtitle = LocalResources.current.getQuantityString(R.plurals.hub_browser_downloads,
                        model.downloads.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), count.format(model.downloads)),
                    showChevron = true)
            }
        }
    }
}

/** The website includes gated results by default, independently of the API. */
private fun publicResults(page: URI): URI? {
    if (page.scheme != "https" || page.rawAuthority != "huggingface.co" || page.path != "/models") return null
    val source = page.toASCIIString().toUri()
    val target = source.buildUpon().clearQuery()
    for (name in source.queryParameterNames - "gated") {
        val value = source.getQueryParameter(name) ?: continue
        // An empty search parameter is valid in the API but the website rejects it.
        if (name != "search" || value.isNotBlank()) target.appendQueryParameter(name, value)
    }
    return URI.create(target.appendQueryParameter("gated", "false").build().toString())
}

private class Page<T>(val result: Result<T>?, val retry: () -> Unit)

@Composable
private fun <T> readPage(debounce: Boolean = false, read: () -> T): Page<T> {
    var attempt by remember { mutableIntStateOf(0) }
    var response by remember(attempt) { mutableStateOf<Result<T>?>(null) }
    LaunchedEffect(attempt) {
        if (debounce && attempt == 0) delay(300)
        response = try {
            Result.success(withContext(Dispatchers.IO) { read() })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
    return Page(response) { attempt++ }
}

@Composable
private fun PageStatus(page: Page<*>) {
    if (page.result?.isFailure == true) {
        Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)) {
            OrbitProblem(stringResource(R.string.hub_browser_error))
            OrbitButton(stringResource(R.string.reply_try_again), page.retry, Modifier.fillMaxWidth())
        }
        return
    }
    var elapsed by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            elapsed++
        }
    }
    if (elapsed == 0) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
        OrbitIndicator(spinning = true)
        val text = if (elapsed < 3) stringResource(R.string.ui_loading_models)
            else stringResource(R.string.hub_browser_wait, elapsed)
        Text(text, style = OrbitTheme.type.bodyMedium)
    }
}
