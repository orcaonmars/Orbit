package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.theme.lightTick
import com.hydrogen.ai.ui.theme.longPress
import com.hydrogen.ai.ui.theme.reject
import com.hydrogen.ai.ui.theme.confirm
import com.hydrogen.ai.ui.theme.LONG_RUN_MS
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitButton
import android.content.res.Resources
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.compose.ui.res.stringResource
import com.hydrogen.ai.model.PlainReply
import com.hydrogen.ai.BuildConfig
import com.hydrogen.ai.R
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageA11y
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.MessageVersions
import com.hydrogen.ai.model.ModelDisplayName
import com.hydrogen.ai.model.PdfMarkdown
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ReplyPart
import com.hydrogen.ai.ui.theme.LocalOrbitShapeTokens
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.util.Locale

/** What was asked of the model beyond the defaults, in the phone's language; null when nothing was. */
internal fun requestNote(resources: Resources, profile: com.hydrogen.ai.model.ReplyRequestProfile?): String? = when {
    profile == null -> null
    profile.completionBudget != null -> resources.getString(R.string.reply_note_limit, profile.completionBudget)
    profile.reasoningMode != com.hydrogen.ai.model.ReasoningMode.AUTO ->
        resources.getString(R.string.reply_note_effort, reasoningLabel(resources, profile.reasoningMode).lowercase(resources.configuration.locales[0]))
    else -> null
}

/** Your own bubble stays a bubble on wide screens instead of becoming a full-width banner. */
private val USER_BUBBLE_MAX_WIDTH = 560.dp

