@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.glassmail.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.glassmail.designsystem.GlassRadius
import com.glassmail.designsystem.GlassSpacing
import com.glassmail.designsystem.glass.GlassPresets
import com.glassmail.designsystem.glass.GlassQuality
import com.glassmail.designsystem.glass.GlassSurface
import com.glassmail.designsystem.glass.glassPress
import com.glassmail.domain.mail.MailMessage

@Composable
fun ReaderMoreSheet(
    starred: Boolean,
    hasUnsubscribe: Boolean,
    quality: GlassQuality,
    onReplySenderOnly: () -> Unit,
    onToggleStar: () -> Unit,
    onMarkUnread: () -> Unit,
    onEditLabels: () -> Unit,
    onUnsubscribe: () -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    ReaderGlassSheetContainer(quality = quality, onDismiss = onDismiss) {
        ReaderSheetActionRow(
            icon = Icons.AutoMirrored.Outlined.Reply,
            label = "Reply to sender only",
            onClick = {
                onDismiss()
                onReplySenderOnly()
            },
        )
        ReaderSheetActionRow(
            icon = if (starred) Icons.Outlined.Star else Icons.Outlined.StarBorder,
            label = if (starred) "Unstar" else "Star",
            onClick = {
                onDismiss()
                onToggleStar()
            },
        )
        ReaderSheetActionRow(
            icon = Icons.Outlined.MarkEmailUnread,
            label = "Mark unread",
            onClick = {
                onDismiss()
                onMarkUnread()
            },
        )
        ReaderSheetActionRow(
            icon = Icons.AutoMirrored.Outlined.Label,
            label = "Edit labels",
            onClick = {
                onDismiss()
                onEditLabels()
            },
        )
        if (hasUnsubscribe) {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = GlassSpacing.xs),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
            )
            ReaderSheetActionRow(
                icon = Icons.Outlined.NotificationsOff,
                label = "Unsubscribe",
                tint = MaterialTheme.colorScheme.primary,
                onClick = {
                    onDismiss()
                    onUnsubscribe()
                },
            )
        }
    }
}

@Composable
fun ReaderUnsubscribeSheet(
    target: UnsubscribeTarget,
    quality: GlassQuality,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    ReaderGlassSheetContainer(quality = quality, onDismiss = onDismiss) {
        Text(
            text = "Unsubscribe",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = GlassSpacing.md, vertical = GlassSpacing.xs),
        )
        Text(
            text = when (target) {
                is UnsubscribeTarget.Https -> "Send an unsubscribe request to ${target.host}?"
                is UnsubscribeTarget.Mailto -> "Open an unsubscribe email to ${target.address}?"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = GlassSpacing.md, vertical = GlassSpacing.xs),
        )
        Spacer(Modifier.height(GlassSpacing.sm))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GlassSpacing.md),
            horizontalArrangement = Arrangement.spacedBy(GlassSpacing.sm),
        ) {
            val cancelInteraction = remember { MutableInteractionSource() }
            OutlinedButton(
                onClick = onDismiss,
                interactionSource = cancelInteraction,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .glassPress(cancelInteraction),
            ) {
                Text("Cancel")
            }
            val confirmInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = onConfirm,
                interactionSource = confirmInteraction,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .glassPress(confirmInteraction),
            ) {
                Text("Unsubscribe")
            }
        }
    }
}

@Composable
fun ReaderLabelsSheet(
    message: MailMessage,
    quality: GlassQuality,
    onToggleLabel: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val choices = remember(message.labels) {
        (message.labels.filter(::isUserLabelChip) + listOf("Work", "Travel", "Personal", "Follow Up")).distinct()
    }
    ReaderGlassSheetContainer(quality = quality, onDismiss = onDismiss) {
        Text(
            text = "Labels",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = GlassSpacing.md, vertical = GlassSpacing.xs),
        )
        choices.forEach { label ->
            val applied = label in message.labels
            val interactionSource = remember(label) { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .glassPress(interactionSource)
                    .clip(RoundedCornerShape(GlassRadius.md))
                    .background(
                        if (applied) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                        else Color.Transparent,
                    )
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Checkbox,
                        onClick = { onToggleLabel(label, !applied) },
                    )
                    .padding(horizontal = GlassSpacing.md, vertical = GlassSpacing.sm),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (applied) FontWeight.SemiBold else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (applied) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = "Applied",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(GlassSpacing.xs))
        Button(
            onClick = onDismiss,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GlassSpacing.md)
                .heightIn(min = 48.dp),
        ) {
            Text("Done")
        }
    }
}

@Composable
private fun ReaderSheetActionRow(
    icon: ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .glassPress(interactionSource)
            .clip(RoundedCornerShape(GlassRadius.md))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = GlassSpacing.md, vertical = GlassSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GlassSpacing.md),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = tint,
        )
    }
}

@Composable
private fun ReaderGlassSheetContainer(
    quality: GlassQuality,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        GlassSurface(
            material = GlassPresets.Sheet.copy(
                tint = MaterialTheme.colorScheme.surface,
                opacity = 0.92f,
                cornerRadius = 28.dp,
            ),
            tierOverride = quality,
            shape = shape,
            backdropSampling = true,
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    shape = shape,
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {},
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = GlassSpacing.md, vertical = GlassSpacing.base),
                verticalArrangement = Arrangement.spacedBy(GlassSpacing.xs),
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(bottom = GlassSpacing.xs),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)),
                    )
                }
                content()
                Spacer(Modifier.height(GlassSpacing.xs))
            }
        }
    }
}
