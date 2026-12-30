package com.glassmail.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glassmail.designsystem.FontScaleLimit
import com.glassmail.designsystem.LocalGlassPalette
import com.glassmail.designsystem.glass.LocalGlassPreferences
import com.glassmail.domain.mail.MailListItem
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Flat high-contrast email list row on solid surface.
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
fun MailRow(
    row: MailListItem,
    open: (String) -> Unit,
    vm: AppViewModel,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    selectionMode: Boolean = false,
    onSelectionChange: (Boolean) -> Unit = {},
) {
    val currentRow by rememberUpdatedState(row)
    val appearance by vm.appearance.collectAsStateWithLifecycle()
    val currentAppearance by rememberUpdatedState(appearance)
    val reduceMotion = LocalGlassPreferences.current.reduceMotion
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val isDark = when (appearance.theme) {
        ThemeChoice.DARK -> true
        ThemeChoice.LIGHT -> false
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
    }
    val textPrimary = if (isDark) LocalGlassPalette.current.textPrimaryDark else LocalGlassPalette.current.textPrimaryLight
    val textSecondary = if (isDark) LocalGlassPalette.current.textSecondaryDark else LocalGlassPalette.current.textSecondaryLight
    val textMuted = if (isDark) LocalGlassPalette.current.textMutedDark else LocalGlassPalette.current.textMutedLight
    val interactiveAccent = if (isDark) LocalGlassPalette.current.interactiveAccentDark else LocalGlassPalette.current.interactiveAccentLight

    val timestamp = remember(row.sentAtEpochMillis) { timeLabel(row.sentAtEpochMillis) }
    val displayName = remember(row.sender) { parseSenderDisplayName(row.sender) }
    val senderBadge = remember(row.messageId, row.category, row.hasAttachment, row.subject, row.sender) {
        classifySenderBadge(row)
    }
    val rowDescription = remember(row, displayName) {
        mailRowContentDescription(row, displayName)
    }

    var rowWidth by remember { mutableIntStateOf(0) }
    val offsetX = remember(row.messageId) { Animatable(0f) }

    val activeSwipeAction = remember(offsetX.value, rowWidth, appearance) {
        resolveSwipeAction(
            offsetX = offsetX.value,
            rowWidth = rowWidth,
            shortLeft = appearance.shortSwipeLeft,
            longLeft = appearance.longSwipeLeft,
            shortRight = appearance.shortSwipeRight,
            longRight = appearance.longSwipeRight,
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { rowWidth = it.width },
    ) {
        if (abs(offsetX.value) > 4f && activeSwipeAction != null) {
            val isSwipingRight = offsetX.value > 0f
            val visual = swipeVisual(activeSwipeAction, currentRow.unread)
            Row(
                modifier = Modifier
                    .matchParentSize()
                    .background(visual.containerColor)
                    .padding(horizontal = 20.dp),
                horizontalArrangement = if (isSwipingRight) Arrangement.Start else Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isSwipingRight) {
                    Icon(
                        imageVector = visual.icon,
                        contentDescription = null,
                        tint = visual.contentColor,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = visual.label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = visual.contentColor,
                    )
                } else {
                    Text(
                        text = visual.label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = visual.contentColor,
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = visual.icon,
                        contentDescription = null,
                        tint = visual.contentColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        val rowSurface = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
        } else {
            MaterialTheme.colorScheme.surface
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 74.dp)
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .background(rowSurface)
                .pointerInput(row.messageId) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            scope.launch {
                                val next = (offsetX.value + dragAmount).coerceIn(
                                    -rowWidth.toFloat().coerceAtLeast(1f),
                                    rowWidth.toFloat().coerceAtLeast(1f),
                                )
                                offsetX.snapTo(next)
                            }
                        },
                        onDragEnd = {
                            val width = rowWidth
                            val currentOffset = offsetX.value
                            val fraction = if (width > 0) abs(currentOffset) / width.toFloat() else 0f
                            val committedAction = if (fraction >= SWIPE_COMMIT_FRACTION) {
                                resolveSwipeAction(
                                    offsetX = currentOffset,
                                    rowWidth = width,
                                    shortLeft = currentAppearance.shortSwipeLeft,
                                    longLeft = currentAppearance.longSwipeLeft,
                                    shortRight = currentAppearance.shortSwipeRight,
                                    longRight = currentAppearance.longSwipeRight,
                                )
                            } else {
                                null
                            }
                            if (committedAction != null) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                vm.mutation(currentRow, committedAction.asMutationType())
                            }
                            scope.launch {
                                offsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = tween(if (reduceMotion) 150 else 180),
                                )
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                offsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = tween(if (reduceMotion) 150 else 180),
                                )
                            }
                        },
                    )
                }
                .combinedClickable(
                    onClickLabel = if (selected) "Deselect message" else "Open message",
                    onClick = { if (selectionMode) onSelectionChange(!selected) else open(row.messageId) },
                    onLongClickLabel = "Select message",
                    onLongClick = { onSelectionChange(true) },
                )
                .semantics(mergeDescendants = true) {
                    contentDescription = rowDescription
                    this.selected = selected
                    customActions = listOf(
                        CustomAccessibilityAction("Archive") {
                            vm.mutation(currentRow, "archive")
                            true
                        },
                        CustomAccessibilityAction("Trash") {
                            vm.mutation(currentRow, "delete")
                            true
                        },
                        CustomAccessibilityAction(if (currentRow.unread) "Mark as read" else "Mark as unread") {
                            vm.mutation(currentRow, "read")
                            true
                        },
                        CustomAccessibilityAction(if (currentRow.starred) "Unstar" else "Star") {
                            vm.mutation(currentRow, "star")
                            true
                        },
                    )
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            SenderAvatar(
                displayName = displayName,
                senderKey = row.sender,
                badgeKind = senderBadge,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                // Line 1: sender 15sp, thread count, time 12sp right + 8dp unread dot
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = displayName,
                            modifier = Modifier.weight(1f, fill = false),
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                            fontWeight = if (row.unread) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = textPrimary,
                        )
                        if (row.messageCount > 1) {
                            Text(
                                text = "${row.messageCount}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                color = textMuted,
                                maxLines = 1,
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (row.unread) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(interactiveAccent),
                            )
                        }
                        Text(
                            text = timestamp,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                            fontWeight = if (row.unread) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (row.unread) interactiveAccent else textMuted,
                            maxLines = 1,
                        )
                    }
                }

                // Line 2: subject 14sp, first user label, paperclip, star
                val visibleLabel = row.labels.firstOrNull { isUserLabelChip(it) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = row.subject.ifBlank { "(No subject)" },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                        fontWeight = if (row.unread) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (row.unread) textPrimary else textSecondary,
                    )
                    visibleLabel?.let { label ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    if (row.hasAttachment) {
                        Icon(
                            imageVector = Icons.Outlined.AttachFile,
                            contentDescription = "Has attachment",
                            tint = textMuted,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    // The 48dp touch target overflows the text line, so it does not stretch the row.
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            vm.mutation(row, "star")
                        },
                        modifier = Modifier.size(width = 24.dp, height = 20.dp).requiredSize(48.dp),
                    ) {
                        Icon(
                            imageVector = if (row.starred) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                            contentDescription = if (row.starred) "Unstar" else "Star",
                            tint = if (row.starred) Color(0xFFD9A441) else textMuted.copy(alpha = 0.65f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // Line 3: preview 13sp one line
                if (row.preview.isNotBlank()) {
                    Text(
                        text = row.preview,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = textMuted,
                    )
                }
            }
        }
    }
}

