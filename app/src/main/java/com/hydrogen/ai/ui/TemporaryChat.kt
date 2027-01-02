package com.hydrogen.ai.ui

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** What the banner and the start screen say in a temporary chat. One place, so they never disagree. */
internal object TemporaryChatCopy {
    const val TITLE = "Temporary chat"
    const val BANNER = "Temporary chat, no saved history or memory"
    const val PROFILE_OFF = "Temporary chat, profile off"
    const val PROFILE_ON = "Temporary chat, profile on"
    const val PROFILE_PAUSED = "Temporary chat, profile paused"
    const val START_LINE = "Pagoda won’t save this chat or use memory. Your provider may keep messages."
    const val ALLOW = "Use profile"
    const val EXCLUDE = "Turn off"
    const val MENU_START = "Temporary chat"
    const val MENU_END = "End temporary chat"
    const val KEPT = "Your message stays in this chat until you leave it"
    const val PARTIAL_KEPT = "Partial reply kept in this chat"
}

/**
 * #167: a temporary chat is never saved, so its failure card can't promise that the message is. Normal chats keep
 * the saved wording.
 */
internal fun temporaryFailureWording(sentence: String, temporary: Boolean): String =
    if (!temporary) sentence
    else sentence.replace("Your message is saved", TemporaryChatCopy.KEPT)
        .replace("Partial reply saved", TemporaryChatCopy.PARTIAL_KEPT)

/**
 * The temporary chat mark: a dashed ring with a dot in its opening, an orbit that leaves no trace.
 * Off, the dot is an empty outline; [on], both take the accent and the dot fills in. Decorative; callers
 * give screen readers the words.
 */
@Composable
fun TemporaryChatGlyph(
    on: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    color: Color = LocalContentColor.current
) {
    val accent = OrbitTheme.colors.accent
    val tint by animateColorAsState(if (on) accent else color, OrbitTheme.motion.tap(), label = "temporary-glyph")
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        val ringWidth = s * 0.085f
        val dotRadius = s * 0.14f
        val radius = s / 2f - dotRadius
        // Nine dashes and eight gaps along the ring, whatever the size.
        val step = (1.5 * PI * radius).toFloat() / 17f
        drawArc(
            tint,
            startAngle = REST_DEGREES + 45f,
            sweepAngle = 270f,
            useCenter = false,
            topLeft = center - Offset(radius, radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(
                width = ringWidth,
                cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(step, step))
            )
        )
        // In the opening, where the logo's dot rests.
        val rad = Math.toRadians(REST_DEGREES.toDouble())
        val dot = Offset(center.x + radius * cos(rad).toFloat(), center.y + radius * sin(rad).toFloat())
        if (on) {
            drawCircle(tint, radius = dotRadius, center = dot)
        } else {
            drawCircle(tint, radius = dotRadius - ringWidth / 2f, center = dot, style = Stroke(width = ringWidth))
        }
    }
}

/** Top bar switch on an empty chat: on starts a temporary chat, off goes back to where you were. */
@Composable
fun TemporaryChatToggle(on: Boolean, onChange: (Boolean) -> Unit) {
    val uiResources = LocalResources.current
    IconToggleButton(
        checked = on,
        onCheckedChange = onChange,
        modifier = Modifier.semantics {
            contentDescription = uiResources.getString(R.string.ui_temporary_chat)
            stateDescription = if (on) uiResources.getString(R.string.ui_on) else uiResources.getString(R.string.ui_off)
        }
    ) {
        TemporaryChatGlyph(on = on)
    }
}

/** The choice belongs to the active chat, never to a remembered or restored screen. */
@Composable
internal fun TemporaryChatBanner(
    state: ChatUiState,
    onChange: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiResources = LocalResources.current
    val chatId = state.activeConversation?.takeIf { it.temporary }?.id ?: return
    val orbit = OrbitTheme.colors
    val shape = OrbitTheme.shapes.l
    val space = OrbitTheme.space
    val hasProfile = !state.personal.isEmpty
    val included = state.temporaryProfileGrant != null
    val web = state.relayConfig.webSearchEnabled
    val canChange = hasProfile && !state.isSending && !state.isDeletingLocalData && !state.isLoading
    var reviewing by remember(chatId, state.personal, included, web, canChange) { mutableStateOf(false) }
    val label = when {
        !hasProfile -> uiResources.getString(R.string.ui_temporary_chat_no_saved_history_or_memory)
        included && web -> uiResources.getString(R.string.ui_temporary_chat_profile_paused)
        included -> uiResources.getString(R.string.ui_temporary_chat_profile_on)
        else -> uiResources.getString(R.string.ui_temporary_chat_profile_off)
    }
    Box(modifier.fillMaxWidth().padding(horizontal = space.l, vertical = space.xs), contentAlignment = Alignment.Center) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, if (included && !web) orbit.accent else orbit.line, shape)
                .then(if (hasProfile) Modifier.heightIn(min = space.touch).clickable(
                    enabled = canChange, role = Role.Button, onClickLabel = uiResources.getString(R.string.ui_review_profile_use)
                ) { reviewing = true } else Modifier.semantics(mergeDescendants = true) {})
                .padding(horizontal = space.m, vertical = space.xs)
        ) {
            TemporaryChatGlyph(on = true, size = 14.dp)
            Spacer(Modifier.width(space.s))
            Text(label, modifier = Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium,
                color = if (included && !web) orbit.accent else orbit.muted, textAlign = TextAlign.Center)
            if (hasProfile) {
                Spacer(Modifier.width(space.s))
                Icon(OrbitIcons.ChevronDown, contentDescription = null, tint = orbit.muted, modifier = Modifier.size(space.l))
            }
        }
    }
    if (reviewing) {
        val infoOnly = web && !included
        OrbitDialog(
            visible = true,
            title = when {
                infoOnly -> uiResources.getString(R.string.ui_profile_off)
                included -> uiResources.getString(R.string.ui_turn_off_your_profile)
                else -> uiResources.getString(R.string.ui_send_your_saved_profile)
            },
            message = when {
                infoOnly -> uiResources.getString(R.string.ui_web_search_is_on_orbit_leaves_out_your_saved)
                included -> if (web) uiResources.getString(R.string.ui_web_search_already_pauses_your_profile_orbit_will_stop)
                    else uiResources.getString(R.string.ui_orbit_will_stop_adding_it_to_requests_in_this)
                else -> uiResources.getString(R.string.ui_orbit_will_send_your_saved_name_details_and_reply)
            },
            details = when {
                infoOnly -> null
                included -> if (web) uiResources.getString(R.string.ui_web_search_already_pauses_your_profile_orbit_will_stop_details)
                    else uiResources.getString(R.string.ui_orbit_will_stop_adding_it_to_requests_in_this_details)
                else -> uiResources.getString(R.string.ui_orbit_will_send_your_saved_name_details_and_reply_details)
            },
            confirmLabel = when {
                infoOnly -> uiResources.getString(R.string.ui_close)
                included -> uiResources.getString(R.string.ui_turn_off)
                else -> uiResources.getString(R.string.ui_use_profile)
            },
            dismissLabel = if (infoOnly) null else uiResources.getString(R.string.saved_prompts_cancel),
            onDismiss = { reviewing = false },
            onConfirm = {
                reviewing = false
                if (!infoOnly) onChange(chatId, !included)
            }
        )
    }
}
