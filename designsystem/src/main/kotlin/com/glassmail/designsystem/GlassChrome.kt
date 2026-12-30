package com.glassmail.designsystem

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Drafts
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glassmail.designsystem.glass.BackdropSource
import com.glassmail.designsystem.glass.GlassPresets
import com.glassmail.designsystem.glass.GlassQuality
import com.glassmail.designsystem.glass.GlassSurface
import com.glassmail.designsystem.glass.LocalBackdropSource
import com.glassmail.designsystem.glass.LocalGlassPreferences
import com.glassmail.designsystem.glass.glassPress

/** Floating frosted-glass navigation dock with four tabs and a separate circular glass write button. */
@Composable
fun MorphingDock(
    selectedIndex: Int,
    quality: GlassQuality,
    onSelect: (Int) -> Unit,
    onCompose: () -> Unit,
    onInboxHold: () -> Unit = {},
    backdropSource: BackdropSource = LocalBackdropSource.current,
    modifier: Modifier = Modifier,
    inboxBadgeCount: Int = 0,
    draftsBadgeCount: Int = 0,
) {
    val reduceMotion = LocalGlassPreferences.current.reduceMotion
    val pillHeight = 64.dp
    val pillCornerRadius = 32.dp
    val lensCornerRadius = 28.dp

    Box(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassSurface(
                material = GlassPresets.Navigation.copy(
                    opacity = 0.68f,
                    tint = MaterialTheme.colorScheme.surface,
                    cornerRadius = pillCornerRadius,
                ),
                tierOverride = quality,
                shape = RoundedCornerShape(pillCornerRadius),
                modifier = Modifier
                    .weight(1f)
                    .height(pillHeight),
                backdropSampling = true,
                backdropSource = backdropSource,
            ) {
                BoxWithConstraints(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                ) {
                    val slotWidth = maxWidth / 4
                    val clampedIndex = selectedIndex.coerceIn(0, 3)
                    val lensOffset by animateDpAsState(
                        targetValue = slotWidth * clampedIndex,
                        animationSpec = if (reduceMotion) tween(0) else spring(
                            stiffness = Spring.StiffnessMediumLow,
                            dampingRatio = 1f,
                        ),
                        label = "dockSelectionLens",
                    )

                    Box(
                        Modifier
                            .offset(x = lensOffset)
                            .width(slotWidth)
                            .fillMaxHeight()
                            .padding(2.dp)
                            .clip(RoundedCornerShape(lensCornerRadius))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)),
                    )

                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        DockTab(
                            label = "Inbox",
                            icon = Icons.Outlined.Inbox,
                            selected = selectedIndex == 0,
                            onClick = { onSelect(0) },
                            onLongClick = onInboxHold,
                            pillCornerRadius = lensCornerRadius,
                            badgeCount = inboxBadgeCount,
                            modifier = Modifier.weight(1f),
                        )
                        DockTab(
                            label = "Search",
                            icon = Icons.Outlined.Search,
                            selected = selectedIndex == 1,
                            onClick = { onSelect(1) },
                            pillCornerRadius = lensCornerRadius,
                            modifier = Modifier.weight(1f),
                        )
                        DockTab(
                            label = "Drafts",
                            icon = Icons.Outlined.Drafts,
                            selected = selectedIndex == 2,
                            onClick = { onSelect(2) },
                            pillCornerRadius = lensCornerRadius,
                            badgeCount = draftsBadgeCount,
                            modifier = Modifier.weight(1f),
                        )
                        DockTab(
                            label = "Settings",
                            icon = Icons.Outlined.Settings,
                            selected = selectedIndex == 3,
                            onClick = { onSelect(3) },
                            pillCornerRadius = lensCornerRadius,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            ComposeFab(
                onClick = onCompose,
                quality = quality,
                backdropSource = backdropSource,
            )
        }
    }
}

