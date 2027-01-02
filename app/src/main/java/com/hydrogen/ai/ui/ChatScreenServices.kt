package com.hydrogen.ai.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.hydrogen.ai.desktop.ChatSync
import com.hydrogen.ai.desktop.DesktopEntry
import com.hydrogen.ai.desktop.FileChatSyncStore
import com.hydrogen.ai.schedule.ScheduledPrompts
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

// Work that runs while the chat screen is open: sync with a paired PC, and answers to scheduled prompts.

@Composable
internal fun rememberChatSync(viewModel: ChatViewModel): ChatSync {
    val app = LocalContext.current.applicationContext
    val chatSync = remember(viewModel, app) {
        ChatSync(viewModel.syncChats, FileChatSyncStore(File(app.filesDir, FileChatSyncStore.NAME)))
    }
    val syncLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(chatSync, syncLifecycle) {
        syncLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch {
                viewModel.uiState.distinctUntilChanged { old, new ->
                    old.conversations === new.conversations && old.isSending == new.isSending && old.editingMessageId == new.editingMessageId
                }.collectLatest {
                    delay(1_000)
                    chatSync.changed()
                }
            }
            DesktopEntry.syncChats(app, chatSync)
        }
    }
    return chatSync
}

@Composable
internal fun rememberSchedule(viewModel: ChatViewModel, state: ChatUiState): ScheduledPrompts? {
    val schedule = (LocalContext.current.applicationContext as? com.hydrogen.ai.OrbitApp)?.scheduledPrompts
    val waiting = schedule?.state?.collectAsStateWithLifecycle()?.value?.waiting
    LaunchedEffect(schedule) { schedule?.load() }
    // Answers that came while Pagoda was closed become chats once the chats are open and nothing else is changing them.
    LaunchedEffect(schedule, waiting, state.isLoading, state.isSending) {
        while (schedule != null && schedule.state.value.waiting > 0 && !state.isLoading) {
            schedule.deliver(viewModel.syncChats)
            delay(5_000)
        }
    }
    return schedule
}
