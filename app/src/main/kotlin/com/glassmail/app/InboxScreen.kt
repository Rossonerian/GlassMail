@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.glassmail.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.glassmail.designsystem.GlassRadius
import com.glassmail.designsystem.GlassMailTopBar
import com.glassmail.designsystem.GlassSpacing
import com.glassmail.designsystem.InboxBarState
import com.glassmail.designsystem.InboxTopBarState
import com.glassmail.designsystem.glass.GlassPresets
import com.glassmail.designsystem.glass.GlassQuality
import com.glassmail.designsystem.glass.GlassSurface
import com.glassmail.designsystem.glass.GlassTier
import com.glassmail.designsystem.glass.LocalGlassPreferences
import com.glassmail.domain.mail.MailAccount
import com.glassmail.domain.mail.MailCategory
import kotlinx.coroutines.flow.collect

enum class InboxFilter {
    All,
    Unread,
    Starred,
}

@Composable
fun InboxScreen(
    vm: AppViewModel,
    account: MailAccount?,
    quality: GlassQuality,
    open: (String) -> Unit,
    openPalette: () -> Unit,
    onDockCollapseChanged: (Float) -> Unit,
    listState: LazyListState,
    searchListState: LazyListState,
    searchExpanded: Boolean,
    onSearchExpandedChange: (Boolean) -> Unit,
    onAddAccount: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by vm.inboxUiState.collectAsStateWithLifecycle()
    val searchState by vm.searchUiState.collectAsStateWithLifecycle()
    val undoableArchive by vm.undoableArchive.collectAsStateWithLifecycle()
    val failedMutations by vm.failedMutations.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val refreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    val olderMail by vm.olderMail.collectAsStateWithLifecycle()
    val selectedAccount = state.account ?: account ?: state.accounts.firstOrNull()
    val olderAccounts = if (state.unifiedInbox) state.accounts else listOfNotNull(selectedAccount)
    val isSyncing = refreshing || selectedAccount?.syncState?.equals("SYNCING", ignoreCase = true) == true
    val allMessages = state.messages
    var activeFilter by rememberSaveable { mutableStateOf(InboxFilter.All) }
    var restoredCategory by rememberSaveable { mutableStateOf(state.selectedCategory) }
    var restoredSearchQuery by rememberSaveable { mutableStateOf(searchState.query) }
    var accountMenuOpen by remember { mutableStateOf(false) }
    var selectedThreadIds by rememberSaveable { mutableStateOf(emptySet<String>()) }
    val searchFocusRequester = remember { FocusRequester() }

    BackHandler(enabled = searchExpanded) { onSearchExpandedChange(false) }
    LaunchedEffect(restoredCategory) { vm.selectCategory(restoredCategory) }
    LaunchedEffect(restoredSearchQuery) { vm.setSearchQuery(restoredSearchQuery) }
    LaunchedEffect(searchExpanded) {
        if (searchExpanded) searchFocusRequester.requestFocus()
    }
    LaunchedEffect(undoableArchive?.actionId) {
        val action = undoableArchive ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar("Conversation archived", actionLabel = "Undo")
        if (result == SnackbarResult.ActionPerformed) vm.undoArchive(action.actionId)
        else vm.dismissUndoArchive(action.actionId)
    }

    val filteredMessages = remember(allMessages, activeFilter) {
        when (activeFilter) {
            InboxFilter.All -> allMessages
            InboxFilter.Unread -> allMessages.filter { it.unread }
            InboxFilter.Starred -> allMessages.filter { it.starred }
        }
    }

    val unreadCount = remember(allMessages) { allMessages.count { it.unread } }
    val starredCount = remember(allMessages) { allMessages.count { it.starred } }

    val visibleMessages = if (searchExpanded && searchState.query.isNotBlank()) searchState.messages else filteredMessages
    val activeListState = if (searchExpanded) searchListState else listState
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var barState by rememberSaveable { mutableStateOf(InboxBarState.EXPANDED) }
    LaunchedEffect(activeListState, searchExpanded, selectedThreadIds) {
        if (searchExpanded) barState = InboxBarState.LOCKED_SEARCH
        else if (selectedThreadIds.isNotEmpty()) barState = InboxBarState.LOCKED_MULTISELECT
        snapshotFlow {
            Triple(
                activeListState.firstVisibleItemIndex,
                activeListState.firstVisibleItemScrollOffset,
                activeListState.canScrollBackward to activeListState.canScrollForward,
            )
        }.collect { (index, offsetPx, scrollability) ->
            if (searchExpanded) {
                barState = InboxBarState.LOCKED_SEARCH
            } else if (selectedThreadIds.isNotEmpty()) {
                barState = InboxBarState.LOCKED_MULTISELECT
            } else if (!scrollability.first && !scrollability.second) {
                barState = InboxBarState.EXPANDED
            } else {
                val offsetDp = if (index > 0) 25.dp else with(density) { offsetPx.toDp() }
                if (barState == InboxBarState.LOCKED_SEARCH || barState == InboxBarState.LOCKED_MULTISELECT) {
                    barState = if (offsetDp > 24.dp) InboxBarState.COLLAPSED else InboxBarState.EXPANDED
                } else when {
                    offsetDp > 24.dp -> barState = InboxBarState.COLLAPSED
                    offsetDp <= 2.dp -> barState = InboxBarState.EXPANDED
                }
            }
        }
    }
    val promotionsSummary = state.promotionsSummary
    val showPromotionsCard = !searchExpanded &&
        state.selectedCategory == MailCategory.PRIMARY &&
        promotionsSummary != null
    val timeGroups = remember(visibleMessages, searchExpanded) {
        if (searchExpanded) emptyList() else groupMessagesByTime(visibleMessages)
    }

    LaunchedEffect(searchState.query, searchExpanded) {
        if (searchExpanded && searchState.query.isNotBlank()) searchListState.scrollToItem(0)
    }

    LaunchedEffect(activeListState) {
        snapshotFlow { activeListState.isScrollInProgress }
            .collect { isScrolling ->
                onDockCollapseChanged(if (isScrolling) 1f else 0f)
            }
    }

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = {
            SnackbarHost(
                snackbarHostState,
                modifier = Modifier.padding(bottom = 96.dp),
            )
        },
        modifier = modifier.fillMaxSize(),
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
        when {
            selectedAccount == null -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(GlassSpacing.xl),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        Icons.Outlined.Inbox,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                    )
                    Spacer(Modifier.height(GlassSpacing.base))
                    Text("No Account Connected", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(GlassSpacing.xs))
                    Text(
                        if (BuildConfig.DEBUG) "Connect a Gmail account in Settings or seed debug mail."
                        else "Connect a Gmail account to read your mail.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(GlassSpacing.base))
                    if (BuildConfig.DEBUG) {
                        Button(onClick = { vm.seed(100) }) {
                            Text("Seed 100 debug messages")
                        }
                    } else {
                        Button(onClick = onAddAccount) {
                            Text("Connect Gmail")
                        }
                    }
                }
            }
            searchExpanded && searchState.isLoading -> {
                Column(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    androidx.compose.material3.CircularProgressIndicator()
                    Spacer(Modifier.height(GlassSpacing.md))
                    Text("Searching your cached mail…", style = MaterialTheme.typography.bodyMedium)
                }
            }
            visibleMessages.isEmpty() && !(showPromotionsCard && activeFilter == InboxFilter.All) -> {
                EmptyMailboxNotice(
                    searchExpanded = searchExpanded,
                    searchQuery = searchState.query,
                    activeFilter = activeFilter,
                    syncState = selectedAccount.syncState,
                    isSyncing = isSyncing,
                    onRefresh = vm::refresh,
                    olderFooter = {
                        if (!searchExpanded) olderAccounts.forEach { target ->
                            OlderMailFooter(vm, target, olderMail[target.accountId] ?: OlderMailUiState(), isSyncing, state.unifiedInbox)
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(GlassSpacing.xl),
                )
            }
            else -> {
                val scrollBackdrop = com.glassmail.designsystem.glass.LocalBackdropSource.current
                val scrollFrozen = activeListState.isScrollInProgress
                androidx.compose.runtime.LaunchedEffect(scrollFrozen) { scrollBackdrop.setFrozen(scrollFrozen) }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    state = activeListState,
                    contentPadding = PaddingValues(
                        start = GlassSpacing.md,
                        end = GlassSpacing.md,
                        top = androidx.compose.animation.core.animateDpAsState(
                            targetValue = when {
                                searchExpanded -> 84.dp
                                selectedThreadIds.isNotEmpty() -> 84.dp
                                barState == InboxBarState.COLLAPSED -> 72.dp
                                else -> 320.dp
                            },
                            animationSpec = androidx.compose.animation.core.tween(240),
                            label = "inboxListTopPad",
                        ).value,
                        bottom = 128.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    if (!searchExpanded && state.selectedCategory == MailCategory.PRIMARY) {
                        promotionsSummary?.let { summary ->
                            item(key = "promotions_summary", contentType = "promotionsSummary") {
                                StackedPromotionsCard(
                                    summary = summary,
                                    onClick = {
                                        restoredCategory = MailCategory.PROMOTIONS
                                        vm.selectCategory(MailCategory.PROMOTIONS)
                                    },
                                    modifier = Modifier.padding(bottom = GlassSpacing.md),
                                )
                            }
                        }
                    }
                    if (searchExpanded) {
                        items(
                            items = visibleMessages,
                            key = { it.messageId },
                            contentType = { "mailItem" },
                        ) { row ->
                            MailRow(
                                row = row,
                                open = open,
                                vm = vm,
                                modifier = Modifier.padding(bottom = GlassSpacing.md),
                                groupedInSection = false,
                                selected = row.messageId in selectedThreadIds,
                                selectionMode = selectedThreadIds.isNotEmpty(),
                                onSelectionChange = { shouldSelect ->
                                    selectedThreadIds = if (shouldSelect) selectedThreadIds + row.messageId else selectedThreadIds - row.messageId
                                },
                            )
                        }
                    } else if (timeGroups.isEmpty()) {
                        item(key = "empty_primary", contentType = "emptyPrimary") {
                            EmptyMailboxNotice(
                                searchExpanded = false,
                                searchQuery = "",
                                activeFilter = activeFilter,
                                syncState = selectedAccount.syncState,
                                isSyncing = isSyncing,
                                onRefresh = vm::refresh,
                                olderFooter = {},
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = GlassSpacing.xl, horizontal = GlassSpacing.md),
                            )
                        }
                    } else {
                        timeGroups.forEach { group ->
                            item(
                                key = "header:${group.label}",
                                contentType = "timeSectionHeader",
                            ) {
                                TimeSectionHeader(
                                    label = group.label,
                                    count = group.messages.size,
                                )
                            }
                            itemsIndexed(
                                items = group.messages,
                                key = { _, row -> row.messageId },
                                contentType = { _, _ -> "mailItem" },
                            ) { index, row ->
                                TimeSectionRowSlice(
                                    isLast = index == group.messages.lastIndex,
                                    showDivider = index > 0,
                                ) {
                                    MailRow(
                                        row = row,
                                        open = open,
                                        vm = vm,
                                        groupedInSection = true,
                                        selected = row.messageId in selectedThreadIds,
                                        selectionMode = selectedThreadIds.isNotEmpty(),
                                        onSelectionChange = { shouldSelect ->
                                            selectedThreadIds = if (shouldSelect) selectedThreadIds + row.messageId else selectedThreadIds - row.messageId
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (!searchExpanded) items(olderAccounts, key = { "older:${it.accountId}" }, contentType = { "olderMail" }) { target ->
                        OlderMailFooter(vm, target, olderMail[target.accountId] ?: OlderMailUiState(), isSyncing, state.unifiedInbox)
                    }
                }
            }

        }

            val mailboxLabel = if (state.unifiedInbox) "All inboxes" else categoryLabel(restoredCategory)
            val accountIndex = if (state.unifiedInbox) null else state.accounts.indexOf(selectedAccount).takeIf { it >= 0 }?.plus(1)?.toString()
            val effectiveBarState = when {
                searchExpanded -> InboxBarState.LOCKED_SEARCH
                selectedThreadIds.isNotEmpty() -> InboxBarState.LOCKED_MULTISELECT
                else -> barState
            }
            val topBarState = InboxTopBarState(
                barState = effectiveBarState,
                activeMailbox = mailboxLabel,
                accountFilter = accountIndex,
                searchQuery = restoredSearchQuery,
                isSearchFocused = searchExpanded,
                selectedCategory = categoryLabel(restoredCategory),
                selectedThreadIds = selectedThreadIds,
                onExitSelection = { selectedThreadIds = emptySet() },
                onArchiveSelected = {
                    if (selectedThreadIds.isNotEmpty()) vm.threadMutation(selectedThreadIds.toList(), "archive")
                    selectedThreadIds = emptySet()
                },
                onDeleteSelected = {
                    if (selectedThreadIds.isNotEmpty()) vm.threadMutation(selectedThreadIds.toList(), "delete")
                    selectedThreadIds = emptySet()
                },
                onAccountMenu = { accountMenuOpen = true },
                categoryUnreadCounts = state.unreadByCategory.entries.associate { (category, count) -> categoryLabel(category) to count },
                onCategorySelected = { label ->
                    MailCategory.all.firstOrNull { categoryLabel(it) == label }?.let { category ->
                        restoredCategory = category
                        vm.selectCategory(category)
                    }
                },
                syncStatus = when {
                    isSyncing -> "SYNCING"
                    selectedAccount?.syncState?.startsWith("ERROR_", ignoreCase = true) == true -> syncStatus(selectedAccount.syncState)
                    else -> "IDLE"
                },
                onCollapsePillTap = {
                    scope.launch {
                        activeListState.animateScrollToItem(0)
                        barState = InboxBarState.EXPANDED
                    }
                },
                onSearchToggle = onSearchExpandedChange,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = padding.calculateTopPadding()),
                verticalArrangement = Arrangement.spacedBy(GlassSpacing.xs),
            ) {
                GlassMailTopBar(state = topBarState, modifier = Modifier.fillMaxWidth())
                if (failedMutations.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = GlassSpacing.base, vertical = GlassSpacing.xs)
                            .clip(RoundedCornerShape(GlassRadius.md))
                            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = .55f))
                            .padding(horizontal = GlassSpacing.md, vertical = GlassSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(GlassSpacing.sm))
                        Text("${failedMutations.values.sum()} action(s) couldn't be applied", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        androidx.compose.material3.TextButton(onClick = { vm.retryFailedActions(failedMutations.keys.toList()) }) { Text("Retry", color = MaterialTheme.colorScheme.error) }
                        androidx.compose.material3.TextButton(onClick = { vm.dismissFailedActions(failedMutations.keys.toList()) }) { Text("Dismiss", color = MaterialTheme.colorScheme.onErrorContainer) }
                    }
                }
                if (effectiveBarState == InboxBarState.EXPANDED) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = GlassSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box {
                            IconButton(onClick = { accountMenuOpen = true }) {
                                Text(
                                    text = if (state.unifiedInbox) "✉" else (selectedAccount?.email?.firstOrNull() ?: 'G').uppercase(),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            DropdownMenu(expanded = accountMenuOpen, onDismissRequest = { accountMenuOpen = false }) {
                                state.accounts.forEach { mailboxAccount ->
                                    DropdownMenuItem(
                                        text = { Text(mailboxAccount.email) },
                                        onClick = { accountMenuOpen = false; vm.selectAccount(mailboxAccount.accountId) },
                                    )
                                }
                                if (state.accounts.size > 1) DropdownMenuItem(
                                    text = { Text("Unified inbox") },
                                    onClick = { accountMenuOpen = false; vm.setUnifiedInbox(true) },
                                )
                                if (state.accounts.size < 2) DropdownMenuItem(
                                    text = { Text("Add account") },
                                    onClick = { accountMenuOpen = false; onAddAccount() },
                                )
                            }
                        }
                        Text(selectedAccount?.email ?: "No account", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
                        IconButton(onClick = vm::refresh, enabled = !isSyncing) {
                            if (isSyncing) androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Outlined.Refresh, contentDescription = "Sync mailbox", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = openPalette) {
                            Icon(Icons.Outlined.MoreHoriz, contentDescription = "Open command palette", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = GlassSpacing.md),
                        horizontalArrangement = Arrangement.spacedBy(GlassSpacing.xs),
                    ) {
                        items(InboxFilter.values()) { filter ->
                            CompactGlassChip(
                                selected = activeFilter == filter,
                                onClick = { activeFilter = filter },
                                label = when (filter) {
                                    InboxFilter.All -> "All (${allMessages.size})"
                                    InboxFilter.Unread -> "Unread ($unreadCount)"
                                    InboxFilter.Starred -> "Starred ($starredCount)"
                                },
                            )
                        }
                    }
                } else if (effectiveBarState == InboxBarState.LOCKED_SEARCH) {
                    TextField(
                        value = restoredSearchQuery,
                        onValueChange = { query -> restoredSearchQuery = query; vm.setSearchQuery(query) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = GlassSpacing.md, vertical = GlassSpacing.xs)
                            .focusRequester(searchFocusRequester).clip(RoundedCornerShape(GlassRadius.lg)),
                        placeholder = { Text("Search sender, subject, or message…") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        trailingIcon = {
                            if (restoredSearchQuery.isNotBlank()) IconButton(onClick = { restoredSearchQuery = ""; vm.setSearchQuery("") }) {
                                Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                            }
                        },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            cursorColor = MaterialTheme.colorScheme.primary,
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedIndicatorColor = MaterialTheme.colorScheme.primary,
                            unfocusedIndicatorColor = MaterialTheme.colorScheme.outlineVariant,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactGlassChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    badgeCount: Int = 0,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.36f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    }

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(GlassRadius.pill))
            .clickable(
                role = Role.Tab,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .height(34.dp)
                .clip(RoundedCornerShape(GlassRadius.pill))
                .background(containerColor)
                .border(0.75.dp, borderColor, RoundedCornerShape(GlassRadius.pill))
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
            )
            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(GlassRadius.pill))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                        )
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun StackedPromotionsCard(
    summary: PromotionsSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val senderLabel = remember(summary.latestSender) {
        parseSenderDisplayName(summary.latestSender).trim()
    }
    val previewBody = summary.latestSubject.ifBlank { summary.latestPreview }
    val previewLine = when {
        senderLabel.isNotEmpty() && previewBody.isNotBlank() -> "$senderLabel: $previewBody"
        previewBody.isNotBlank() -> previewBody
        else -> senderLabel
    }
    val hasUnread = summary.unreadCount > 0
    val badgeText = if (hasUnread) "${summary.unreadCount} new" else "${summary.totalCount}"
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.35f

    Box(modifier = modifier.fillMaxWidth()) {
        // Deepest stacked layer peek
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .height(24.dp)
                .clip(RoundedCornerShape(GlassRadius.card))
                .background(
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDark) 0.55f else 0.60f),
                )
                .border(
                    width = 0.75.dp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.10f else 0.08f),
                    shape = RoundedCornerShape(GlassRadius.card),
                ),
        )
        // Middle stacked layer peek
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(bottom = 5.dp)
                .height(26.dp)
                .clip(RoundedCornerShape(GlassRadius.card))
                .background(
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDark) 0.78f else 0.85f),
                )
                .border(
                    width = 0.75.dp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.14f else 0.11f),
                    shape = RoundedCornerShape(GlassRadius.card),
                ),
        )
        // Foreground Promotions summary card
        GlassSurface(
            material = GlassPresets.Card,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            shape = RoundedCornerShape(GlassRadius.card),
            tierOverride = GlassTier.LIGHT,
            backdropSampling = false,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "Open Promotions",
                        onClick = onClick,
                    )
                    .padding(horizontal = GlassSpacing.base, vertical = GlassSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(GlassSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f))
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LocalOffer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "Promotions",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (previewLine.isNotBlank()) {
                        Text(
                            text = previewLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(GlassRadius.pill))
                            .background(
                                if (hasUnread) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant,
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (hasUnread) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberSectionCardColors(): Pair<Color, Color> {
    val preferences = LocalGlassPreferences.current
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.35f
    val baseColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceVariant
    } else {
        MaterialTheme.colorScheme.surface
    }
    val fill = baseColor.copy(alpha = if (preferences.reduceTransparency) 0.98f else 0.94f)
    val border = MaterialTheme.colorScheme.onSurface.copy(
        alpha = if (preferences.reduceTransparency) 0.18f else 0.14f,
    )
    return fill to border
}

@Composable
private fun TimeSectionHeader(
    label: String,
    count: Int,
    modifier: Modifier = Modifier,
) {
    val (fillColor, borderColor) = rememberSectionCardColors()
    val cornerRadius = GlassRadius.card
    val topShape = RoundedCornerShape(topStart = cornerRadius, topEnd = cornerRadius)
    val primaryHighlight = MaterialTheme.colorScheme.primary.copy(alpha = 0.06f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(topShape)
            .background(fillColor)
            .background(
                Brush.verticalGradient(
                    0.0f to primaryHighlight,
                    1.0f to Color.Transparent,
                ),
            )
            .drawWithCache {
                val strokePx = 1.dp.toPx()
                val halfStroke = strokePx / 2f
                val radiusPx = (cornerRadius.toPx() - halfStroke).coerceAtLeast(0f)
                val left = halfStroke
                val top = halfStroke
                val right = size.width - halfStroke
                val bottom = size.height
                val path = Path().apply {
                    moveTo(left, bottom)
                    lineTo(left, top + radiusPx)
                    if (radiusPx > 0f) {
                        arcTo(
                            rect = Rect(left, top, left + 2f * radiusPx, top + 2f * radiusPx),
                            startAngleDegrees = 180f,
                            sweepAngleDegrees = 90f,
                            forceMoveTo = false,
                        )
                    }
                    lineTo(right - radiusPx, top)
                    if (radiusPx > 0f) {
                        arcTo(
                            rect = Rect(right - 2f * radiusPx, top, right, top + 2f * radiusPx),
                            startAngleDegrees = 270f,
                            sweepAngleDegrees = 90f,
                            forceMoveTo = false,
                        )
                    }
                    lineTo(right, bottom)
                }
                onDrawBehind {
                    drawPath(path = path, color = borderColor, style = Stroke(width = strokePx))
                }
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = GlassSpacing.base,
                    end = GlassSpacing.base,
                    top = GlassSpacing.md,
                    bottom = GlassSpacing.xs,
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            )
        }
    }
}

