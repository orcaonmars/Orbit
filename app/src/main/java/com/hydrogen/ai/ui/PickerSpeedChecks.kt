package com.hydrogen.ai.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hydrogen.ai.R
import com.hydrogen.ai.network.PhoneModelSpeedTest
import com.hydrogen.ai.ui.components.PhoneModelSpeedTestAction
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class PickerSpeedChecks {
    var running by mutableStateOf<String?>(null)
    var message by mutableStateOf<Pair<String, Int>?>(null)
    var job: Job? = null
}

@Composable
internal fun rememberPickerSpeedChecks(): PickerSpeedChecks {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val checks = remember(lifecycle) { PickerSpeedChecks() }
    DisposableEffect(lifecycle, checks) {
        val guard = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) checks.job?.cancel() }
        lifecycle.addObserver(guard)
        onDispose { lifecycle.removeObserver(guard); checks.job?.cancel() }
    }
    return checks
}

@Composable
internal fun TestInstalledPhoneSpeed(id: String, name: String, checks: PickerSpeedChecks, enabled: Boolean, refresh: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val latestRefresh by rememberUpdatedState(refresh)
    PhoneModelSpeedTestAction(running = checks.running == id, modelName = name, enabled = enabled && checks.running == null, onTest = {
        if (checks.running == null && enabled && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            checks.running = id
            checks.message = null
            checks.job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    val result = PhoneModelSpeedTest.run(ctx, id)
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                        checks.message = id to if (result != null) R.string.phone_speed_test_saved else R.string.phone_speed_test_empty
                        if (result != null) latestRefresh()
                    }
                } catch (stop: CancellationException) { throw stop }
                  catch (_: Exception) { checks.message = id to R.string.phone_speed_test_empty }
                finally { checks.running = null }
            }
        }
    })
    checks.message?.takeIf { it.first == id }?.let {
        Text(stringResource(it.second), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted)
    }
}
