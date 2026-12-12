package com.hydrogen.ai.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hydrogen.ai.model.PhotoReadingPlan
import com.hydrogen.ai.ui.theme.OrbitAccents
import com.hydrogen.ai.ui.theme.OrbitPalettes
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.delay

/** Only a storyboard. The real batching policy supplies the ranges, but no photos or chat are created. */
internal class EclipseSample private constructor(private val step: Int?) {
    companion object {
        const val COUNT = 200
        const val MATCH = 147
        private val parts = PhotoReadingPlan.rounds(COUNT, cap = 8)
        val readingRequests = parts.size
        val Ready = EclipseSample(null)
        // Retain just the position on rotation, including the ready and answered screens.
        val PositionSaver = Saver<EclipseSample, Int>(
            save = { it.step ?: -1 },
            restore = { if (it in 0..parts.size) EclipseSample(it) else Ready }
        )
    }

    val answered = step == parts.size
    val progress = step?.let(parts::getOrNull)?.let { range ->
        PhotoReadingStatus(
            replyId = "eclipse-sample",
            label = PhotoReadingPlan.progressLabel(range.first + 1, range.last + 1, COUNT),
            fraction = step.toFloat() / parts.size
        )
    }

    fun advance(): EclipseSample = if (step == null || answered) this else EclipseSample(step + 1)

    fun onAction(reducedMotion: Boolean): EclipseSample = when {
        answered -> Ready
        reducedMotion || progress != null -> EclipseSample(parts.size)
        else -> EclipseSample(0)
    }
}

@Composable
internal fun EclipseSampleButton() {
    var open by rememberSaveable { mutableStateOf(false) }
    FilledTonalButton(
        onClick = { open = true },
        shape = OrbitButtonShape,
        modifier = Modifier.heightIn(min = OrbitTheme.space.touch)
    ) {
        Icon(OrbitIcons.Play, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(OrbitTheme.space.s))
        Text("Try a sample")
    }
    if (open) EclipseSampleDialog(onDismiss = { open = false })
}

@Composable
private fun EclipseSampleDialog(onDismiss: () -> Unit) {
    val orbit = OrbitTheme.colors
    val space = OrbitTheme.space
    val reducedMotion = rememberReducedMotion()
    // Leaving the dialog discards the sample and cancels the timer.
    var sample by rememberSaveable(stateSaver = EclipseSample.PositionSaver) { mutableStateOf(EclipseSample.Ready) }
    val progress = sample.progress
    val answered = sample.answered
    val scroll = rememberScrollState()
    // On short screens, keep the newest part of the exchange above the action buttons.
    LaunchedEffect(answered, progress != null, scroll.maxValue) {
        scroll.scrollTo(if (answered || progress != null) scroll.maxValue else 0)
    }
    LaunchedEffect(sample, reducedMotion) {
        if (progress != null) {
            if (reducedMotion) {
                sample = sample.onAction(reducedMotion = true)
            } else {
                delay(540)
                sample = sample.advance()
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(space.l).widthIn(max = 420.dp).fillMaxWidth(),
            shape = OrbitTheme.shapes.xxl,
            color = orbit.raised
        ) {
            Column(Modifier.padding(space.l), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(
                    modifier = Modifier.weight(1f, fill = false).verticalScroll(scroll),
                    verticalArrangement = Arrangement.spacedBy(space.m)
                ) {
                    Text(
                        "Eclipse hunt",
                        style = MaterialTheme.typography.titleLarge,
                        color = orbit.text,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        "Scripted demo. No photos leave your phone and no model is called.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = orbit.muted
                    )
                    EclipseIllustration(
                        coverage = if (answered) 1f else (progress?.fraction ?: 0f),
                        reducedMotion = reducedMotion
                    )
                    Column(
                        modifier = Modifier.align(Alignment.End).background(orbit.bubble, OrbitTheme.shapes.bubble)
                            .padding(horizontal = space.l, vertical = space.m),
                        verticalArrangement = Arrangement.spacedBy(space.xs)
                    ) {
                        Text(
                            "${EclipseSample.COUNT} eclipse photos",
                            style = MaterialTheme.typography.labelMedium,
                            color = orbit.muted
                        )
                        Text("Which photo shows totality?", style = MaterialTheme.typography.bodyLarge, color = orbit.text)
                    }
                    if (progress != null) PhotoReadingIndicator(progress)
                    if (answered) {
                        Column(
                            modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                            verticalArrangement = Arrangement.spacedBy(space.xs)
                        ) {
                            Text(
                                "Sample answer · Photo ${EclipseSample.MATCH}",
                                color = orbit.accent,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                "The Moon covers the Sun’s disk. A bright corona surrounds it.",
                                color = orbit.text,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        Text(
                            "In a real chat with an eight-image limit and grids, Orbit would make " +
                                "${EclipseSample.readingRequests} requests to read the photos and one to answer. " +
                                "Your provider may charge for each.",
                            color = orbit.muted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                Spacer(Modifier.height(space.m))
                Button(
                    onClick = { sample = sample.onAction(reducedMotion) },
                    shape = OrbitButtonShape,
                    modifier = Modifier.fillMaxWidth().heightIn(min = space.touch)
                ) {
                    Text(when {
                        answered -> "Try again"
                        progress != null -> "Show answer"
                        reducedMotion -> "Show sample answer"
                        else -> "Play sample"
                    })
                }
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = space.touch)) {
                    Text("Back to setup")
                }
            }
        }
    }
}

/** A drawn solar disk, Moon and corona. The colors belong to the illustration, independent of the app theme. */
@Composable
private fun EclipseIllustration(coverage: Float, reducedMotion: Boolean) {
    val phase by animateFloatAsState(
        targetValue = coverage,
        animationSpec = tween(if (reducedMotion) 0 else 500),
        label = "Eclipse phase"
    )
    val description = if (coverage == 1f) "Total solar eclipse" else "Partial solar eclipse"
    Canvas(
        Modifier.fillMaxWidth().height(114.dp).clip(OrbitTheme.shapes.l)
            .semantics { contentDescription = description }
    ) {
        val radius = size.minDimension * 0.26f
        val sky = OrbitPalettes.Midnight.bg
        val sun = OrbitAccents.Sun.nightFill
        drawRect(sky)
        repeat(50) { i ->
            val star = Offset(size.width * (i * 47 % 97) / 97f, size.height * (i * i % 101) / 101f)
            drawCircle(Color.White.copy(alpha = .18f + i % 5 * .1f), (.36f + i % 3 * .15f).dp.toPx(), star)
        }
        drawCircle(
            Brush.radialGradient(
                0f to Color.White, .31f to OrbitPalettes.Night.text, .35f to sun.copy(alpha = .76f),
                .52f to OrbitAccents.Nebula.nightFill.copy(alpha = .13f), 1f to Color.Transparent,
                center = center, radius = radius * 3.1f
            ),
            radius = radius * 3.1f
        )
        drawCircle(
            Brush.radialGradient(listOf(sun, lerp(sun, Color.White, .45f), Color.White), center, radius),
            radius = radius
        )
        val shift = (1f - phase) * radius
        // Cover the bright disk at totality. A smaller Moon would leave an annular eclipse.
        drawCircle(sky, radius * 1.04f, center + Offset(shift, -.35f * shift))
    }
}
