package com.hydrogen.ai.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationListTools
import com.hydrogen.ai.model.Project
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

internal data class LibrarySearch(
    val results: ConversationListTools.LibraryResults? = null,
    val failed: Boolean = false
)

/**
 * A new query drops old hits immediately and cancels their scan. Streaming deltas instead wait for the
 * current scan and coalesce, so a long response never prevents a result from arriving.
 */
@Composable
internal fun rememberLibrarySearch(
    query: String,
    conversations: List<Conversation>,
    projects: List<Project>,
    attempt: Int
): LibrarySearch {
    var state by remember(query, projects, attempt) { mutableStateOf(LibrarySearch()) }
    val current by rememberUpdatedState(conversations)
    LaunchedEffect(query, projects, attempt) {
        snapshotFlow { current }.conflate().collect { snapshot ->
            state = try {
                val results = withContext(Dispatchers.Default) {
                    ConversationListTools.searchLibrary(snapshot, projects, query) { ensureActive() }
                }
                LibrarySearch(results)
            } catch (e: CancellationException) {
                throw e
            } catch (_: RuntimeException) {
                LibrarySearch(failed = true)
            }
        }
    }
    return state
}
