package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitNotices
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.hydrogen.ai.R
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.update.UpdateCheck
import com.hydrogen.ai.update.releasePageIntent
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Checks when Pagoda comes to the front or the user says yes. Saying no stops a request that is still running. The first
 * new version is also when Android is asked for notifications: before that there is nothing to notify about.
 */
@Composable
internal fun UpdateCheckEffect(updates: UpdateCheck) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { updates.announce() }
    LaunchedEffect(updates, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            updates.state.map { it.allowed == true }.distinctUntilChanged().collectLatest { allowed ->
                if (!allowed) return@collectLatest
                updates.checkIfDue()
                val missing = Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                    context, Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
                if (missing && updates.takePermissionRequest()) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

/** The answer to the question about new versions, or null when it should not be asked now. */
@Composable
internal fun rememberUpdateQuestion(updates: UpdateCheck?, configured: Boolean, chats: List<Conversation>): ((Boolean) -> Unit)? {
    if (updates == null) return null
    val state by updates.state.collectAsStateWithLifecycle()
    if (state.allowed != null || !configured) return null
    val done = remember(chats) {
        // Stops at the third, so a long history is not read again with every word of a reply.
        chats.asSequence().flatMap { it.messages.asSequence() }
            .filter { it.role == MessageRole.ASSISTANT && it.status == MessageStatus.COMPLETED }
            .take(UpdateCheck.REPLIES_BEFORE_ASKING).count()
    }
    return if (updates.mayAsk(done)) updates::allow else null
}

/** Settings can change either answer. */
@Composable
internal fun updateNotice(onAnswer: (Boolean) -> Unit): ChatNotice {
    val uiResources = LocalResources.current
    return ChatNotice(NoticeKind.INFO, uiResources.getString(R.string.update_question),
        ChatNoticeAction(uiResources.getString(R.string.update_question_yes)) { onAnswer(true) },
        ChatNoticeAction(uiResources.getString(R.string.update_question_no)) { onAnswer(false) })
}

internal fun openReleasePage(context: Context) {
    try {
        context.startActivity(releasePageIntent())
    } catch (_: ActivityNotFoundException) {
        OrbitNotices.show(context.getString(R.string.update_no_browser))
    }
}
