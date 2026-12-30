@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.glassmail.app

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Forward
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.outlined.ReplyAll
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glassmail.designsystem.FontScaleLimit
import com.glassmail.designsystem.GlassRadius
import com.glassmail.designsystem.GlassSpacing
import com.glassmail.designsystem.LocalGlassPalette
import com.glassmail.designsystem.glass.GlassPresets
import com.glassmail.designsystem.glass.GlassQuality
import com.glassmail.designsystem.glass.GlassScaffold
import com.glassmail.designsystem.glass.GlassSurface
import com.glassmail.designsystem.glass.LocalGlassPreferences
import com.glassmail.designsystem.glass.glassPress
import com.glassmail.domain.mail.MailAccount
import com.glassmail.domain.mail.MailAttachment
import com.glassmail.domain.mail.MailDraft
import com.glassmail.domain.mail.MailMessage
import com.glassmail.domain.mail.ReceivedMailHeaders
import com.glassmail.domain.mail.emailAddress
import com.glassmail.domain.mail.replyAllRecipients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Longer messages scroll inside their own view instead of growing without limit. */
internal val READER_WEBVIEW_MAX_HEIGHT = 8_000.dp

internal enum class MainReplyAction(val label: String, val replyAll: Boolean) {
    REPLY("Reply", false),
    REPLY_ALL("Reply all", true),
}

internal fun resolveMainReplyAction(message: MailMessage, ownEmail: String): MainReplyAction {
    val headers = ReceivedMailHeaders(replyTo = message.replyTo.ifEmpty { listOf(message.sender) }, to = message.to, cc = message.cc)
    return if (replyAllRecipients(headers, ownEmail).size > 1) MainReplyAction.REPLY_ALL else MainReplyAction.REPLY
}

private val OWN_BACKGROUND_ATTR_REGEX = Regex(
    """\bbgcolor\s*=\s*+['"]?+\s*+(?!transparent\b)[^'"\s>]+""",
    RegexOption.IGNORE_CASE,
)
private val OWN_BACKGROUND_CSS_REGEX = Regex(
    """background(?:-color)?\s*:\s*+(?!transparent\b|inherit\b|initial\b|unset\b|none\b)[^;}"']+""",
    RegexOption.IGNORE_CASE,
)

internal fun htmlSetsOwnBackground(html: String): Boolean =
    OWN_BACKGROUND_ATTR_REGEX.containsMatchIn(html) || OWN_BACKGROUND_CSS_REGEX.containsMatchIn(html)

internal fun buildReaderHtmlDocument(
    sanitizedHtml: String,
    textColor: Int,
    backgroundColor: Int? = null,
    linkColor: Int = textColor,
): String {
    val textHex = textColor.toUInt().toString(16).padStart(6, '0').takeLast(6)
    val linkHex = linkColor.toUInt().toString(16).padStart(6, '0').takeLast(6)
    val bgCss = backgroundColor?.let {
        "#${it.toUInt().toString(16).padStart(6, '0').takeLast(6)}"
    } ?: "transparent"
    return """
        <!doctype html>
        <html><head><meta name="viewport" content="width=device-width, initial-scale=1">
        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; style-src 'unsafe-inline'; font-src data:; base-uri 'none'; form-action 'none';">
        <style>
          html, body { margin: 0; padding: 0; background: $bgCss; color: #$textHex; }
          body { font: 16px/1.65 sans-serif; overflow-wrap: anywhere; }
          a { color: #$linkHex; }
          img { max-width: 100%; height: auto; }
          table { max-width: 100%; }
          pre { white-space: pre-wrap; }
        </style></head><body>$sanitizedHtml</body></html>
    """.trimIndent()
}