@Composable
private fun TimeSectionRowSlice(
    isLast: Boolean,
    showDivider: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val (fillColor, borderColor) = rememberSectionCardColors()
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.35f
    val cornerRadius = GlassRadius.card
    val shape = if (isLast) {
        RoundedCornerShape(bottomStart = cornerRadius, bottomEnd = cornerRadius)
    } else {
        RectangleShape
    }
    val bottomTint = MaterialTheme.colorScheme.onSurface.copy(
        alpha = if (isDark) 0.08f else 0.025f,
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = if (isLast) GlassSpacing.md else 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(fillColor)
                .then(
                    if (isLast) {
                        Modifier.background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                1.0f to bottomTint,
                            ),
                        )
                    } else {
                        Modifier
                    },
                )
                .drawWithCache {
                    val strokePx = 1.dp.toPx()
                    val halfStroke = strokePx / 2f
                    val left = halfStroke
                    val right = size.width - halfStroke
                    if (isLast) {
                        val radiusPx = (cornerRadius.toPx() - halfStroke).coerceAtLeast(0f)
                        val bottom = size.height - halfStroke
                        val path = Path().apply {
                            moveTo(left, 0f)
                            lineTo(left, bottom - radiusPx)
                            if (radiusPx > 0f) {
                                arcTo(
                                    rect = Rect(left, bottom - 2f * radiusPx, left + 2f * radiusPx, bottom),
                                    startAngleDegrees = 180f,
                                    sweepAngleDegrees = -90f,
                                    forceMoveTo = false,
                                )
                            }
                            lineTo(right - radiusPx, bottom)
                            if (radiusPx > 0f) {
                                arcTo(
                                    rect = Rect(right - 2f * radiusPx, bottom - 2f * radiusPx, right, bottom),
                                    startAngleDegrees = 90f,
                                    sweepAngleDegrees = -90f,
                                    forceMoveTo = false,
                                )
                            }
                            lineTo(right, 0f)
                        }
                        onDrawBehind {
                            drawPath(path = path, color = borderColor, style = Stroke(width = strokePx))
                        }
                    } else {
                        onDrawBehind {
                            drawLine(
                                color = borderColor,
                                start = Offset(left, 0f),
                                end = Offset(left, size.height),
                                strokeWidth = strokePx,
                            )
                            drawLine(
                                color = borderColor,
                                start = Offset(right, 0f),
                                end = Offset(right, size.height),
                                strokeWidth = strokePx,
                            )
                        }
                    }
                },
        ) {
            if (showDivider) {
                HorizontalDivider(
                    modifier = Modifier.padding(
                        start = GlassSpacing.base + 42.dp + GlassSpacing.md,
                        end = GlassSpacing.base,
                    ),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )
            }
            content()
        }
    }
}