/** Floating frosted-glass navigation rail for expanded (>= 840dp) layouts with write button and four tabs. */
@Composable
fun GlassNavigationRail(
    selectedIndex: Int,
    quality: GlassQuality,
    onSelect: (Int) -> Unit,
    onCompose: () -> Unit,
    onInboxHold: () -> Unit = {},
    backdropSource: BackdropSource = LocalBackdropSource.current,
    modifier: Modifier = Modifier,
    inboxBadgeCount: Int = 0,
    draftsBadgeCount: Int = 0,
) {
    val reduceMotion = LocalGlassPreferences.current.reduceMotion
    val railWidth = 84.dp
    val railCornerRadius = 32.dp
    val lensCornerRadius = 24.dp

    Column(
        modifier = modifier
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(start = 12.dp, top = 8.dp, bottom = 10.dp)
            .width(railWidth)
            .fillMaxHeight(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ComposeFab(
            onClick = onCompose,
            quality = quality,
            backdropSource = backdropSource,
        )

        GlassSurface(
            material = GlassPresets.Navigation.copy(
                opacity = 0.68f,
                tint = MaterialTheme.colorScheme.surface,
                cornerRadius = railCornerRadius,
            ),
            tierOverride = quality,
            shape = RoundedCornerShape(railCornerRadius),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            backdropSampling = true,
            backdropSource = backdropSource,
        ) {
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
            ) {
                val slotHeight = (maxHeight / 4).coerceAtMost(84.dp)
                val clampedIndex = selectedIndex.coerceIn(0, 3)
                val lensOffset by animateDpAsState(
                    targetValue = slotHeight * clampedIndex,
                    animationSpec = if (reduceMotion) tween(0) else spring(
                        stiffness = Spring.StiffnessMediumLow,
                        dampingRatio = 1f,
                    ),
                    label = "railSelectionLens",
                )

                Box(
                    Modifier
                        .offset(y = lensOffset)
                        .fillMaxWidth()
                        .height(slotHeight)
                        .padding(2.dp)
                        .clip(RoundedCornerShape(lensCornerRadius))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)),
                )

                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    DockTab(
                        label = "Inbox",
                        icon = Icons.Outlined.Inbox,
                        selected = selectedIndex == 0,
                        onClick = { onSelect(0) },
                        onLongClick = onInboxHold,
                        pillCornerRadius = lensCornerRadius,
                        badgeCount = inboxBadgeCount,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(slotHeight),
                    )
                    DockTab(
                        label = "Search",
                        icon = Icons.Outlined.Search,
                        selected = selectedIndex == 1,
                        onClick = { onSelect(1) },
                        pillCornerRadius = lensCornerRadius,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(slotHeight),
                    )
                    DockTab(
                        label = "Drafts",
                        icon = Icons.Outlined.Drafts,
                        selected = selectedIndex == 2,
                        onClick = { onSelect(2) },
                        pillCornerRadius = lensCornerRadius,
                        badgeCount = draftsBadgeCount,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(slotHeight),
                    )
                    DockTab(
                        label = "Settings",
                        icon = Icons.Outlined.Settings,
                        selected = selectedIndex == 3,
                        onClick = { onSelect(3) },
                        pillCornerRadius = lensCornerRadius,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(slotHeight),
                    )
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun DockTab(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    pillCornerRadius: Dp = 28.dp,
    badgeCount: Int = 0,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(pillCornerRadius))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = if (onLongClick == null) null else "Scroll to newest messages",
            )
            .semantics(mergeDescendants = true) {
                contentDescription = if (badgeCount > 0) "$label, $badgeCount" else label
                role = Role.Tab
                this.selected = selected
                stateDescription = if (selected) "Selected" else "Not selected"
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 6.dp, y = (-2).dp)
                        .height(15.dp)
                        .widthIn(min = 15.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .border(1.dp, MaterialTheme.colorScheme.surface, CircleShape)
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    FontScaleLimit(max = 1f) {
                        Text(
                            text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.onPrimary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        FontScaleLimit(max = 1.15f) {
            Text(
                text = label,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, lineHeight = 14.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ComposeFab(
    onClick: () -> Unit,
    quality: GlassQuality,
    backdropSource: BackdropSource,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    GlassSurface(
        material = GlassPresets.FloatingAction.copy(
            tint = MaterialTheme.colorScheme.primaryContainer,
            opacity = 0.90f,
            cornerRadius = 32.dp,
        ),
        tierOverride = quality,
        shape = CircleShape,
        backdropSampling = true,
        backdropSource = backdropSource,
        modifier = modifier
            .size(64.dp)
            .glassPress(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClickLabel = "Compose email",
                role = Role.Button,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = "Compose email"
                role = Role.Button
            },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}
