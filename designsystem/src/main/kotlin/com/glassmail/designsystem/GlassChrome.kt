package com.glassmail.designsystem

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.Crossfade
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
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
import com.glassmail.designsystem.LocalGlassPalette
import com.glassmail.designsystem.glass.BackdropSource
import com.glassmail.designsystem.glass.GlassPresets
import com.glassmail.designsystem.glass.GlassQuality
import com.glassmail.designsystem.glass.GlassSurface
import com.glassmail.designsystem.glass.LocalGlassPreferences
import com.glassmail.designsystem.glass.LocalBackdropSource
import com.glassmail.designsystem.glass.glassPress

enum class InboxBarState { EXPANDED, COLLAPSED, LOCKED_SEARCH, LOCKED_MULTISELECT }

data class InboxTopBarState(
    val barState: InboxBarState = InboxBarState.EXPANDED,
    val activeMailbox: String = "Primary",
    val accountFilter: String? = null,
    val searchQuery: String = "",
    val isSearchFocused: Boolean = false,
    val selectedCategory: String = "Primary",
    val categoryUnreadCounts: Map<String, Int> = emptyMap(),
    val onCategorySelected: (String) -> Unit = {},
    val selectedThreadIds: Set<String> = emptySet(),
    val onExitSelection: () -> Unit = {},
    val onArchiveSelected: () -> Unit = {},
    val onDeleteSelected: () -> Unit = {},
    val onAccountMenu: () -> Unit = {},
    val syncStatus: String? = null,
    val onCollapsePillTap: () -> Unit = {},
    val onSearchToggle: (Boolean) -> Unit = {},
)