/**
 * Chat-app style message: the user's turn is a brand-gradient bubble on the right, the model's reply is
 * flat full-width text (no bubble, no label) with quiet icon actions underneath.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MessageItem(
    message: ChatMessage,
    isSending: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    /** Set for a stopped reply that can be picked up where it ended. */
    onContinue: (() -> Unit)? = null,
    /** When this reply was asked for, while it is on its way. */
    askedAtEpochMs: Long? = null,
    followUps: (@Composable () -> Unit)? = null,
    versionsEnabled: Boolean = false,
    onShowVersion: (Int) -> Unit = {},
    canRegenerate: Boolean = false,
    /** The last message of the chat keeps a row of buttons. Older replies open the same actions with a long press. */
    newest: Boolean = true,
    /** False means only a quick look, for the actions a screen reader lists for every row. */
    canEdit: (opened: Boolean) -> Boolean,
    isBeingEdited: Boolean = false,
    onEdit: () -> Unit = {},
    /** What Delete would remove, this message first; empty when it can't be deleted now. Asked for when the sheet opens. */
    removedWith: () -> List<ChatMessage> = { emptyList() },
    onDelete: () -> Unit = {},
    isSpeaking: Boolean = false,
    onToggleSpeak: () -> Unit = {},
    modelLabel: String? = null,
    onCompare: (() -> Unit)? = null,
    onBranch: (() -> Unit)? = null,
    shareText: String? = null,
    /** The user asked for a PDF and the reply has none: offer to make one from it. */
    offerPdf: Boolean = false,
    onOpenSettings: () -> Unit = {},
    /** The connection's hosted service, key page and own-server flag, so failure steps name the right place. */
    serviceName: String? = null,
    keyPage: String? = null,
    ownServer: Boolean = false,
    /** A temporary chat is never saved, so its failure card must not say the message is (#167). */
    temporaryChat: Boolean = false,
    /** Screenshot tables replace rich content, including proposed actions and document markup. */
    screenshotResult: Boolean = false,
    /** Shown between an assistant reply and its action row. */
    extra: (@Composable () -> Unit)? = null,
    /** While the composer reports this reply's read, do not also announce Thinking. */
    readingPhotos: Boolean = false,
    /** Replaces Thinking while the reply waits out a busy service. */
    waitLabel: String? = null,
    replyPhotos: AnswerPhotos? = null
) {
    val uiResources = LocalResources.current
    val spokenWords = remember(uiResources, uiResources.configuration) { SpokenMessageWords(uiResources) }
    var sheetOpen by remember(message.id) { mutableStateOf(false) }
    // Choosing words by hand needs the long press for itself.
    var selecting by remember(message.id) { mutableStateOf(false) }
    var deleting by remember(message.id) { mutableStateOf(false) }
    if (deleting) DeleteMessageDialog(remember(message) { removedWith() }, onDelete, onDismiss = { deleting = false })
    val delete = { MessageChoice(R.string.saved_prompts_delete, OrbitIcons.Delete, negative = true) { deleting = true } }
    if (message.role == MessageRole.USER) {
        val context = LocalContext.current
        val haptics = LocalHapticFeedback.current
        val choices = { opened: Boolean ->
            copyChoices(message.content, message.content.trim()) { copyOrbitText(context, "Orbit message", it, haptics) } + listOfNotNull(
                MessageChoice(R.string.reply_select_text, OrbitIcons.SelectText) { selecting = true },
                if (canEdit(opened)) MessageChoice(R.string.ui_edit_and_resend, OrbitIcons.Edit, onPick = onEdit) else null,
                onBranch?.let { MessageChoice(R.string.reply_branch, OrbitIcons.Branch, onPick = it) },
                if (removedWith().isEmpty()) null else delete()
            )
        }
        val orbit = OrbitTheme.colors
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(start = OrbitTheme.space.xxxl * 2),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
        ) {
            MessageAttachments(message)
            // A photo-only message still has an accessible fork action, without stealing the photo's own tap.
            if (message.content.isBlank() && onBranch != null) {
                IconButton(onClick = onBranch) {
                    Icon(OrbitIcons.Branch, contentDescription = uiResources.getString(R.string.reply_branch))
                }
            }
            if (message.content.isNotBlank()) {
                // Your own words sit in a soft bubble with one sharp corner toward you; tap or long-press for
                // what can be done with them (docs/ORBIT_DESIGN.md, "Messages").
                Box(
                    modifier = Modifier
                        .widthIn(max = USER_BUBBLE_MAX_WIDTH)
                        .alpha(if (isBeingEdited) 0.45f else 1f)
                        .clip(LocalOrbitShapeTokens.current.bubble)
                        .background(orbit.bubble)
                        .then(if (selecting) Modifier else Modifier.combinedClickable(
                            onClickLabel = uiResources.getString(R.string.ui_message_options),
                            onLongClickLabel = uiResources.getString(R.string.ui_message_options),
                            onClick = { sheetOpen = true },
                            onLongClick = {
                                haptics.longPress()
                                sheetOpen = true
                            }
                        ).messageActions { choices(false) }.semantics {
                            // "You, 2 minutes ago: …" — the whole text, since this node replaces it for TalkBack.
                            contentDescription = MessageA11y.label(
                                role = message.role,
                                content = message.content,
                                createdAtMs = message.createdAtEpochMs,
                                nowMs = System.currentTimeMillis(),
                                attachmentCount = message.attachments.size,
                                maxBodyChars = Int.MAX_VALUE,
                                words = spokenWords
                            )
                        })
                ) {
                    val words = @Composable {
                        Text(
                            text = message.content,
                            style = MaterialTheme.typography.bodyLarge,
                            color = orbit.text,
                            // The bubble's label already holds these words. Left visible, TalkBack says them twice.
                            modifier = (if (selecting) Modifier else Modifier.semantics { hideFromAccessibility() })
                                .padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.s)
                        )
                    }
                    if (selecting) SelectionContainer { words() } else words()
                }
                if (selecting) SelectingDone { selecting = false }
                if (sheetOpen) MessageSheet(message.content.trim(), choices(true), onClose = { sheetOpen = false })
            }
            VersionSwitcher(message, versionsEnabled, onShowVersion)
            if (isBeingEdited) {
                Text(
                    text = uiResources.getString(R.string.ui_editing_below),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
            if (message.status == MessageStatus.FAILED || message.status == MessageStatus.CANCELLED) {
                MessageStatusContent(message, isSending, onRetry, showBody = false, onOpenSettings = onOpenSettings, serviceName = serviceName, keyPage = keyPage, ownServer = ownServer, temporaryChat = temporaryChat)
            }
        }
    } else {
        // A finished reply is one TalkBack stop: "Orbit, 2 minutes ago: …". Buttons inside (copy, speak) stay
        // separate stops. A reply with links, code or tables keeps its text as a stop of its own, so those can be
        // reached, and the label only names it: "Orbit, 2 minutes ago, 1 code block". Either way each word is said
        // once. Failed and streaming messages keep their own readable error / progress text instead.
        val announceAsOne = !screenshotResult && message.photoCoverage == null && message.content.isNotBlank() &&
            (message.status == MessageStatus.COMPLETED || message.status == MessageStatus.CANCELLED)
        val textInLabel = announceAsOne && replyPhotos == null && message.turnMetadata?.webSearch == null &&
            remember(message.content) {
                !PdfMarkdown.hasDocument(message.content) && !MessageA11y.hasStops(message.content)
            }
        val actions = rememberReplyActions(message, isSending, onRetry, canRegenerate, isSpeaking, onToggleSpeak, onCompare, onBranch, shareText,
            pictureText = if (screenshotResult || shareText == null) null else AnswerPicture.markdown(message, temporaryChat))
        val row = newest || isSpeaking || actions.available.isEmpty()
        val held = actions.available.isNotEmpty() && !selecting
        val haptics = LocalHapticFeedback.current
        val context = LocalContext.current
        val plain = remember(actions.text) { lazy(LazyThreadSafetyMode.NONE) { PlainReply.of(actions.text) } }
        val choices = {
            actions.choices(plain.value, if (screenshotResult || message.content.isBlank()) null else ({ selecting = true })) {
                copyOrbitText(context, "Orbit message", it, haptics)
            } + listOfNotNull(if (removedWith().isEmpty()) null else delete())
        }
        val options = uiResources.getString(R.string.ui_message_options)
        val focus = remember { MutableInteractionSource() }
        // For TalkBack and a keyboard, on whichever part of the reply is announced.
        val menuKeys = if (!held) Modifier else Modifier
            .semantics { onLongClick(options) { sheetOpen = true; true } }
            .messageActions(choices)
            .onKeyEvent {
                val opens = it.key == Key.Menu || it.key == Key.Enter || it.key == Key.DirectionCenter
                if (opens && it.type == KeyEventType.KeyUp) sheetOpen = true
                opens
            }
            // Shows where the keyboard is, like the ripple on a button does.
            .indication(focus, LocalIndication.current)
            .focusable(interactionSource = focus)
        Box(modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (!held) Modifier else Modifier.pointerInput(message.id) {
                    detectTapGestures(onLongPress = {
                        haptics.longPress()
                        sheetOpen = true
                    })
                })
                .padding(horizontal = OrbitTheme.space.xs)
                .then(if (announceAsOne) menuKeys else Modifier)
                .then(
                    if (announceAsOne) {
                        Modifier.semantics(mergeDescendants = true) {
                            val now = System.currentTimeMillis()
                            val spoken = if (textInLabel) {
                                MessageA11y.label(
                                    role = message.role, content = message.content, createdAtMs = message.createdAtEpochMs,
                                    nowMs = now, attachmentCount = message.attachments.size, maxBodyChars = Int.MAX_VALUE,
                                    words = spokenWords
                                )
                            } else {
                                MessageA11y.header(
                                    role = message.role, content = message.content, createdAtMs = message.createdAtEpochMs,
                                    nowMs = now, attachmentCount = message.attachments.size, words = spokenWords
                                )
                            }
                            // A stopped reply shows "Stopped" below its text, which TalkBack reads with this label.
                            contentDescription = (modelLabel?.let { "$it. " } ?: "") + spoken
                        }
                    } else {
                        Modifier
                    }
                ),
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
        ) {
            val working = message.status == MessageStatus.DISPATCHED || message.status == MessageStatus.STREAMING
            val waiting = working && message.content.isBlank()
            val waited = rememberWaited(message.id, waiting, askedAtEpochMs)
            val waitShown by remember(waited) { derivedStateOf { waited.value >= WAIT_SHOWN_AFTER_S } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                ReplyHeader(
                    // Compared answers pass their own label; everything else names the model that wrote it.
                    // The service that answered joins the model on the one header line ("Opus 5.5, Clean APIs").
                    name = modelLabel ?: listOfNotNull(
                        ModelDisplayName.friendly(message.modelId),
                        message.requestProfile?.providerLabel?.takeIf { it.isNotBlank() }
                    ).joinToString(", "),
                    working = working && !readingPhotos && (!waiting || waitShown || waitLabel != null ||
                        !message.turnMetadata?.thinkingSummary.isNullOrBlank()),
                    // While words are arriving the spinning mark is the only sign of life, so it speaks for itself.
                    // Before the first word, the "Thinking" line below says it instead.
                    spokenState = if (working && message.content.isNotBlank()) LocalResources.current.getString(R.string.reply_still_writing) else null,
                    menu = if (announceAsOne || !held) null else menuKeys,
                    modifier = Modifier.weight(1f)
                )
                // A regenerated reply's versions sit at the end of its header line: the action row under the
                // newest reply is already full on a phone.
                VersionSwitcher(message, versionsEnabled, onShowVersion)
            }
            requestNote(LocalResources.current, message.requestProfile)?.let { note ->
                // Lines up with the model name, past the 22 dp mark and its 8 dp gap.
                Text(note, style = MaterialTheme.typography.bodySmall,
                    color = OrbitTheme.colors.faint, modifier = Modifier.padding(start = OrbitTheme.space.xxxl))
            }
            if (message.picture != null) MadePicture(message.attachments) else MessageAttachments(message)
            if (!working && message.photoCoverage != null &&
                (message.status == MessageStatus.COMPLETED || message.content.isNotBlank())) {
                PhotoCoverageNotice(message.photoCoverage, canRegenerate, isSending, onRetry)
            }
            MessageStatusContent(
                message, isSending, onRetry, showBody = !screenshotResult, onOpenSettings = onOpenSettings,
                serviceName = serviceName, keyPage = keyPage, ownServer = ownServer,
                readingPhotos = readingPhotos, waitLabel = waitLabel, replyPhotos = replyPhotos,
                temporaryChat = temporaryChat, bodyInLabel = textInLabel, selectable = !held,
                onContinue = onContinue, waited = waited
            )
            if (!screenshotResult && message.status == MessageStatus.COMPLETED && message.requestProfile?.webSearchEnabled == true) {
                WebSearchSources(message.turnMetadata?.webSearch)
            }
            extra?.invoke()
            if (offerPdf) MakePdfOffer(PdfMarkdown.plainText(message.content))
            if (newest && !screenshotResult) ReplyTelemetryLine(message)
            if (selecting) SelectingDone { selecting = false }
            if (row) ReplyActionRow(message, actions)
            followUps?.invoke()
        }
        if (sheetOpen) MessageSheet(plain.value, choices(), onClose = { sheetOpen = false })
        }
    }
}