private const val SWIPE_COMMIT_FRACTION = 0.40f
private const val SWIPE_LONG_FRACTION = 0.65f

private fun resolveSwipeAction(
    offsetX: Float,
    rowWidth: Int,
    shortLeft: SwipeAction,
    longLeft: SwipeAction,
    shortRight: SwipeAction,
    longRight: SwipeAction,
): SwipeAction? {
    if (rowWidth <= 0 || abs(offsetX) < 1f) return null
    val fraction = abs(offsetX) / rowWidth.toFloat()
    return when {
        offsetX < 0f && fraction >= SWIPE_LONG_FRACTION -> longLeft
        offsetX < 0f -> shortLeft
        offsetX > 0f && fraction >= SWIPE_LONG_FRACTION -> longRight
        else -> shortRight
    }
}

@Immutable
private data class SwipeVisualSpec(
    val label: String,
    val icon: ImageVector,
    val containerColor: Color,
    val contentColor: Color,
)

@Composable
private fun swipeVisual(action: SwipeAction, currentlyUnread: Boolean): SwipeVisualSpec = when (action) {
    SwipeAction.ARCHIVE -> SwipeVisualSpec(
        label = "Archive",
        icon = Icons.Outlined.Archive,
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    )
    SwipeAction.DELETE -> SwipeVisualSpec(
        label = "Trash",
        icon = Icons.Outlined.DeleteOutline,
        containerColor = MaterialTheme.colorScheme.error,
        contentColor = MaterialTheme.colorScheme.onError,
    )
    SwipeAction.MARK_READ -> SwipeVisualSpec(
        label = if (currentlyUnread) "Read" else "Unread",
        icon = if (currentlyUnread) Icons.Outlined.MarkEmailRead else Icons.Outlined.MarkEmailUnread,
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    )
    SwipeAction.STAR -> SwipeVisualSpec(
        label = "Star",
        icon = Icons.Outlined.Star,
        containerColor = Color(0xFFD9A441),
        contentColor = Color(0xFF1F1600),
    )
}

