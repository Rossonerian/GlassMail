package com.glassmail.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.isSystemInDarkTheme
import com.glassmail.domain.mail.MailListItem
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glassmail.designsystem.GlassRadius
import com.glassmail.designsystem.LocalGlassPalette
import com.glassmail.designsystem.GlassSpacing
import com.glassmail.designsystem.glass.GlassPresets
import com.glassmail.designsystem.glass.GlassSurface
import com.glassmail.designsystem.glass.GlassTier
import java.time.Instant
import java.time.ZoneId

/**
 * Minimalist, high-contrast liquid glass email list row.
 * When [groupedInSection] is false, wraps the row in a LIGHT-tier [GlassSurface] card
 * (used for standalone lists such as Search). When true, renders flush inside a parent
 * time-section glass container separated by hairline dividers.
 */
@Composable
fun MailRow(
    row: MailListItem,
    open: (String) -> Unit,
    vm: AppViewModel,
    modifier: Modifier = Modifier,
    groupedInSection: Boolean = false,
    selected: Boolean = false,
    selectionMode: Boolean = false,
    onSelectionChange: (Boolean) -> Unit = {},
) {
    val appearance by vm.appearance.collectAsStateWithLifecycle()
    val isDark = when (appearance.theme) {
        ThemeChoice.DARK -> true
        ThemeChoice.LIGHT -> false
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
    }
    if (groupedInSection) {
        MailRowContent(
            row = row,
            open = open,
            vm = vm,
            modifier = modifier.fillMaxWidth(),
            selected = selected,
            onRowClick = { if (selectionMode) onSelectionChange(!selected) else open(row.messageId) },
            onLongPress = { onSelectionChange(true) },
        )
    } else {
        GlassSurface(
            material = GlassPresets.Card.copy(
                tint = if (row.unread) {
                    if (isDark) LocalGlassPalette.current.rowSurfaceUnreadDark else LocalGlassPalette.current.rowSurfaceUnreadLight
                } else {
                    if (isDark) LocalGlassPalette.current.rowSurfaceReadDark else LocalGlassPalette.current.rowSurfaceReadLight
                },
            ),
            modifier = modifier.fillMaxWidth(),
            tierOverride = GlassTier.LIGHT,
            backdropSampling = false,
        ) {
            MailRowContent(
                row = row,
                open = open,
                vm = vm,
                modifier = Modifier.fillMaxWidth(),
                selected = selected,
                onRowClick = { if (selectionMode) onSelectionChange(!selected) else open(row.messageId) },
                onLongPress = { onSelectionChange(true) },
            )
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun MailRowContent(
    row: MailListItem,
    open: (String) -> Unit,
    vm: AppViewModel,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onRowClick: () -> Unit = { open(row.messageId) },
    onLongPress: () -> Unit = {},
) {
    val currentRow by rememberUpdatedState(row)
    var menuOpen by remember(row.messageId) { mutableStateOf(false) }
    val appearance by vm.appearance.collectAsStateWithLifecycle()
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
    val deliveryBadge = remember(row.messageId, row.category, row.subject, row.preview, row.sentAtEpochMillis) {
        extractDeliveryDateBadge(row)
    }

    Row(
        modifier = modifier
            .heightIn(min = 80.dp)
            .pointerInput(row.messageId, appearance.shortSwipeLeft, appearance.longSwipeLeft, appearance.shortSwipeRight, appearance.longSwipeRight) {
                var horizontalDistance = 0f
                val shortThreshold = 64.dp.toPx()
                val longThreshold = 144.dp.toPx()
                detectHorizontalDragGestures(
                    onHorizontalDrag = { change, dragAmount ->
                        horizontalDistance += dragAmount
                        change.consume()
                    },
                    onDragEnd = {
                        val distance = horizontalDistance
                        horizontalDistance = 0f
                        val action = when {
                            distance <= -longThreshold -> appearance.longSwipeLeft
                            distance <= -shortThreshold -> appearance.shortSwipeLeft
                            distance >= longThreshold -> appearance.longSwipeRight
                            distance >= shortThreshold -> appearance.shortSwipeRight
                            else -> null
                        }
                        action?.let { vm.mutation(currentRow, it.asMutationType()) }
                    },
                    onDragCancel = { horizontalDistance = 0f },
                )
            }
            .clip(RoundedCornerShape(GlassRadius.md))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f) else Color.Transparent)
            .combinedClickable(
                onClickLabel = if (selected) "Deselect message" else "Open message",
                onClick = onRowClick,
                onLongClickLabel = "Select message",
                onLongClick = onLongPress,
            )
            .semantics { this.selected = selected }
            .padding(horizontal = GlassSpacing.base, vertical = GlassSpacing.md),
        horizontalArrangement = Arrangement.spacedBy(GlassSpacing.md),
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
            // Top line spans full content width: Sender on the left, unread dot + timestamp on the right
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GlassSpacing.sm),
            ) {
                Text(
                    text = displayName,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (row.unread) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = textPrimary,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (row.unread) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(interactiveAccent),
                        )
                    }
                    Text(
                        text = timestamp,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (row.unread) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (row.unread) interactiveAccent else textMuted,
                        maxLines = 1,
                    )
                }
            }

            // Lower line: Subject/thread/preview/chips on left, delivery chip + Star/MoreVert on right
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(GlassSpacing.xs),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = row.subject.ifBlank { "(No subject)" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (row.unread) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (row.unread) textPrimary else textSecondary,
                    )
                    if (row.messageCount > 1) {
                        Text(
                            text = "${row.messageCount} ${if (row.messageCount == 1) "message" else "messages"} · ${row.participantCount} ${if (row.participantCount == 1) "participant" else "participants"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (row.preview.isNotBlank()) {
                        Text(
                            text = row.preview,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = textMuted,
                        )
                    }

                    val visibleLabel = row.labels.firstOrNull { isUserLabelChip(it) }
                    if (visibleLabel != null || row.hasAttachment) {
                        Row(
                            modifier = Modifier.padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GlassSpacing.xs),
                        ) {
                            if (row.hasAttachment) {
                                Icon(
                                    Icons.Outlined.AttachFile,
                                    contentDescription = "Has attachment",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                            visibleLabel?.let { label ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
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
                        }
                    }
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    deliveryBadge?.let { badge ->
                        DeliveryCalendarChip(
                            badge = badge,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { vm.mutation(row, "star") },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                if (row.starred) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                                contentDescription = if (row.starred) "Unstar" else "Star",
                                tint = if (row.starred) Color(0xFFD9A441) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.size(20.dp),
                            )
                        }

                        Box {
                            IconButton(
                                onClick = { menuOpen = true },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.MoreVert,
                                    contentDescription = "Message actions",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }

                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(if (row.unread) "Mark as read" else "Mark as unread") },
                                    leadingIcon = {
                                        Icon(
                                            if (row.unread) Icons.Outlined.MarkEmailRead else Icons.Outlined.MarkEmailUnread,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        menuOpen = false
                                        vm.mutation(row, "read")
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (row.starred) "Unstar" else "Star") },
                                    leadingIcon = {
                                        Icon(
                                            if (row.starred) Icons.Outlined.StarBorder else Icons.Outlined.Star,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        menuOpen = false
                                        vm.mutation(row, "star")
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Archive") },
                                    leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null) },
                                    onClick = {
                                        menuOpen = false
                                        vm.mutation(row, "archive")
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                    onClick = {
                                        menuOpen = false
                                        vm.mutation(row, "delete")
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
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
            .size(42.dp),
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(avatarBackground)
                .border(1.dp, ambientTint.copy(alpha = 0.45f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = initials,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }

        if (badgeSpec != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(17.dp)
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
                    modifier = Modifier.size(11.dp),
                )
            }
        }
    }
}

@Composable
private fun DeliveryCalendarChip(
    badge: DeliveryDateBadge,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(GlassRadius.sm)
    Column(
        modifier = modifier
            .width(IntrinsicSize.Max)
            .widthIn(min = 40.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(
                width = 0.75.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
                shape = shape,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primary)
                .padding(horizontal = 6.dp, vertical = 1.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = badge.dayOfWeek,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimary,
                maxLines = 1,
            )
        }
        Text(
            text = badge.dayOfMonth,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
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

internal fun isUserLabelChip(label: String): Boolean = !label.startsWith("\\") && !label.equals("INBOX", ignoreCase = true)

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