@Composable
fun ReaderScreen(
    vm: AppViewModel,
    account: MailAccount?,
    id: String,
    quality: GlassQuality,
    back: () -> Unit,
    compose: (MailDraft) -> Unit,
    download: (MailAttachment) -> Unit,
    active: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var exitingUnread by remember(id) { mutableStateOf(false) }
    BackHandler(onBack = back)
    LaunchedEffect(id) {
        if (!exitingUnread) vm.selectReaderMessage(id)
    }

    val state by vm.readerUiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val messages = remember(state.thread, state.selected) {
        state.thread.ifEmpty { listOfNotNull(state.selected) }.map { message ->
            state.selected?.takeIf { it.messageId == message.messageId } ?: message
        }
    }
    var expandedMessageKeys by rememberSaveable(id) { mutableStateOf("") }
    val expandedMessageIds = remember(expandedMessageKeys) {
        expandedMessageKeys.split('\n').filter(String::isNotBlank).toSet()
    }
    LaunchedEffect(messages.lastOrNull()?.messageId) {
        if (!exitingUnread && expandedMessageKeys.isBlank()) {
            messages.lastOrNull()?.messageId?.let { newestId ->
                expandedMessageKeys = newestId
                if (newestId != id) vm.selectReaderMessage(newestId)
            }
        }
    }

    val subject = state.selected?.subject?.ifBlank { "(No subject)" } ?: "(No subject)"
    var labelTargetMessageId by remember { mutableStateOf<String?>(null) }
    var moreSheetOpen by remember { mutableStateOf(false) }
    var pendingUnsubscribeTarget by remember { mutableStateOf<UnsubscribeTarget?>(null) }
    var redirectConfirmUrl by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val appearance by vm.appearance.collectAsStateWithLifecycle()
    val isDark = when (appearance.theme) {
        ThemeChoice.DARK -> true
        ThemeChoice.LIGHT -> false
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
    }
    val palette = LocalGlassPalette.current
    val surfaceColor = if (isDark) palette.canvasDark else palette.canvasLight
    val cardPaperColor = if (isDark) palette.rowSurfaceUnreadDark else palette.webViewReaderCardLight
    val textPrimary = if (isDark) palette.textPrimaryDark else palette.textPrimaryLight
    val textSecondary = if (isDark) palette.textSecondaryDark else palette.textSecondaryLight
    val textMuted = if (isDark) palette.textMutedDark else palette.textMutedLight

    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val showBottomBar = account != null && state.status == ReaderStatus.Ready && state.selected != null

    val unsubscribeMessage = remember(messages, state.selected) {
        state.selected?.takeIf { !it.listUnsubscribe.isNullOrBlank() }
            ?: messages.lastOrNull { !it.listUnsubscribe.isNullOrBlank() }
    }

    GlassScaffold(
        active = active,
        modifier = modifier.fillMaxSize(),
        overlay = {
            StatusBarFade(Modifier.align(Alignment.TopCenter))

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val backInteraction = remember { MutableInteractionSource() }
                GlassSurface(
                    material = GlassPresets.Toolbar.copy(
                        tint = MaterialTheme.colorScheme.surface,
                        opacity = 0.68f,
                        cornerRadius = 24.dp,
                    ),
                    tierOverride = quality,
                    shape = CircleShape,
                    backdropSampling = true,
                    modifier = Modifier
                        .size(48.dp)
                        .glassPress(backInteraction)
                        .clickable(
                            interactionSource = backInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = back,
                        )
                        .semantics { contentDescription = "Back" },
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                GlassSurface(
                    material = GlassPresets.Toolbar.copy(
                        tint = MaterialTheme.colorScheme.surface,
                        opacity = 0.68f,
                        cornerRadius = 24.dp,
                    ),
                    tierOverride = quality,
                    shape = RoundedCornerShape(24.dp),
                    backdropSampling = true,
                    modifier = Modifier.height(48.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        ReaderTopPillIconButton(
                            icon = Icons.Outlined.Archive,
                            contentDescription = "Archive",
                            enabled = messages.isNotEmpty(),
                            onClick = {
                                vm.threadMutation(messages.map { it.messageId }, "archive")
                                back()
                            },
                        )
                        ReaderTopPillIconButton(
                            icon = Icons.Outlined.DeleteOutline,
                            contentDescription = "Trash",
                            enabled = messages.isNotEmpty(),
                            onClick = {
                                vm.threadMutation(messages.map { it.messageId }, "delete")
                                back()
                            },
                        )
                        ReaderTopPillIconButton(
                            icon = Icons.Outlined.MoreHoriz,
                            contentDescription = "More",
                            enabled = state.selected != null,
                            onClick = { moreSheetOpen = true },
                        )
                    }
                }
            }

            if (showBottomBar) {
                val activeSelected = state.selected!!
                val activeAccount = account!!
                val mainAction = remember(activeSelected, activeAccount.email) {
                    resolveMainReplyAction(activeSelected, activeAccount.email)
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = GlassSpacing.md, vertical = GlassSpacing.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    GlassSurface(
                        material = GlassPresets.BottomBar.copy(
                            tint = MaterialTheme.colorScheme.surface,
                            cornerRadius = GlassRadius.dock,
                            opacity = 0.68f,
                        ),
                        tierOverride = quality,
                        shape = RoundedCornerShape(GlassRadius.dock),
                        backdropSampling = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = GlassSpacing.md, vertical = GlassSpacing.sm),
                            horizontalArrangement = Arrangement.spacedBy(GlassSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val replyInteraction = remember { MutableInteractionSource() }
                            Button(
                                onClick = {
                                    compose(replyDraft(activeSelected, activeAccount, mainAction.replyAll))
                                },
                                interactionSource = replyInteraction,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isDark) palette.interactivePrimaryDark else palette.interactivePrimaryLight,
                                    contentColor = if (isDark) palette.onInteractivePrimaryDark else palette.onInteractivePrimaryLight,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .glassPress(replyInteraction),
                            ) {
                                Icon(
                                    imageVector = if (mainAction.replyAll) Icons.AutoMirrored.Outlined.ReplyAll else Icons.AutoMirrored.Outlined.Reply,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(GlassSpacing.xs))
                                Text(mainAction.label, style = MaterialTheme.typography.labelLarge)
                            }

                            val forwardInteraction = remember { MutableInteractionSource() }
                            TextButton(
                                onClick = { compose(forwardDraft(activeSelected, activeAccount)) },
                                interactionSource = forwardInteraction,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .glassPress(forwardInteraction),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.Forward,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(GlassSpacing.xs))
                                Text("Forward", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }

            if (moreSheetOpen && state.selected != null) {
                val activeSelected = state.selected!!
                ReaderMoreSheet(
                    starred = messages.any { it.starred },
                    hasUnsubscribe = unsubscribeMessage != null,
                    quality = quality,
                    onReplySenderOnly = {
                        account?.let { compose(replyDraft(activeSelected, it, all = false)) }
                    },
                    onToggleStar = {
                        vm.threadMutation(
                            messages.map { it.messageId },
                            "star",
                            desiredStarred = !messages.any { it.starred },
                        )
                    },
                    onMarkUnread = {
                        exitingUnread = true
                        vm.markThreadUnread(messages.map { it.messageId })
                        back()
                    },
                    onEditLabels = { labelTargetMessageId = activeSelected.messageId },
                    onUnsubscribe = {
                        val msg = unsubscribeMessage ?: return@ReaderMoreSheet
                        val target = UnsubscribeTargetValidator.parse(msg.listUnsubscribe.orEmpty(), msg.listUnsubscribePost)
                        if (target == null) {
                            android.widget.Toast.makeText(context, "Could not complete unsubscribe", android.widget.Toast.LENGTH_LONG).show()
                        } else {
                            pendingUnsubscribeTarget = target
                        }
                    },
                    onDismiss = { moreSheetOpen = false },
                )
            }

            pendingUnsubscribeTarget?.let { target ->
                ReaderUnsubscribeSheet(
                    target = target,
                    quality = quality,
                    onConfirm = {
                        pendingUnsubscribeTarget = null
                        coroutineScope.launch {
                            when (target) {
                                is UnsubscribeTarget.Https -> {
                                    when (val outcome = runCatching { runHttpsUnsubscribe(target.url) }.getOrDefault(UnsubscribeHttpsOutcome.Failed)) {
                                        UnsubscribeHttpsOutcome.Confirmed ->
                                            android.widget.Toast.makeText(context, "Unsubscribe request sent", android.widget.Toast.LENGTH_LONG).show()
                                        is UnsubscribeHttpsOutcome.Redirected ->
                                            redirectConfirmUrl = outcome.url
                                        UnsubscribeHttpsOutcome.Failed ->
                                            android.widget.Toast.makeText(context, "Could not complete unsubscribe", android.widget.Toast.LENGTH_LONG).show()
                                    }
                                }
                                is UnsubscribeTarget.Mailto -> {
                                    val opened = openMailtoUnsubscribe(context, target)
                                    val message = if (opened) "Review and send the unsubscribe email" else "Could not complete unsubscribe"
                                    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    },
                    onDismiss = { pendingUnsubscribeTarget = null },
                )
            }

            val labelTargetMessage = labelTargetMessageId?.let { targetId ->
                messages.firstOrNull { it.messageId == targetId }
            }
            if (labelTargetMessage != null) {
                ReaderLabelsSheet(
                    message = labelTargetMessage,
                    quality = quality,
                    onToggleLabel = { label, add -> vm.setLabel(labelTargetMessage.messageId, label, add) },
                    onDismiss = { labelTargetMessageId = null },
                )
            }
        },
    ) {
        val topPadding = statusBarTop + 60.dp + GlassSpacing.sm
        val bottomPadding = navBarBottom + if (showBottomBar) 96.dp else 24.dp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(surfaceColor),
        ) {
            when (state.status) {
                ReaderStatus.Loading -> {
                    ReaderSkeletonContent(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = topPadding, bottom = bottomPadding),
                    )
                }

                ReaderStatus.NotFound -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = topPadding, bottom = bottomPadding)
                            .padding(horizontal = GlassSpacing.xl),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MailOutline,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = textMuted,
                        )
                        Spacer(Modifier.height(GlassSpacing.md))
                        Text(
                            text = "This message is no longer on this phone",
                            style = MaterialTheme.typography.titleMedium,
                            color = textSecondary,
                        )
                        Spacer(Modifier.height(GlassSpacing.base))
                        Button(
                            onClick = back,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("Back to inbox")
                        }
                    }
                }

                ReaderStatus.Ready -> {
                    val threadLabels = remember(messages) {
                        messages.flatMap { it.labels }.filter(::isUserLabelChip).distinct()
                    }
                    val deliveryBadge = remember(state.selected, messages) {
                        (state.selected ?: messages.lastOrNull())?.let { extractDeliveryDateBadge(it.toListItem()) }
                    }

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = listState,
                        contentPadding = PaddingValues(
                            start = GlassSpacing.base,
                            end = GlassSpacing.base,
                            top = topPadding,
                            bottom = bottomPadding,
                        ),
                        verticalArrangement = Arrangement.spacedBy(GlassSpacing.md),
                    ) {
                        item(key = "reader-subject-header") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = GlassSpacing.xs),
                                verticalArrangement = Arrangement.spacedBy(GlassSpacing.sm),
                            ) {
                                Text(
                                    text = subject,
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontSize = 24.sp,
                                        lineHeight = 30.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = textPrimary,
                                )

                                if (threadLabels.isNotEmpty() || deliveryBadge != null) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(GlassSpacing.xs),
                                        verticalArrangement = Arrangement.spacedBy(GlassSpacing.xs),
                                    ) {
                                        threadLabels.forEach { label ->
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(GlassRadius.chip))
                                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                            ) {
                                                Text(
                                                    text = label,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        deliveryBadge?.let { badge ->
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(GlassRadius.chip))
                                                    .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f))
                                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.LocalShipping,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp),
                                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                )
                                                Text(
                                                    text = "${badge.dayOfWeek}, ${badge.dayOfMonth}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        itemsIndexed(
                            items = messages,
                            key = { _, item -> item.messageId },
                            contentType = { _, _ -> "threadMessage" },
                        ) { index, item ->
                            val expanded = item.messageId in expandedMessageIds
                            val friendlyName = remember(item.sender) { parseSenderDisplayName(item.sender) }
                            val emailAddress = remember(item.sender) { emailAddress(item.sender) }
                            var recipientsExpanded by rememberSaveable(item.messageId) { mutableStateOf(false) }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(GlassRadius.card))
                                    .background(cardPaperColor)
                                    .border(
                                        width = 0.75.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                        shape = RoundedCornerShape(GlassRadius.card),
                                    )
                                    .padding(GlassSpacing.base),
                                verticalArrangement = Arrangement.spacedBy(GlassSpacing.md),
                            ) {
                                if (!expanded) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(GlassRadius.sm))
                                            .clickable(role = Role.Button) {
                                                expandedMessageKeys = (expandedMessageIds + item.messageId).joinToString("\n")
                                                vm.selectReaderMessage(item.messageId)
                                            },
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(GlassSpacing.sm),
                                    ) {
                                        ReaderAvatar(displayName = friendlyName, senderKey = item.sender)
                                        Text(
                                            text = friendlyName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = textPrimary,
                                            maxLines = 1,
                                        )
                                        Text(
                                            text = item.preview.ifBlank { "(No preview)" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = timeLabel(item.sentAtEpochMillis),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = textMuted,
                                            maxLines = 1,
                                        )
                                    }
                                } else {
                                    val isMultiMessageThread = messages.size > 1
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .then(
                                                if (isMultiMessageThread && index < messages.lastIndex) {
                                                    Modifier
                                                        .clip(RoundedCornerShape(GlassRadius.sm))
                                                        .clickable(role = Role.Button) {
                                                            expandedMessageKeys = (expandedMessageIds - item.messageId).joinToString("\n")
                                                        }
                                                } else {
                                                    Modifier
                                                },
                                            ),
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(GlassSpacing.md),
                                    ) {
                                        ReaderAvatar(displayName = friendlyName, senderKey = item.sender)
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = friendlyName,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Spacer(Modifier.width(GlassSpacing.sm))
                                                Text(
                                                    text = timeLabel(item.sentAtEpochMillis),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = textMuted,
                                                )
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .clip(RoundedCornerShape(GlassRadius.xs))
                                                    .clickable(role = Role.Button) {
                                                        recipientsExpanded = !recipientsExpanded
                                                    },
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(GlassSpacing.xs),
                                            ) {
                                                Text(
                                                    text = if (recipientsExpanded) {
                                                        "From: $emailAddress\nTo: ${account?.email ?: "me"}"
                                                    } else {
                                                        "to me"
                                                    },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = textSecondary,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Icon(
                                                    imageVector = if (recipientsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                                    contentDescription = if (recipientsExpanded) "Hide recipients" else "Show recipients",
                                                    tint = textMuted,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }

                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                                    if (!item.listUnsubscribe.isNullOrBlank()) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(GlassRadius.md))
                                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                                                .padding(start = GlassSpacing.md, end = GlassSpacing.xs, top = GlassSpacing.xs, bottom = GlassSpacing.xs),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "This looks like a newsletter.",
                                                modifier = Modifier.weight(1f),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = textPrimary,
                                            )
                                            TextButton(
                                                onClick = {
                                                    val target = UnsubscribeTargetValidator.parse(item.listUnsubscribe.orEmpty(), item.listUnsubscribePost)
                                                    if (target == null) {
                                                        android.widget.Toast.makeText(context, "Could not complete unsubscribe", android.widget.Toast.LENGTH_LONG).show()
                                                    } else {
                                                        pendingUnsubscribeTarget = target
                                                    }
                                                },
                                                modifier = Modifier.heightIn(min = 48.dp),
                                            ) { Text("Unsubscribe") }
                                        }
                                    }

                                    val bodyContent = item.body ?: item.preview
                                    if (bodyContent.isNotBlank() && item.html && item.body != null) {
                                        val setsOwnBg = remember(bodyContent) { htmlSetsOwnBackground(bodyContent) }
                                        val useDarkWrapper = isDark && !setsOwnBg
                                        val htmlContainerColor = if (useDarkWrapper) palette.rowSurfaceUnreadDark else palette.webViewReaderCardLight
                                        val htmlTextColor = if (useDarkWrapper) palette.textPrimaryDark else palette.textPrimaryLight
                                        val htmlLinkColor = if (useDarkWrapper) palette.interactivePrimaryDark else palette.interactivePrimaryLight
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(GlassRadius.md))
                                                .background(htmlContainerColor)
                                                .padding(if (useDarkWrapper) 0.dp else GlassSpacing.sm),
                                        ) {
                                            HtmlMessageBody(
                                                html = bodyContent,
                                                textColor = htmlTextColor.toArgb(),
                                                backgroundColor = htmlContainerColor.toArgb(),
                                                linkColor = htmlLinkColor.toArgb(),
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    } else if (bodyContent.isNotBlank()) {
                                        Text(
                                            text = bodyContent,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = textPrimary,
                                            modifier = Modifier.padding(vertical = GlassSpacing.xs),
                                        )
                                        if (item.body == null) {
                                            if (item.messageId in state.failedBodyIds) {
                                                BodyLoadFailed { vm.loadMessageBody(item.messageId) }
                                            } else {
                                                Text(
                                                    text = "Loading complete message…",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(top = GlassSpacing.xs),
                                                )
                                            }
                                        }
                                    } else if (item.messageId in state.failedBodyIds) {
                                        BodyLoadFailed { vm.loadMessageBody(item.messageId) }
                                    } else {
                                        ReaderBodySkeleton()
                                    }

                                    if (item.attachments.isNotEmpty()) {
                                        Spacer(Modifier.height(GlassSpacing.xs))
                                        Text(
                                            "Attachments (${item.attachments.size})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        item.attachments.forEach { attachment ->
                                            ReaderAttachmentRow(attachment = attachment, onAction = download)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    redirectConfirmUrl?.let { url ->
        AlertDialog(
            onDismissRequest = { redirectConfirmUrl = null },
            title = { Text("Unsubscribe not confirmed") },
            text = { Text("The server redirected instead of confirming your unsubscribe request. Open this page in your browser to finish?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        redirectConfirmUrl = null
                        openMailLink(context, android.net.Uri.parse(url))
                    },
                ) {
                    Text("Open in browser")
                }
            },
            dismissButton = {
                TextButton(onClick = { redirectConfirmUrl = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun ReaderTopPillIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(48.dp)
            .glassPress(interactionSource)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        )
    }
}

@Composable
private fun ReaderAvatar(
    displayName: String,
    senderKey: String,
    modifier: Modifier = Modifier,
) {
    val initials = remember(displayName) { senderInitials(displayName) }
    val ambientTint = remember(senderKey) { senderAmbient(senderKey) }
    val avatarBackground = lerp(
        MaterialTheme.colorScheme.surfaceVariant,
        ambientTint,
        0.32f,
    )
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(avatarBackground)
            .border(1.dp, ambientTint.copy(alpha = 0.45f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        FontScaleLimit(max = 1f) {
            Text(
                text = initials,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ReaderSkeletonContent(modifier: Modifier = Modifier) {
    val reduceMotion = LocalGlassPreferences.current.reduceMotion
    val transition = rememberInfiniteTransition(label = "readerSkeleton")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.8f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "readerSkeletonPulse",
    )
    val alpha = if (reduceMotion) 0.5f else pulse
    val blockColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f * alpha)

    Column(
        modifier = modifier.padding(horizontal = GlassSpacing.base),
        verticalArrangement = Arrangement.spacedBy(GlassSpacing.md),
    ) {
        Box(
            Modifier
                .fillMaxWidth(0.82f)
                .height(26.dp)
                .clip(RoundedCornerShape(GlassRadius.sm))
                .background(blockColor),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(GlassSpacing.xs)) {
            Box(
                Modifier
                    .width(68.dp)
                    .height(22.dp)
                    .clip(RoundedCornerShape(GlassRadius.chip))
                    .background(blockColor),
            )
            Box(
                Modifier
                    .width(84.dp)
                    .height(22.dp)
                    .clip(RoundedCornerShape(GlassRadius.chip))
                    .background(blockColor),
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GlassSpacing.md),
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(blockColor),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(0.45f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(GlassRadius.xs))
                        .background(blockColor),
                )
                Box(
                    Modifier
                        .fillMaxWidth(0.28f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(GlassRadius.xs))
                        .background(blockColor),
                )
            }
        }
        ReaderBodySkeleton()
    }
}

@Composable
private fun ReaderBodySkeleton() {
    val reduceMotion = LocalGlassPreferences.current.reduceMotion
    val transition = rememberInfiniteTransition(label = "bodySkeleton")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.8f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bodySkeletonPulse",
    )
    val alpha = if (reduceMotion) 0.5f else pulse
    val blockColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f * alpha)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = GlassSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(GlassSpacing.sm),
    ) {
        listOf(1.0f, 0.94f, 0.88f, 0.96f, 0.62f).forEach { fraction ->
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .height(14.dp)
                    .clip(RoundedCornerShape(GlassRadius.xs))
                    .background(blockColor),
            )
        }
    }
}

private sealed interface UnsubscribeHttpsOutcome {
    data object Confirmed : UnsubscribeHttpsOutcome
    data class Redirected(val url: String) : UnsubscribeHttpsOutcome
    data object Failed : UnsubscribeHttpsOutcome
}

private suspend fun runHttpsUnsubscribe(url: String): UnsubscribeHttpsOutcome = withContext(Dispatchers.IO) {
    val connection = URL(url).openConnection() as? HttpsURLConnection ?: return@withContext UnsubscribeHttpsOutcome.Failed
    try {
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.instanceFollowRedirects = false
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        connection.setRequestProperty("User-Agent", "GlassMail/1.0")
        connection.outputStream.use { it.write("List-Unsubscribe=One-Click".toByteArray(Charsets.UTF_8)) }
        when (connection.responseCode) {
            in 200..299 -> UnsubscribeHttpsOutcome.Confirmed
            in 300..399 -> UnsubscribeHttpsOutcome.Redirected(url)
            else -> UnsubscribeHttpsOutcome.Failed
        }
    } finally {
        connection.disconnect()
    }
}

private fun openMailtoUnsubscribe(context: android.content.Context, target: UnsubscribeTarget.Mailto): Boolean {
    val mailtoUri = android.net.Uri.parse("mailto:${android.net.Uri.encode(target.address)}")
    val intent = android.content.Intent(android.content.Intent.ACTION_SENDTO, mailtoUri).apply {
        putExtra(android.content.Intent.EXTRA_SUBJECT, target.subject ?: "Unsubscribe")
        putExtra(android.content.Intent.EXTRA_TEXT, "Please unsubscribe me from this mailing list.")
        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching {
        context.startActivity(android.content.Intent.createChooser(intent, "Unsubscribe from this list").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
}

@SuppressLint("ClickableViewAccessibility")
@Composable
internal fun HtmlMessageBody(
    html: String,
    textColor: Int,
    modifier: Modifier = Modifier,
    backgroundColor: Int? = null,
    linkColor: Int = textColor,
) {
    val sanitized = remember(html) { stripTrackingPixels(html) }
    val documentKey = remember(html, textColor, backgroundColor, linkColor) {
        "$textColor:$backgroundColor:$linkColor:$html"
    }
    val document = remember(documentKey) {
        buildReaderHtmlDocument(
            sanitizedHtml = sanitized.first,
            textColor = textColor,
            backgroundColor = backgroundColor,
            linkColor = linkColor,
        )
    }
    Column(modifier = modifier.fillMaxWidth()) {
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    layoutParams = android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                    setBackgroundColor(backgroundColor ?: android.graphics.Color.TRANSPARENT)
                    isVerticalScrollBarEnabled = true
                    isHorizontalScrollBarEnabled = false
                    isNestedScrollingEnabled = true
                    var lastTouchY = 0f
                    setOnTouchListener { view, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                lastTouchY = event.rawY
                                view.parent?.requestDisallowInterceptTouchEvent(
                                    view.canScrollVertically(-1) || view.canScrollVertically(1),
                                )
                            }
                            MotionEvent.ACTION_MOVE -> {
                                // At either end of a very long mail the gesture goes back to the outer list.
                                val direction = if (event.rawY < lastTouchY) 1 else -1
                                if (event.rawY != lastTouchY) {
                                    view.parent?.requestDisallowInterceptTouchEvent(view.canScrollVertically(direction))
                                }
                                lastTouchY = event.rawY
                            }
                        }
                        false
                    }
                    settings.javaScriptEnabled = false
                    settings.blockNetworkLoads = true
                    settings.loadsImagesAutomatically = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.domStorageEnabled = false
                    settings.setSupportMultipleWindows(false)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            if (shouldOpenMailNavigation(request.isForMainFrame, request.hasGesture(), request.isRedirect)) {
                                openMailLink(view.context, request.url)
                            }
                            return true
                        }

                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): android.webkit.WebResourceResponse? {
                            val url = request.url.toString()
                            return if (url == "about:blank" || isSafeInlineDataUri(url)) null
                            else android.webkit.WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                        }

                        override fun onPageCommitVisible(view: WebView, url: String?) {
                            view.requestLayout()
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            view.postVisualStateCallback(
                                0L,
                                object : WebView.VisualStateCallback() {
                                    override fun onComplete(requestId: Long) {
                                        view.requestLayout()
                                    }
                                },
                            )
                            view.requestLayout()
                        }
                    }
                    tag = documentKey
                    loadDataWithBaseURL("about:blank", document, "text/html", "UTF-8", null)
                }
            },
            update = { webView ->
                webView.setBackgroundColor(backgroundColor ?: android.graphics.Color.TRANSPARENT)
                if (webView.tag != documentKey) {
                    webView.tag = documentKey
                    webView.loadDataWithBaseURL("about:blank", document, "text/html", "UTF-8", null)
                    webView.requestLayout()
                }
            },
            onRelease = { v ->
                v.stopLoading()
                v.webViewClient = WebViewClient()
                v.loadUrl("about:blank")
                v.destroy()
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp, max = READER_WEBVIEW_MAX_HEIGHT),
        )
        if (sanitized.second > 0) {
            Row(
                modifier = Modifier
                    .padding(top = GlassSpacing.xs)
                    .clip(RoundedCornerShape(GlassRadius.chip))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f))
                    .padding(horizontal = GlassSpacing.sm, vertical = GlassSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GlassSpacing.xs),
            ) {
                Icon(
                    Icons.Outlined.Security,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    "${sanitized.second} tracking pixel${if (sanitized.second == 1) "" else "s"} blocked · remote images stay disabled",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

private val SAFE_INLINE_DATA_URI_REGEX =
    Regex("^data:image/(png|jpeg|jpg|gif|webp|bmp|avif)[;,]", RegexOption.IGNORE_CASE)
private val CSS_DATA_URL_REGEX =
    Regex("""url\(\s*(['"]?)\s*(data:[^)'"]*?)\s*\1\s*\)""", RegexOption.IGNORE_CASE)
private val HTML_TAG_REGEX =
    Regex("""<[^>]+>""")
private val QUOTED_DATA_ATTR_REGEX =
    Regex("""(=\s*)(['"])\s*(data:.*?)\2""", RegexOption.IGNORE_CASE)
private val UNQUOTED_OR_INLINE_DATA_URI_REGEX =
    Regex("""(?<![A-Za-z0-9_:-])data:[^"'\s>)]+""", RegexOption.IGNORE_CASE)

internal fun shouldOpenMailNavigation(
    isForMainFrame: Boolean,
    hasGesture: Boolean,
    isRedirect: Boolean,
): Boolean = isForMainFrame && hasGesture && !isRedirect

internal fun isSafeInlineDataUri(uri: String): Boolean =
    SAFE_INLINE_DATA_URI_REGEX.containsMatchIn(uri)

internal fun stripTrackingPixels(html: String): Pair<String, Int> {
    var count = 0
    val imageTag = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
    val trackers = listOf("mailtrack", "open-tracking", "email-tracker", "pixel.gif", "track.gif", "analytics")
    var cleaned = imageTag.replace(html) { match ->
        val tag = match.value
        val width = Regex("\\bwidth\\s*=\\s*['\"]?(\\d+)", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)?.toIntOrNull()
        val height = Regex("\\bheight\\s*=\\s*['\"]?(\\d+)", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)?.toIntOrNull()
        val style = Regex("\\bstyle\\s*=\\s*['\"]([^'\"]*)['\"]", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1).orEmpty()
        val tinyStyle = Regex("(?:width|height)\\s*:\\s*[01](?:px|pt|em|rem)?", RegexOption.IGNORE_CASE).containsMatchIn(style)
        val source = Regex("\\bsrc\\s*=\\s*['\"]?([^'\"\\s>]+)", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1).orEmpty().lowercase()
        val tracker = width?.let { it <= 2 } == true || height?.let { it <= 2 } == true || tinyStyle || trackers.any { it in source }
        if (tracker) {
            count++
            ""
        } else tag
    }
    cleaned = Regex("<meta\\b[^>]*>", RegexOption.IGNORE_CASE).replace(cleaned, "")
    cleaned = Regex("<svg\\b[^>]*>[\\s\\S]*?</svg>", RegexOption.IGNORE_CASE).replace(cleaned, "")
    cleaned = Regex("<svg\\b[^>]*/>", RegexOption.IGNORE_CASE).replace(cleaned, "")
    cleaned = Regex("</?svg\\b[^>]*>", RegexOption.IGNORE_CASE).replace(cleaned, "")
    cleaned = CSS_DATA_URL_REGEX.replace(cleaned) { match ->
        val uri = match.groupValues[2]
        if (isSafeInlineDataUri(uri)) match.value else "url()"
    }
    cleaned = HTML_TAG_REGEX.replace(cleaned) { tagMatch ->
        var tag = QUOTED_DATA_ATTR_REGEX.replace(tagMatch.value) { attrMatch ->
            val prefix = attrMatch.groupValues[1]
            val quote = attrMatch.groupValues[2]
            val uri = attrMatch.groupValues[3]
            if (isSafeInlineDataUri(uri)) attrMatch.value else "$prefix$quote$quote"
        }
        tag = UNQUOTED_OR_INLINE_DATA_URI_REGEX.replace(tag) { dataMatch ->
            if (isSafeInlineDataUri(dataMatch.value)) dataMatch.value else ""
        }
        tag
    }
    return cleaned to count
}

@Composable
private fun ReaderAttachmentRow(
    attachment: MailAttachment,
    onAction: (MailAttachment) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(GlassRadius.md))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f))
            .padding(horizontal = GlassSpacing.md, vertical = GlassSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.AttachFile,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = GlassSpacing.md),
        ) {
            Text(
                attachment.fileName ?: "Attachment",
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                attachment.mimeType ?: "application/octet-stream",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        OutlinedButton(
            onClick = { onAction(attachment) },
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(if (attachment.downloadState == "AVAILABLE") "Open" else "Download")
        }
    }
}

/**
 * Opens a link tapped inside an HTML message. Only web, mail and phone links are honored; every other scheme
 * (javascript:, file:, content:, intent:, data:) is ignored. Returns whether an activity was launched.
 */
internal fun openMailLink(context: android.content.Context, uri: android.net.Uri): Boolean {
    val intent = when (uri.scheme?.lowercase()) {
        "http", "https" -> android.content.Intent(android.content.Intent.ACTION_VIEW, uri)
            .addCategory(android.content.Intent.CATEGORY_BROWSABLE)
        "mailto" -> android.content.Intent(android.content.Intent.ACTION_SENDTO, uri)
        "tel" -> android.content.Intent(android.content.Intent.ACTION_DIAL, uri)
        else -> return false
    }.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching { context.startActivity(intent) }.isSuccess
}

@Composable
private fun BodyLoadFailed(onRetry: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = GlassSpacing.md)) {
        Text(
            text = "This message couldn't be downloaded. Check your connection and try again.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(
            onClick = onRetry,
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text("Retry") }
    }
}