@Composable
private fun EmptyMailboxNotice(
    searchExpanded: Boolean,
    searchQuery: String,
    activeFilter: InboxFilter,
    syncState: String,
    isSyncing: Boolean,
    onRefresh: () -> Unit,
    olderFooter: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Outlined.Inbox,
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        )
        Spacer(Modifier.height(GlassSpacing.md))
        Text(
            when {
                searchExpanded && searchQuery.isNotBlank() -> "No matching messages"
                activeFilter == InboxFilter.All -> "Inbox is empty"
                else -> "No matching messages"
            },
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(GlassSpacing.xs))
        Text(
            syncStatus(syncState),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(GlassSpacing.base))
        Button(onClick = onRefresh, enabled = !isSyncing) {
            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(GlassSpacing.xs))
            Text("Sync Mailbox")
        }
        olderFooter()
    }
}

private fun categoryLabel(category: String): String = when (category) {
    MailCategory.PRIMARY -> "Primary"
    MailCategory.SOCIAL -> "Social"
    MailCategory.PROMOTIONS -> "Promotions"
    MailCategory.UPDATES -> "Updates"
    MailCategory.FORUMS -> "Forums"
    else -> category
}

@Composable
private fun OlderMailFooter(
    vm: AppViewModel,
    account: MailAccount,
    state: OlderMailUiState,
    syncing: Boolean,
    showAccount: Boolean,
) {
    if (account.accountId == "debug-fixture") return
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = GlassSpacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (showAccount) Text(account.email, style = MaterialTheme.typography.labelMedium)
        when {
            state.cacheLimitReached -> Text(
                "Cache limit reached. Increase cached messages in Settings to load more.",
                modifier = Modifier.padding(GlassSpacing.md),
                style = MaterialTheme.typography.bodySmall,
            )
            !state.hasMoreOlder && !state.isLoading -> Text(
                "No older mail", modifier = Modifier.padding(GlassSpacing.md),
                style = MaterialTheme.typography.bodySmall,
            )
            else -> Button(
                onClick = { vm.loadOlder(account.accountId) },
                enabled = !state.isLoading && !syncing,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(when {
                    state.isLoading -> "Loading older mail…"
                    state.failed -> "Retry loading older mail"
                    else -> "Load older mail"
                })
            }
        }
    }
}