internal fun mailRowContentDescription(
    row: MailListItem,
    displayName: String = parseSenderDisplayName(row.sender),
): String {
    val status = if (row.unread) "Unread" else "Read"
    val subject = row.subject.ifBlank { "No subject" }
    return buildString {
        append(status)
        append(", from ")
        append(displayName)
        append(", ")
        append(subject)
        if (row.messageCount > 1) append(", ${row.messageCount} messages")
        if (row.starred) append(", starred")
        if (row.hasAttachment) append(", has attachment")
    }
}

@Immutable
private data class SenderBadgeSpec(
    val icon: ImageVector,
    val containerColor: Color,
    val contentColor: Color,
)

@Composable
private fun SenderBadgeKind.toBadgeSpec(): SenderBadgeSpec? = when (this) {
    SenderBadgeKind.NONE -> null
    SenderBadgeKind.PHOTO -> SenderBadgeSpec(
        icon = Icons.Outlined.Photo,
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    )
    SenderBadgeKind.PACKAGE -> SenderBadgeSpec(
        icon = Icons.Outlined.LocalShipping,
        containerColor = MaterialTheme.colorScheme.secondary,
        contentColor = MaterialTheme.colorScheme.onSecondary,
    )
    SenderBadgeKind.SECURITY -> SenderBadgeSpec(
        icon = Icons.Outlined.Security,
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    )
    SenderBadgeKind.PROMO -> SenderBadgeSpec(
        icon = Icons.Outlined.LocalOffer,
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    )
    SenderBadgeKind.ATTACHMENT -> SenderBadgeSpec(
        icon = Icons.Outlined.AttachFile,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SenderAvatar(
    displayName: String,
    senderKey: String,
    badgeKind: SenderBadgeKind,
    modifier: Modifier = Modifier,
) {
    val initials = remember(displayName) { senderInitials(displayName) }
    val ambientTint = remember(senderKey) { senderAmbient(senderKey) }
    val avatarBackground = lerp(
        MaterialTheme.colorScheme.surfaceVariant,
        ambientTint,
        0.32f,
    )
    val badgeSpec = badgeKind.toBadgeSpec()

    Box(
        modifier = modifier
            .padding(top = 2.dp)
            .size(40.dp),
    ) {
        Box(
            modifier = Modifier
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

        if (badgeSpec != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(1.5.dp)
                    .clip(CircleShape)
                    .background(badgeSpec.containerColor),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = badgeSpec.icon,
                    contentDescription = null,
                    tint = badgeSpec.contentColor,
                    modifier = Modifier.size(10.dp),
                )
            }
        }
    }
}

internal fun senderInitials(displayName: String): String {
    val trimmed = displayName.trim()
    val tokens = if (trimmed.contains('@')) {
        trimmed.substringBefore('@')
            .split(Regex("""[\s._-]+"""))
    } else {
        trimmed.split(Regex("""\s+"""))
    }
        .map { token -> token.filter { it.isLetterOrDigit() } }
        .filter { it.isNotEmpty() }
    return when {
        tokens.isEmpty() -> "?"
        tokens.size == 1 -> tokens[0].take(1).uppercase(java.util.Locale.US)
        else -> "${tokens[0].first().uppercaseChar()}${tokens[1].first().uppercaseChar()}"
    }
}

/** Gmail's own labels are already shown by the star, dot, and category, so only user labels get a chip. */
internal fun isUserLabelChip(label: String): Boolean =
    !label.startsWith("\\") && SYSTEM_LABELS.none { it.equals(label, ignoreCase = true) }

private val SYSTEM_LABELS = setOf("INBOX", "STARRED", "IMPORTANT", "UNREAD", "SENT")

private fun SwipeAction.asMutationType(): String = when (this) {
    SwipeAction.MARK_READ -> "read"
    SwipeAction.ARCHIVE -> "archive"
    SwipeAction.DELETE -> "delete"
    SwipeAction.STAR -> "star"
}

// ⚡ Bolt: Extracted DateTimeFormatter instances to static properties to prevent
// object allocation and pattern compilation overhead during list recomposition
private val sameYearFormatter = java.time.format.DateTimeFormatter.ofPattern("MMM d", java.util.Locale.US)
private val olderFormatter = java.time.format.DateTimeFormatter.ofPattern("MM/dd/yy", java.util.Locale.US)

fun timeLabel(epochMillis: Long?): String = epochMillis?.let {
    val zonedDateTime = Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
    val today = java.time.LocalDate.now(ZoneId.systemDefault())
    val messageDate = zonedDateTime.toLocalDate()
    if (messageDate == today) {
        zonedDateTime.toLocalTime().toString().take(5)
    } else if (messageDate.year == today.year) {
        zonedDateTime.format(sameYearFormatter)
    } else {
        zonedDateTime.format(olderFormatter)
    }
} ?: "—"

fun parseSenderDisplayName(sender: String): String {
    if (sender.contains('<') && sender.contains('>')) {
        val name = sender.substringBefore('<').trim().removeSurrounding("\"").trim()
        if (name.isNotBlank()) return name
        val email = sender.substringAfter('<').substringBefore('>').trim()
        if (email.isNotBlank()) return email
    }
    return sender
}