/** Scroll-persistent inbox chrome. State and scroll decisions are owned by the caller. */
@Composable
fun GlassMailTopBar(
    state: InboxTopBarState,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = LocalGlassPreferences.current.reduceMotion
    val collapsed = state.barState == InboxBarState.COLLAPSED
    val lockedSearch = state.barState == InboxBarState.LOCKED_SEARCH
    val lockedSelection = state.barState == InboxBarState.LOCKED_MULTISELECT
    val compact = collapsed || lockedSearch || lockedSelection
    val height by animateDpAsState(
        targetValue = when {
            collapsed -> 56.dp
            lockedSearch || lockedSelection -> 68.dp
            else -> 168.dp
        },
        animationSpec = if (reduceMotion) tween(120) else spring(
            stiffness = Spring.StiffnessMediumLow,
            dampingRatio = 0.88f,
        ),
        label = "inboxTopBarHeight",
    )
    val inset by animateDpAsState(
        targetValue = if (collapsed) 16.dp else 0.dp,
        animationSpec = if (reduceMotion) tween(120) else spring(
            stiffness = Spring.StiffnessMediumLow,
            dampingRatio = 0.88f,
        ),
        label = "inboxTopBarInset",
    )
    val corner = if (compact) 28.dp else 24.dp
    val shape = RoundedCornerShape(corner)
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.35f
    val fill = if (dark) LocalGlassPalette.current.glassSurfaceFillDark else LocalGlassPalette.current.glassSurfaceFillLight
    val rim = if (dark) LocalGlassPalette.current.glassSpecularTopRimDark else LocalGlassPalette.current.glassSpecularTopRimLight
    val tint = if (dark) LocalGlassPalette.current.glassRimTintDark else LocalGlassPalette.current.glassRimTintLight
    val primaryText = if (dark) LocalGlassPalette.current.textPrimaryDark else LocalGlassPalette.current.textPrimaryLight
    val secondaryText = if (dark) LocalGlassPalette.current.textSecondaryDark else LocalGlassPalette.current.textSecondaryLight

    Box(modifier.fillMaxWidth().height(height), contentAlignment = Alignment.TopCenter) {
        GlassSurface(
            material = GlassPresets.Toolbar.copy(tint = fill, opacity = 0.92f, cornerRadius = corner),
            shape = shape,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = inset)
                .height(height)
                .border(1.dp, Brush.linearGradient(listOf(rim, tint.copy(alpha = 0.62f))), shape)
                .then(if (collapsed) Modifier.clickable(onClick = state.onCollapsePillTap) else Modifier)
                .semantics(mergeDescendants = true) {
                    contentDescription = when {
                        collapsed -> "Collapsed inbox bar. ${state.activeMailbox}. Tap to return to top."
                        lockedSearch -> "Search inbox bar"
                        lockedSelection -> "Bulk actions for ${state.selectedThreadIds.size} selected messages"
                        else -> "Inbox top bar for ${state.activeMailbox}"
                    }
                },
            backdropSampling = true,
        ) {
            Crossfade(
                targetState = state.barState,
                animationSpec = tween(if (reduceMotion) 120 else 240),
                label = "inboxTopBarContents",
            ) { barState ->
                when (barState) {
                    InboxBarState.COLLAPSED -> Row(
                        Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(if (dark) LocalGlassPalette.current.interactiveAccentDark else LocalGlassPalette.current.interactiveAccentLight))
                        Text(state.activeMailbox, color = primaryText, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        state.accountFilter?.let { AccountMarker(it, dark, state.onAccountMenu) }
                        Spacer(Modifier.weight(1f))
                        StatusDot(state.syncStatus, dark)
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).clickable { state.onSearchToggle(true) }
                                .semantics { contentDescription = "Search mail" },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Outlined.Search, null, tint = primaryText) }
                    }
                    InboxBarState.LOCKED_SEARCH -> Row(
                        Modifier.fillMaxSize().padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Outlined.Search, null, tint = secondaryText)
                        Text(state.searchQuery.ifBlank { "Search mail" }, Modifier.weight(1f), color = if (state.searchQuery.isBlank()) secondaryText else primaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Box(Modifier.size(40.dp).clip(CircleShape).clickable { state.onSearchToggle(false) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Close, "Exit search", tint = primaryText)
                        }
                    }
                    InboxBarState.LOCKED_MULTISELECT -> Row(
                        Modifier.fillMaxSize().padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = "Clear selection",
                            modifier = Modifier.size(40.dp).clip(CircleShape).clickable(onClick = state.onExitSelection),
                            tint = primaryText,
                        )
                        Text("${state.selectedThreadIds.size} selected", Modifier.weight(1f), color = primaryText, fontWeight = FontWeight.SemiBold)
                        Icon(
                            Icons.Outlined.Archive,
                            contentDescription = "Archive selected",
                            modifier = Modifier.size(40.dp).clip(CircleShape).clickable(onClick = state.onArchiveSelected),
                            tint = primaryText,
                        )
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete selected",
                            modifier = Modifier.size(40.dp).clip(CircleShape).clickable(onClick = state.onDeleteSelected),
                            tint = primaryText,
                        )
                    }
                    InboxBarState.EXPANDED -> Column(
                        Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(state.activeMailbox, Modifier.weight(1f), color = primaryText, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            state.accountFilter?.let { AccountMarker(it, dark, state.onAccountMenu) }
                            StatusDot(state.syncStatus, dark)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            listOf("Primary", "Social", "Promotions", "Updates").forEach { label ->
                                val active = label.equals(state.selectedCategory, ignoreCase = true)
                                val unread = state.categoryUnreadCounts[label] ?: 0
                                Text(
                                    text = if (unread > 0) "$label · $unread" else label,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(GlassRadius.pill))
                                        .clickable(role = Role.Tab, onClick = { state.onCategorySelected(label) })
                                        .semantics(mergeDescendants = true) {
                                            selected = active
                                            contentDescription = if (unread > 0) "$label, $unread unread" else label
                                        }
                                        .padding(vertical = 6.dp),
                                    color = if (active) primaryText else secondaryText,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(16.dp))
                                .background(fill.copy(alpha = 0.68f)).clickable { state.onSearchToggle(true) }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Outlined.Search, null, tint = secondaryText, modifier = Modifier.size(18.dp))
                            Text("Search mail", color = secondaryText, style = MaterialTheme.typography.bodyMedium)
                        }
                        Text(state.syncStatus ?: "Inbox", color = secondaryText, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusDot(status: String?, dark: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (status == "IDLE" || status == null) Color(0xFF3E8E6E) else Color(0xFFC2893B)))
        if (!status.isNullOrBlank() && status != "IDLE") {
            Text(status, color = if (dark) LocalGlassPalette.current.textMutedDark else LocalGlassPalette.current.textMutedLight, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun AccountMarker(account: String, dark: Boolean, onClick: () -> Unit) {
    val fill = when {
        account == "1" && dark -> LocalGlassPalette.current.interactiveAccentDark
        account == "1" -> LocalGlassPalette.current.interactiveAccentLight
        dark -> LocalGlassPalette.current.interactivePrimaryDark
        else -> LocalGlassPalette.current.interactivePrimaryLight
    }
    Box(
        Modifier
            .size(48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Switch account, account $account" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(fill),
            contentAlignment = Alignment.Center,
        ) {
            Text(account, color = if (dark) Color(0xFF06211E) else Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
    }
}

/** Compact floating frosted-glass navigation pill with a separate circular Compose FAB. */
@Composable
fun MorphingDock(
    selectedIndex: Int,
    quality: GlassQuality,
    onSelect: (Int) -> Unit,
    onCompose: () -> Unit,
    onInboxHold: () -> Unit = {},
    collapseFraction: () -> Float = { 0f },
    backdropSource: BackdropSource = LocalBackdropSource.current,
    modifier: Modifier = Modifier,
    inboxBadgeCount: Int = 0,
) {
    val reduceMotion = LocalGlassPreferences.current.reduceMotion
    val rawCollapse = collapseFraction().coerceIn(0f, 1f)
    val collapseProgress by animateFloatAsState(
        targetValue = if (reduceMotion) 0f else rawCollapse,
        animationSpec = spring(
            stiffness = Spring.StiffnessMediumLow,
            dampingRatio = 0.85f,
        ),
        label = "dockCollapseProgress",
    )
    val pillHeight by animateDpAsState(
        targetValue = androidx.compose.ui.unit.lerp(66.dp, 54.dp, collapseProgress),
        animationSpec = spring(
            stiffness = Spring.StiffnessMediumLow,
            dampingRatio = 0.85f,
        ),
        label = "dockPillHeight",
    )
    val pillWidth by animateDpAsState(
        targetValue = androidx.compose.ui.unit.lerp(244.dp, 136.dp, collapseProgress),
        animationSpec = spring(
            stiffness = Spring.StiffnessMediumLow,
            dampingRatio = 0.85f,
        ),
        label = "dockPillWidth",
    )
    val fabSize by animateDpAsState(
        targetValue = androidx.compose.ui.unit.lerp(58.dp, 48.dp, collapseProgress),
        animationSpec = spring(
            stiffness = Spring.StiffnessMediumLow,
            dampingRatio = 0.85f,
        ),
        label = "composeFabSize",
    )
    val fabIconSize = androidx.compose.ui.unit.lerp(24.dp, 20.dp, collapseProgress)
    val pillCornerRadius = pillHeight / 2
    val lensCornerRadius = (pillHeight - 10.dp) / 2

    Box(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassSurface(
                material = GlassPresets.Navigation.copy(
                    opacity = 0.88f,
                    tint = MaterialTheme.colorScheme.surface,
                ),
                tierOverride = quality,
                shape = RoundedCornerShape(pillCornerRadius),
                modifier = Modifier
                    .width(pillWidth)
                    .height(pillHeight),
                backdropSampling = true,
                backdropSource = backdropSource,
            ) {
                BoxWithConstraints(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 4.dp, vertical = 3.dp),
                ) {
                    val slotWidth = maxWidth / 2
                    val lensTarget = if (selectedIndex == 1) slotWidth else 0.dp
                    val lensOffset by animateDpAsState(
                        targetValue = lensTarget,
                        animationSpec = if (reduceMotion) tween(0) else spring(
                            stiffness = Spring.StiffnessMediumLow,
                            dampingRatio = 0.86f,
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
                            collapseProgress = collapseProgress,
                            pillCornerRadius = lensCornerRadius,
                            badgeCount = inboxBadgeCount,
                            modifier = Modifier.weight(1f),
                        )
                        DockTab(
                            label = "Settings",
                            icon = Icons.Outlined.Settings,
                            selected = selectedIndex == 1,
                            onClick = { onSelect(1) },
                            collapseProgress = collapseProgress,
                            pillCornerRadius = lensCornerRadius,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            ComposeFab(
                onClick = onCompose,
                fabSize = fabSize,
                iconSize = fabIconSize,
            )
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
    collapseProgress: Float = 0f,
    pillCornerRadius: Dp = GlassRadius.innerLens,
    badgeCount: Int = 0,
    modifier: Modifier = Modifier,
) {
    val labelHeight = ((1f - collapseProgress) * 15).dp
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(pillCornerRadius))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = if (onLongClick == null) null else "Scroll to newest messages",
            )
            .semantics(mergeDescendants = true) {
                contentDescription = label
                role = Role.Tab
                this.selected = selected
                stateDescription = if (selected) "Selected" else "Not selected"
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val iconBoxSize = androidx.compose.ui.unit.lerp(30.dp, 28.dp, collapseProgress)
        Box(Modifier.size(iconBoxSize), contentAlignment = Alignment.Center) {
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
                        .offset(x = 5.dp, y = (-2).dp)
                        .height(15.dp)
                        .widthIn(min = 15.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .border(1.dp, MaterialTheme.colorScheme.surface, CircleShape)
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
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
        if (collapseProgress < 0.98f) {
            Box(
                modifier = Modifier
                    .height(labelHeight)
                    .graphicsLayer {
                        alpha = (1f - collapseProgress * 2.2f).coerceIn(0f, 1f)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ComposeFab(
    onClick: () -> Unit,
    fabSize: Dp,
    iconSize: Dp,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(fabSize)
            .glassPress(interactionSource)
            .shadow(
                elevation = 10.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.24f),
                spotColor = Color.Black.copy(alpha = 0.28f),
            )
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.22f),
                shape = CircleShape,
            )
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
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.Edit,
            contentDescription = null,
            modifier = Modifier.size(iconSize),
            tint = MaterialTheme.colorScheme.onPrimary,
        )
    }
}
