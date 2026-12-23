package com.hydrogen.ai.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.update.UpdateCheck
import com.hydrogen.ai.update.releasePageIntent
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Checks when Orbit comes to the front or the user says yes. Saying no stops a request that is still running. */
@Composable
internal fun UpdateCheckEffect(updates: UpdateCheck) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(updates, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            updates.state.map { it.allowed == true }.distinctUntilChanged().collectLatest { if (it) updates.checkIfDue() }
        }
    }
}

/** Saves the answer. A yes also asks Android for notifications, once, because that is how the news arrives. */
@Composable
internal fun rememberUpdateAnswer(updates: UpdateCheck): (Boolean) -> Unit {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { updates.announce() }
    return { allowed ->
        updates.allow(allowed)
        if (allowed && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

/** Two equal buttons and no default. Back means no, and Settings can change either answer. */
@Composable
internal fun UpdateQuestion(onAnswer: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAnswer(false) },
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.update_question_title)) },
        text = { Text(stringResource(R.string.update_question_body), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
                OrbitButton(stringResource(R.string.update_question_yes), { onAnswer(true) },
                    Modifier.fillMaxWidth(), OrbitButtonStyle.Secondary)
                OrbitButton(stringResource(R.string.update_question_no), { onAnswer(false) },
                    Modifier.fillMaxWidth(), OrbitButtonStyle.Secondary)
            }
        }
    )
}

internal fun openReleasePage(context: Context) {
    try {
        context.startActivity(releasePageIntent())
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, context.getString(R.string.update_no_browser), Toast.LENGTH_LONG).show()
    }
}