/** Ends choosing words by hand, so a long press opens the message's options again. */
@Composable
private fun SelectingDone(onDone: () -> Unit) {
    BackHandler(onBack = onDone)
    TextButton(onClick = onDone) { Text(stringResource(R.string.message_select_done)) }
}

/**
 * Above each reply: the Orbit mark and, in small quiet type, the model that wrote it. The mark gives way to a dot on
 * an orbit while the reply is on its way (docs/ORBIT_DESIGN.md, "Messages"). Screen readers skip it unless [spokenState] is set,
 * since a finished reply already announces its model as part of the message.
 */
@Composable
private fun ReplyHeader(
    name: String,
    working: Boolean,
    modifier: Modifier = Modifier,
    spokenState: String? = null,
    /** Opens the reply's menu from here, when the reply is not read as one piece. */
    menu: Modifier? = null
) {
    val orbit = OrbitTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.then(menu ?: Modifier).clearAndSetSemantics {
            if (spokenState != null) contentDescription = spokenState
            else if (menu != null) contentDescription = name.ifBlank { "Orbit" }
        }
    ) {
        OrbitIndicator(spinning = working, size = 22.dp)
        if (name.isNotBlank()) {
            Spacer(Modifier.width(OrbitTheme.space.s))
            Text(
                text = name,
                style = MaterialTheme.typography.bodySmall,
                color = orbit.faint,
                // One line: on a narrow phone a long model and service name would otherwise wrap beside the version arrows.
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * "< 2 / 3 >" for a turn you edited or regenerated (docs/ORBIT_DESIGN.md, "Branches"). Nothing at all for the
 * usual single version. Arrows are 24 dp in 48 dp targets, the count 12 sp in the faint ink. The count speaks as
 * "Version 2 of 3"; the arrows stay their own stops so they work inside a reply that TalkBack reads as one.
 */
@Composable
private fun VersionSwitcher(message: ChatMessage, enabled: Boolean, onShowVersion: (Int) -> Unit) {
    val uiResources = LocalResources.current
    val count = MessageVersions.count(message)
    if (count < 2) return
    val position = MessageVersions.position(message)
    val orbit = OrbitTheme.colors
    val haptics = LocalHapticFeedback.current
    @Composable
    fun Arrow(target: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
        val active = enabled && target in 0 until count
        IconButton(
            onClick = {
                haptics.lightTick()
                onShowVersion(target)
            },
            enabled = active,
            modifier = Modifier.size(OrbitTheme.space.touch)
        ) {
            Icon(icon, contentDescription = label, tint = if (active) orbit.muted else orbit.faint.copy(alpha = 0.5f), modifier = Modifier.size(OrbitTheme.icon.l))
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Arrow(position - 1, OrbitIcons.ChevronLeft, uiResources.getString(R.string.ui_previous_version))
        Text(
            text = "${position + 1} / $count",
            style = OrbitTheme.type.bodySmall,
            color = orbit.faint,
            modifier = Modifier.semantics { contentDescription = uiResources.getString(R.string.ui_version_of, position + 1, count) }
        )
        Arrow(position + 1, OrbitIcons.ChevronRight, uiResources.getString(R.string.ui_next_version))
    }
}

/**
 * The thought line (docs/ORBIT_DESIGN.md, "Thought line"): a thinking model's reasoning folded into one quiet line
 * above the answer. The small orbit turns while it thinks. Tapping opens the thoughts beside a thin rule, at most
 * 320 dp tall with their own scroll, so a long chain of thought never pushes the answer off screen.
 */
@Composable
private fun ThoughtLine(messageId: String, thinking: String, live: Boolean, thinkingMs: Long?, waited: State<Int>? = null) {
    val uiResources = LocalResources.current
    val orbit = OrbitTheme.colors
    var open by rememberSaveable(messageId) { mutableStateOf(false) }
    val label = when {
        live -> thinkingWords(uiResources, waited?.value ?: 0)
        thinkingMs == null -> uiResources.getString(R.string.ui_show_thinking)
        thinkingMs < 2_000 -> uiResources.getString(R.string.ui_thought_for_a_moment)
        thinkingMs < 99_500 -> uiResources.getString(R.string.ui_thought_for_1_d_seconds, (thinkingMs + 500) / 1_000)
        else -> {
            val minutes = thinkingMs / 60_000 + (thinkingMs % 60_000 + 30_000) / 60_000
            if (minutes == 1L) uiResources.getString(R.string.ui_thought_for_1_minute) else uiResources.getString(R.string.ui_thought_for_1_d_minutes, minutes)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(OrbitTheme.shapes.s)
                .clickable(role = Role.Button, onClickLabel = if (open) uiResources.getString(R.string.ui_hide_thinking) else uiResources.getString(R.string.ui_show_thinking)) {
                    open = !open
                }
                .heightIn(min = OrbitTheme.space.touch)
                .padding(end = OrbitTheme.space.xs)
                .semantics { stateDescription = if (open) uiResources.getString(R.string.ui_shown) else uiResources.getString(R.string.ui_hidden) }
        ) {
            OrbitIndicator(spinning = false, size = 14.dp)
            Spacer(Modifier.width(OrbitTheme.space.s))
            Text(text = label, style = OrbitTheme.type.bodyMedium, color = orbit.muted)
            Icon(
                if (open) OrbitIcons.ChevronUp else OrbitIcons.ChevronDown,
                contentDescription = null,
                tint = orbit.muted,
                modifier = Modifier.padding(start = OrbitTheme.space.xxs).size(OrbitTheme.space.l)
            )
        }
        if (open) {
            val rule = orbit.line
            Box(
                modifier = Modifier
                    .padding(bottom = OrbitTheme.space.xs)
                    .heightIn(max = 320.dp)
                    // The 2 dp rule is drawn, not laid out, so the scrolling text needs no intrinsic measuring.
                    .drawBehind {
                        drawRect(color = rule, size = androidx.compose.ui.geometry.Size(2.dp.toPx(), size.height))
                    }
                    .padding(start = OrbitTheme.space.m)
                    .verticalScroll(rememberScrollState())
            ) {
                SelectionContainer {
                    Text(
                        text = thinking.trim(),
                        style = OrbitTheme.type.bodyMedium,
                        color = orbit.muted
                    )
                }
            }
        }
    }
}

@Composable
internal fun MessageAttachments(message: ChatMessage) {
    val uiResources = LocalResources.current
    val photos = message.attachments
    if (message.missingFiles.isNotEmpty()) MissingFilesCard(message.missingFiles)
    if (photos.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
        if (photos.size <= 3) {
            photos.indices.forEach { MessageAttachmentCard(photos, it) }
        } else {
            // A message is one item in the chat list. Composing all its thumbnails here would keep
            // hundreds of decoded bitmaps alive until the entire message leaves the viewport.
            Text(uiResources.getString(R.string.ui_photos, photos.size), modifier = Modifier.fillMaxWidth(),
                style = OrbitTheme.type.labelMedium, color = OrbitTheme.colors.muted)
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
            ) {
                itemsIndexed(photos, contentType = { _, _ -> "photo" }) { index, _ ->
                    MessageAttachmentCard(photos, index, Modifier.fillParentMaxWidth(0.9f))
                }
            }
        }
    }
}

/** Where a restored message had photos or files. Names only: there is nothing here to open. */
@Composable
private fun MissingFilesCard(files: List<AttachmentManifestItem>) {
    val uiResources = LocalResources.current
    val unnamed = uiResources.getString(R.string.missing_file_unnamed)
    Surface(
        shape = OrbitTheme.shapes.m,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.padding(OrbitTheme.space.s).semantics(mergeDescendants = true) {}) {
            Text(
                text = uiResources.getString(R.string.missing_files_label),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(files.joinToString("\n") { it.displayName.ifBlank { unnamed } }, style = OrbitTheme.type.bodyMedium)
        }
    }
}

internal fun attachmentCardDetail(resources: android.content.res.Resources, position: Int, total: Int, size: String, local: Boolean): String =
    when {
        total > 1 -> resources.getString(if (local) R.string.locale_of_kept_on_device else R.string.locale_of, position, total, size)
        local -> resources.getString(R.string.locale_kept_on_device, size)
        else -> size
    }

@Composable
private fun MessageAttachmentCard(
    photos: List<AttachmentManifestItem>,
    index: Int,
    modifier: Modifier = Modifier
) {
    val attachment = photos[index]
    val uiResources = LocalResources.current
    val position = uiResources.getString(R.string.ui_photo_of, index + 1, photos.size)
    Surface(
        modifier = modifier,
        shape = OrbitTheme.shapes.m,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        PhotoTarget(photos, index) {
            Row(
                modifier = Modifier.padding(OrbitTheme.space.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
            ) {
                AttachmentThumbnail(
                    localUri = attachment.localUri,
                    contentDescription = position,
                    maxDimensionPx = 256,
                    modifier = Modifier.size(OrbitTheme.space.touch)
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xxs),
                    modifier = Modifier.weight(1f, fill = false).padding(end = OrbitTheme.space.s)
                ) {
                    Text(
                        text = attachment.displayName,
                        modifier = Modifier.fillMaxWidth(),
                        style = OrbitTheme.type.bodyMedium
                    )
                    Text(
                        text = attachmentCardDetail(uiResources, index + 1, photos.size, formatBytes(attachment.sizeBytes), attachment.omittedFromRemote),
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageStatusContent(
    message: ChatMessage,
    isSending: Boolean,
    onRetry: () -> Unit,
    showBody: Boolean,
    onOpenSettings: () -> Unit = {},
    serviceName: String? = null,
    keyPage: String? = null,
    ownServer: Boolean = false,
    readingPhotos: Boolean = false,
    waitLabel: String? = null,
    replyPhotos: AnswerPhotos? = null,
    temporaryChat: Boolean = false,
    /** The label around this reply already says its text, so screen readers skip the text itself. */
    bodyInLabel: Boolean = false,
    selectable: Boolean = true,
    onContinue: (() -> Unit)? = null,
    /** Seconds without a word of the answer. */
    waited: State<Int>? = null
) {
    val uiResources = LocalResources.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val haptics = LocalHapticFeedback.current
    // Only a reply that ends on screen is felt: a failure, a batch of photos or a long wait. Streamed words must not
    // double the send tick, and a reply that ended while Orbit was in the background stays quiet.
    val wasLive = remember(message.id) { booleanArrayOf(false) }
    val readInParts = remember(message.id) { booleanArrayOf(false) }
    if (message.status == MessageStatus.DISPATCHED || message.status == MessageStatus.STREAMING) {
        wasLive[0] = true
        if (readingPhotos) readInParts[0] = true
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { wasLive[0] = false }
    }
    LaunchedEffect(message.id, message.status) {
        if (!wasLive[0]) return@LaunchedEffect
        if (message.status == MessageStatus.FAILED) haptics.reject()
        else if (message.status == MessageStatus.COMPLETED && (readInParts[0] || (message.replyMs ?: 0) > LONG_RUN_MS)) haptics.confirm()
    }
    when (message.status) {
        MessageStatus.DISPATCHED, MessageStatus.STREAMING -> {
            val thinking = message.turnMetadata?.thinkingSummary?.takeIf { it.isNotBlank() }
            if (showBody && thinking != null) {
                // A thinking model: its thoughts arrive first, on the thought line, which says "Thinking" until
                // the answer's first word and "Thought for N seconds" after.
                ThoughtLine(
                    messageId = message.id,
                    thinking = thinking,
                    live = message.content.isBlank(),
                    thinkingMs = message.thinkingMs,
                    waited = waited
                )
            }
            if (showBody && message.content.isNotBlank()) {
                MessageBody(message)
            }
            // Before the first word: the orbit turning plus "Thinking". Once words arrive, the mark in the reply
            // header keeps turning instead, so the text isn't followed by a second spinner.
            if (!readingPhotos && message.content.isBlank() && (thinking == null || !showBody)) {
                if (waitLabel != null) TypingIndicator(modifier = Modifier.padding(vertical = OrbitTheme.space.xs), label = waitLabel)
                else TypingIndicator(modifier = Modifier.padding(vertical = OrbitTheme.space.xs), waited = waited?.value ?: 0)
            }
        }
        MessageStatus.CANCELLED -> {
            val thinking = message.turnMetadata?.thinkingSummary?.takeIf { it.isNotBlank() }
            if (showBody && thinking != null) {
                ThoughtLine(messageId = message.id, thinking = thinking, live = false, thinkingMs = message.thinkingMs)
            }
            if (showBody && message.content.isNotBlank()) {
                MessageBody(message, bodyInLabel = bodyInLabel, selectable = selectable)
            }
            if (showBody) ToolsUsedNote(message.turnMetadata?.toolCalls.orEmpty())
            val sentToOwnServer = failedRequest(message.requestProfile, FailedRequest(serviceName, keyPage, ownServer)).ownServer
            FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
                Text(
                    // Stopping closes the connection here. It can't prove that a hosted service stopped too.
                    text = uiResources.getString(if (sentToOwnServer) R.string.reply_stopped_early else R.string.reply_stopped_here),
                    style = MaterialTheme.typography.labelMedium,
                    color = OrbitTheme.colors.faint
                )
                if (onContinue != null) {
                    TextButton(onClick = onContinue, enabled = !isSending) { Text(uiResources.getString(R.string.ui_continue)) }
                }
                if (!message.hasSideEffectsInProgress) {
                    TextButton(onClick = onRetry, enabled = !isSending) { Text(uiResources.getString(R.string.reply_try_again)) }
                }
            }
        }
        MessageStatus.FAILED -> {
            if (showBody && message.content.isNotBlank()) {
                MessageBody(message)
            }
            if (showBody) ToolsUsedNote(message.turnMetadata?.toolCalls.orEmpty())
            val err = message.error
            val onError = MaterialTheme.colorScheme.onErrorContainer
            // One card per failure: an icon, one plain sentence and one filled fix button. HTTP codes, server
            // bodies and steps sit behind "Details".
            val errorContext = LocalContext.current
            val errorCopy = remember(errorContext, uiResources.configuration) { ProviderCopy(errorContext, uiResources) }
            val sentence = err?.userMessage?.takeIf { it.isNotBlank() }?.let { errorCopy.message(it, temporaryChat) }
                ?: if (temporaryChat) uiResources.getString(R.string.ui_something_went_wrong_your_message_stays_in_this_chat) else uiResources.getString(R.string.ui_something_went_wrong_your_message_is_saved)
            val detail = listOfNotNull(
                err?.httpStatus?.let { "HTTP $it" },
                err?.technicalDetail?.takeIf { it.isNotBlank() }?.let { errorCopy.message(it, temporaryChat) }
            ).joinToString(", ")
            var showDetail by remember(message.id) { mutableStateOf(false) }
            // The chat may have moved to another service since; the steps are for the one that failed.
            val failed = remember(message.requestProfile, serviceName, keyPage, ownServer) {
                failedRequest(message.requestProfile, FailedRequest(serviceName, keyPage, ownServer))
            }
            val steps = remember(err, failed, uiResources.configuration) {
                err?.let { com.hydrogen.ai.model.ErrorExplainer.steps(it, failed.serviceName, failed.keyPage, failed.ownServer, uiResources) }.orEmpty()
            }
            val needsSetup = err != null && needsProviderSetup(err)
            val keyProblem = err != null && (
                err.category == ProviderErrorCategory.UNAUTHORIZED_RELAY_401 ||
                    err.category == ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401
                )
            val cardContext = LocalContext.current
            val copyMark = rememberCopyMark(message.id)
            val errorActionColors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = onError)
            Surface(
                shape = OrbitTheme.shapes.m,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.widthIn(max = OrbitTheme.width.prose)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.s),
                    verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            OrbitIcons.Info,
                            contentDescription = null,
                            tint = onError,
                            modifier = Modifier.size(OrbitTheme.icon.m)
                        )
                        Spacer(Modifier.width(OrbitTheme.space.s))
                        Text(
                            text = sentence,
                            style = MaterialTheme.typography.bodyMedium,
                            color = onError,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs),
                        verticalArrangement = Arrangement.Top
                    ) {
                        val fixLabel = when {
                            keyProblem -> uiResources.getString(R.string.ui_check_your_key)
                            needsSetup -> uiResources.getString(R.string.ui_set_up)
                            !message.hasSideEffectsInProgress -> uiResources.getString(R.string.reply_try_again)
                            else -> null
                        }
                        if (fixLabel != null) {
                            val fixEnabled = needsSetup || !isSending
                            OrbitButton(
                                fixLabel,
                                onClick = if (needsSetup) onOpenSettings else onRetry,
                                enabled = fixEnabled,
                                style = OrbitButtonStyle.Secondary
                            )
                        }
                        // After the key, credits or model is fixed, the same message still needs a way to go again.
                        if (needsSetup && !message.hasSideEffectsInProgress) {
                            TextButton(onClick = onRetry, enabled = !isSending, colors = errorActionColors) {
                                Text(uiResources.getString(R.string.reply_try_again), color = onError)
                            }
                        }
                        if (detail.isNotEmpty() || steps.isNotEmpty()) {
                            TextButton(
                                onClick = { showDetail = !showDetail },
                                colors = errorActionColors,
                                modifier = Modifier.semantics {
                                    stateDescription = if (showDetail) uiResources.getString(R.string.ui_shown) else uiResources.getString(R.string.ui_hidden)
                                }
                            ) {
                                Text(if (showDetail) uiResources.getString(R.string.ui_hide_details) else uiResources.getString(R.string.ui_details), color = onError)
                            }
                        }
                    }
                    if (showDetail) {
                        steps.forEachIndexed { index, step ->
                            Text(
                                text = "${index + 1}. $step",
                                style = MaterialTheme.typography.bodySmall,
                                color = onError
                            )
                        }
                        val service = failed.serviceName ?: message.requestProfile?.let {
                            uiResources.getString(if (failed.ownServer) R.string.ui_local_server else R.string.error_custom_service)
                        }
                        if (service != null && message.modelId.isNotBlank() && err?.category != ProviderErrorCategory.UNCONFIGURED) {
                            Text(
                                text = uiResources.getString(R.string.error_card_asked, service, message.modelId),
                                style = MaterialTheme.typography.bodySmall,
                                color = onError
                            )
                        }
                        err?.lastStep?.let { step ->
                            Text(
                                text = com.hydrogen.ai.model.ErrorExplainer.lastStepText(step, uiResources),
                                style = MaterialTheme.typography.bodySmall,
                                color = onError
                            )
                        }
                        if (detail.isNotEmpty()) {
                            SelectionContainer {
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = onError.copy(alpha = 0.75f)
                                )
                            }
                        }
                        if (err != null) {
                            TextButton(onClick = {
                                // Keys are already hidden in the detail; the copy holds no chat text.
                                val report = com.hydrogen.ai.model.ErrorExplainer.report(
                                    com.hydrogen.ai.model.ErrorLog.entryFor(
                                        id = message.id, error = err, atEpochMs = message.createdAtEpochMs,
                                        service = failed.serviceName ?: message.requestProfile?.providerLabel,
                                        baseUrl = "", modelId = message.modelId
                                    ),
                                    com.hydrogen.ai.BuildConfig.VERSION_NAME
                                )
                                copyMark.after(copyOrbitText(cardContext, "Orbit error", report, haptics))
                            }, colors = errorActionColors, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                                if (copyMark.on) {
                                    Icon(OrbitIcons.Check, contentDescription = null, tint = onError, modifier = Modifier.size(OrbitTheme.icon.s))
                                    Spacer(Modifier.width(OrbitTheme.space.xs))
                                }
                                Text(uiResources.getString(if (copyMark.on) R.string.reply_code_copied else R.string.ui_copy_details), color = onError.copy(alpha = 0.85f))
                            }
                        }
                    }
                }
            }
        }
        else -> {
            val meta = message.turnMetadata
            val thinking = meta?.thinkingSummary?.takeIf { it.isNotBlank() }
            if (showBody && thinking != null) {
                ThoughtLine(messageId = message.id, thinking = thinking, live = false, thinkingMs = message.thinkingMs)
            }
            if (showBody && message.content.isNotBlank()) {
                MessageBody(message, replyPhotos, bodyInLabel, selectable)
            }
            if (showBody && meta != null) ToolsUsedNote(meta.toolCalls)
            val requested = meta?.toolCalls.orEmpty().filterNot { it.answered }
            if (showBody && meta != null && (requested.isNotEmpty() || meta.isTruncated)) {
                val noteContext = LocalContext.current
                val noteCopy = remember(noteContext, uiResources.configuration) { ProviderCopy(noteContext, uiResources) }
                val metaNotes = buildList {
                    if (requested.isNotEmpty()) {
                        add(uiResources.getString(R.string.locale_tools_requested, requested.joinToString(", ") { it.name }))
                    }
                    if (meta.isTruncated) {
                        add(when (meta.finishReason) {
                            "stream_interrupted" -> noteCopy.message("The reply was cut off. Partial reply saved.", temporaryChat)
                            "tool_call_incomplete" -> uiResources.getString(R.string.locale_an_incomplete_tool_request_was_discarded)
                            else -> uiResources.getString(R.string.locale_reply_reached_its_output_limit)
                        })
                    }
                }.joinToString(", ")
                Text(text = metaNotes, style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
    }
}

/**
 * User text is shown verbatim; model replies are rendered as Markdown with copyable code blocks, and a document the
 * model wrote between `<pdf>` tags becomes a PDF card, and a deck or a workbook a card of its own.
 */
@Composable
private fun MessageBody(
    message: ChatMessage, replyPhotos: AnswerPhotos? = null, bodyInLabel: Boolean = false, selectable: Boolean = true
) {
    if (message.role == MessageRole.USER) {
        Text(text = message.content, style = MaterialTheme.typography.bodyLarge)
    } else if (!PdfMarkdown.hasDocument(message.content)) {
        val streaming = message.status == MessageStatus.DISPATCHED || message.status == MessageStatus.STREAMING
        val search = message.turnMetadata?.webSearch
        val body = remember(message.content, streaming, search) {
            if (streaming) message.content
            else search?.inlineMarkdown(message.content) ?: message.content
        }
        WithAnswerPhotos(replyPhotos) {
            MarkdownMessage(body, if (bodyInLabel) Modifier.semantics { hideFromAccessibility() } else Modifier, selectable, writing = streaming)
        }
    } else {
        val streaming = message.status == MessageStatus.DISPATCHED || message.status == MessageStatus.STREAMING
        val parts = remember(message.content) { PdfMarkdown.splitReply(message.content) }
        Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)) {
            parts.forEach { part ->
                when (part) {
                    is ReplyPart.Text -> WithAnswerPhotos(replyPhotos) { MarkdownMessage(content = part.markdown, selectable = selectable, writing = streaming) }
                    is ReplyPart.Document -> DocumentCard(document = part, streaming = streaming)
                    is ReplyPart.Office -> OfficeCard(part, streaming)
                }
            }
        }
    }
}

@Composable
internal fun AttachmentThumbnail(
    localUri: String,
    contentDescription: String,
    maxDimensionPx: Int,
    modifier: Modifier = Modifier
) {
    val uiResources = LocalResources.current
    val preview = rememberPhotoPreview(localUri, maxDimensionPx)
    val bitmap = preview?.bitmap
    val shape = OrbitTheme.shapes.thumb
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(shape)
        )
    } else {
        Box(
            modifier = modifier
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (preview == null) OrbitIcons.Image else OrbitIcons.EyeOff,
                contentDescription = if (preview == null) uiResources.getString(R.string.ui_loading_preview_for, contentDescription)
                    else uiResources.getString(R.string.ui_preview_unavailable_for, contentDescription),
                tint = OrbitTheme.colors.muted,
                modifier = Modifier.size(OrbitTheme.icon.m)
            )
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "unknown size"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
    else -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
}
