package com.hydrogen.ai.desktop

import com.hydrogen.ai.ui.theme.OrbitIcons
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hydrogen.ai.ui.orbitArrival
import com.hydrogen.ai.ui.theme.OrbitTheme
import androidx.compose.ui.unit.dp

internal object DesktopEntry {
    const val enabled = true
    fun forget(context: Context) = DeskVault(context).forget()

    /** Whether an Orbit Desktop pairing is saved. Used by the privacy page, which must not decrypt anything. */
    fun isPaired(context: Context): Boolean = DeskVault(context).hasPairing()

    @Composable
    fun Panel(onClose: () -> Unit) {
        val context = LocalContext.current.applicationContext
        val scope = rememberCoroutineScope()
        val controller = remember { DeskController(scope, DeskVault(context)) }
        val owner = LocalLifecycleOwner.current
        var active by remember { mutableStateOf(false) }
        DisposableEffect(owner) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        active = true
                        controller.load()
                    }
                    Lifecycle.Event.ON_STOP -> {
                        active = false
                        controller.disconnect()
                    }
                    else -> Unit
                }
            }
            owner.lifecycle.addObserver(observer)
            onDispose {
                owner.lifecycle.removeObserver(observer)
                controller.disconnect()
            }
        }
        val close = { controller.disconnect(); onClose() }
        val task = controller.task
        val info = controller.info
        val back: () -> Unit = if (task != null && !controller.busy) controller::backToTasks else close
        Dialog(
            onDismissRequest = back,
            properties = DialogProperties(
                usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
                securePolicy = SecureFlagPolicy.SecureOn, dismissOnClickOutside = false
            )
        ) {
            val space = OrbitTheme.space
            Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg) {
                Column(
                    Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = space.xs, vertical = space.xs),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (task != null) {
                            IconButton(onClick = controller::backToTasks, enabled = !controller.busy) {
                                Icon(OrbitIcons.ArrowBack, "All desktop tasks")
                            }
                        } else {
                            Icon(OrbitIcons.Computer, null, Modifier.padding(space.m), tint = OrbitTheme.colors.accent)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Orbit Desktop", Modifier.semantics { heading() }, style = OrbitTheme.type.titleMedium)
                            if (info != null) Text(
                                "Connected to ${info.name}", color = OrbitTheme.colors.muted, style = OrbitTheme.type.bodySmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (info != null) IconButton(onClick = controller::refresh, enabled = !controller.busy) {
                            Icon(OrbitIcons.Refresh, "Refresh desktop")
                        }
                        IconButton(onClick = close) { Icon(OrbitIcons.Close, "Close desktop") }
                    }
                    if (info != null && task == null) {
                        Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = space.l),
                            horizontalArrangement = Arrangement.spacedBy(space.s)) {
                            FilterChip(!controller.showingFleet, { controller.showFleet(false) },
                                { Text("Projects") }, enabled = !controller.busy)
                            FilterChip(controller.showingFleet, { controller.showFleet(true) },
                                { Text("Task fleet") }, enabled = !controller.busy)
                        }
                    }
                    // A refresh must not push the entire task or pairing form down.
                    androidx.compose.foundation.layout.Box(Modifier.widthIn(max = 720.dp).fillMaxWidth().height(4.dp)) {
                        if (controller.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    controller.problem?.let {
                        Text(it, Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(space.l)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                            style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.negative)
                    }
                    val page = task?.summary?.id ?: if (info == null) "pair" else if (controller.showingFleet) "fleet" else "tasks"
                    Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().weight(1f).orbitArrival(page)) {
                        when {
                            task != null -> DeskTaskPanel(controller, task)
                            info != null && controller.showingFleet -> DeskFleetPanel(controller)
                            info != null -> DeskTasks(controller, info)
                            else -> DeskPairPanel(controller, active)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DeskCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = OrbitTheme.shapes.l, color = OrbitTheme.colors.surface) {
        Column(Modifier.padding(OrbitTheme.space.l), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s), content = content)
    }
}

@Composable
internal fun DeskHeading(text: String) {
    Text(text, Modifier.semantics { heading() }, style = OrbitTheme.type.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun DeskHint(text: String) {
    Text(text, color = OrbitTheme.colors.muted, style = OrbitTheme.type.bodyMedium)
}
