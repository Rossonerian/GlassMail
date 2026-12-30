@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.glassmail.app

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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glassmail.core.model.MailSyncError
import com.glassmail.designsystem.GlassRadius
import com.glassmail.designsystem.GlassSpacing
import com.glassmail.designsystem.glass.GlassPresets
import com.glassmail.designsystem.glass.GlassQuality
import com.glassmail.designsystem.glass.GlassScaffold
import com.glassmail.designsystem.glass.GlassSurface
import com.glassmail.designsystem.glass.LocalGlassPreferences
import com.glassmail.domain.mail.ARCHIVE_UNDO_MILLIS
import com.glassmail.domain.mail.MailAccount
import com.glassmail.domain.mail.MailCategory
import kotlinx.coroutines.delay

internal val UNDO_BAR_DURATION_MILLIS: Long = 4_000L.coerceAtMost(ARCHIVE_UNDO_MILLIS)

/** A selected row stands for its whole conversation, so bulk actions must cover every message in it. */
internal fun selectedMessageIds(rows: List<com.glassmail.domain.mail.MailListItem>, selected: Set<String>): List<String> =
    selected.flatMap { id ->
        rows.firstOrNull { it.messageId == id }?.threadMessageIds?.ifEmpty { null } ?: listOf(id)
    }.distinct()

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
    listState: LazyListState,
    searchListState: LazyListState,
    searchMode: Boolean = false,
    onBackFromSearch: () -> Unit = {},
    onAddAccount: () -> Unit = {},
    active: Boolean = true,
    showDockPadding: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val state by vm.inboxUiState.collectAsStateWithLifecycle()
    val appearance by vm.appearance.collectAsStateWithLifecycle()
    val searchState by vm.searchUiState.collectAsStateWithLifecycle()
    val accountUnreadCounts by vm.accountUnreadCounts.collectAsStateWithLifecycle()
    val undoableRemoval by vm.undoableRemoval.collectAsStateWithLifecycle()
    val oneShotMessage by vm.oneShotMessage.collectAsStateWithLifecycle()
    val failedMutations by vm.failedMutations.collectAsStateWithLifecycle()
    val refreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    val refreshError by vm.refreshError.collectAsStateWithLifecycle()
    val olderMail by vm.olderMail.collectAsStateWithLifecycle()

    val selectedAccount = state.account ?: account ?: state.accounts.firstOrNull()
    val olderAccounts = if (state.unifiedInbox) state.accounts else listOfNotNull(selectedAccount)
    val isSyncing = refreshing || selectedAccount?.syncState?.equals("SYNCING", ignoreCase = true) == true
    val allMessages = state.messages

    var activeFilter by rememberSaveable { mutableStateOf(InboxFilter.All) }
    var restoredCategory by rememberSaveable { mutableStateOf(state.selectedCategory) }
    var restoredSearchQuery by rememberSaveable { mutableStateOf(searchState.query) }
    var accountSheetOpen by remember { mutableStateOf(false) }
    var filterSheetOpen by remember { mutableStateOf(false) }
    var selectedThreadIds by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var labelDialogOpen by remember { mutableStateOf(false) }
    val searchFocusRequester = remember { FocusRequester() }

    BackHandler(enabled = selectedThreadIds.isNotEmpty()) { selectedThreadIds = emptySet() }
    BackHandler(enabled = searchMode && selectedThreadIds.isEmpty()) { onBackFromSearch() }

    LaunchedEffect(restoredCategory) { vm.selectCategory(restoredCategory) }
    LaunchedEffect(appearance.showCategoryTabs) {
        if (!appearance.showCategoryTabs && restoredCategory != MailCategory.PRIMARY) {
            restoredCategory = MailCategory.PRIMARY
            vm.selectCategory(MailCategory.PRIMARY)
        }
    }
    LaunchedEffect(restoredSearchQuery) { vm.setSearchQuery(restoredSearchQuery) }
    LaunchedEffect(searchMode) {
        if (searchMode) searchFocusRequester.requestFocus()
    }
    LaunchedEffect(undoableRemoval?.actionId) {
        val action = undoableRemoval ?: return@LaunchedEffect
        delay(UNDO_BAR_DURATION_MILLIS)
        vm.dismissUndoRemoval(action.actionId)
    }
    LaunchedEffect(oneShotMessage) {
        if (oneShotMessage == null) return@LaunchedEffect
        delay(UNDO_BAR_DURATION_MILLIS)
        vm.consumeOneShotMessage()
    }

    val filteredMessages = remember(allMessages, activeFilter) {
        when (activeFilter) {
            InboxFilter.All -> allMessages
            InboxFilter.Unread -> allMessages.filter { it.unread }
            InboxFilter.Starred -> allMessages.filter { it.starred }
        }
    }

    val visibleMessages = if (searchMode && searchState.query.isNotBlank()) searchState.messages else filteredMessages
    val activeListState = if (searchMode) searchListState else listState

    LaunchedEffect(searchState.query, searchMode) {
        if (searchMode && searchState.query.isNotBlank()) searchListState.scrollToItem(0)
    }

    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val systemBarsPadding = WindowInsets.systemBars.asPaddingValues()
    val categoryUnreadCount = state.unreadByCategory[restoredCategory] ?: allMessages.count { it.unread }
    val errorBannerText = remember(refreshError, selectedAccount?.syncState) {
        when (val err = refreshError) {
            MailSyncError.Network -> "Offline. Showing saved mail."
            MailSyncError.Authentication -> syncStatus("ERROR_AUTHENTICATION")
            MailSyncError.Protocol -> syncStatus("ERROR_PROTOCOL")
            MailSyncError.MissingCredential -> syncStatus("ERROR_MISSINGCREDENTIAL")
            MailSyncError.Storage -> "Storage full. Free up space and retry."
            MailSyncError.Cancelled -> "Sync cancelled."
            null -> selectedAccount?.syncState?.takeIf { it.startsWith("ERROR_", ignoreCase = true) }?.let(::syncStatus)
        }
    }

    GlassScaffold(
        active = active,
        modifier = modifier.fillMaxSize(),
        overlay = {
            // Short surface-to-transparent fade behind status bar
            StatusBarFade(Modifier.align(Alignment.TopCenter))

            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    selectedThreadIds.isNotEmpty() -> SelectionTopBar(
                        count = selectedThreadIds.size,
                        quality = quality,
                        onClose = { selectedThreadIds = emptySet() },
                        onMarkUnread = {
                            vm.threadMutation(selectedMessageIds(visibleMessages, selectedThreadIds), "read", desiredRead = false)
                            selectedThreadIds = emptySet()
                        },
                        onArchive = {
                            vm.threadMutation(selectedMessageIds(visibleMessages, selectedThreadIds), "archive")
                            selectedThreadIds = emptySet()
                        },
                        onTrash = {
                            vm.threadMutation(selectedMessageIds(visibleMessages, selectedThreadIds), "delete")
                            selectedThreadIds = emptySet()
                        },
                        onStar = {
                            vm.threadMutation(selectedMessageIds(visibleMessages, selectedThreadIds), "star", desiredStarred = true)
                            selectedThreadIds = emptySet()
                        },
                        onLabels = { labelDialogOpen = true },
                    )
                    searchMode -> FloatingSearchHeader(
                        query = restoredSearchQuery,
                        quality = quality,
                        focusRequester = searchFocusRequester,
                        onQueryChange = { query ->
                            restoredSearchQuery = query
                            vm.setSearchQuery(query)
                        },
                        onBack = onBackFromSearch,
                    )
                    else -> FloatingInboxHeader(
                        title = if (state.unifiedInbox) "Both inboxes" else categoryLabel(restoredCategory),
                        unreadCount = categoryUnreadCount,
                        unifiedInbox = state.unifiedInbox,
                        accountInitial = (selectedAccount?.email?.firstOrNull() ?: 'G').uppercase(),
                        filterActive = activeFilter != InboxFilter.All,
                        quality = quality,
                        onAccountClick = { accountSheetOpen = true },
                        onFilterClick = { filterSheetOpen = true },
                    )
                }

                if (errorBannerText != null && !searchMode) {
                    SlimStatusBar(
                        text = errorBannerText,
                        actionLabel = "Retry",
                        isError = false,
                        onAction = vm::refresh,
                    )
                }

                if (failedMutations.isNotEmpty() && !searchMode) {
                    SlimStatusBar(
                        text = "${failedMutations.values.sum()} action(s) couldn't be applied",
                        actionLabel = "Retry",
                        isError = true,
                        onAction = { vm.retryFailedActions(failedMutations.keys.toList()) },
                        onDismiss = { vm.dismissFailedActions(failedMutations.keys.toList()) },
                    )
                }
            }

            // Glass undo bar 56dp above the dock (64dp dock + 10dp bottom margin + 56dp = 130dp above nav bar)
            val activeRemoval = undoableRemoval
            val activeNotice = oneShotMessage
            if (activeRemoval != null || activeNotice != null) {
                val messageText = when {
                    activeRemoval != null -> if (activeRemoval.type == "delete") "Moved to Trash" else "Conversation archived"
                    else -> activeNotice.orEmpty()
                }
                GlassUndoBar(
                    message = messageText,
                    actionLabel = if (activeRemoval != null) "Undo" else null,
                    quality = quality,
                    onAction = {
                        activeRemoval?.let { vm.undoRemoval(it.actionId) }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 130.dp),
                )
            }

            if (filterSheetOpen) {
                FilterSheet(
                    activeFilter = activeFilter,
                    quality = quality,
                    onSelectFilter = { activeFilter = it },
                    onRefresh = vm::refresh,
                    onDismiss = { filterSheetOpen = false },
                )
            }

            if (accountSheetOpen) {
                AccountSheet(
                    accounts = state.accounts,
                    selectedAccount = selectedAccount,
                    unifiedInbox = state.unifiedInbox,
                    unreadByAccount = accountUnreadCounts,
                    quality = quality,
                    onSelectAccount = vm::selectAccount,
                    onSelectUnified = { vm.setUnifiedInbox(true) },
                    onAddAccount = onAddAccount,
                    onDismiss = { accountSheetOpen = false },
                )
            }
        },
    ) {
        val topPadding = statusBarTop + 56.dp + 12.dp +
            (if (errorBannerText != null && !searchMode) 48.dp else 0.dp) +
            (if (failedMutations.isNotEmpty() && !searchMode) 48.dp else 0.dp)
        val bottomPadding = systemBarsPadding.calculateBottomPadding() + if (showDockPadding) 128.dp else 24.dp

        when {
            selectedAccount == null -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(top = topPadding, bottom = bottomPadding)
                        .padding(horizontal = GlassSpacing.xl),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        Icons.Outlined.Inbox,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                    )
                    Spacer(Modifier.height(GlassSpacing.base))
                    Text("No account connected", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(GlassSpacing.base))
                    if (BuildConfig.DEBUG) {
                        Button(onClick = { vm.seed(100) }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Seed 100 debug messages")
                        }
                    } else {
                        Button(onClick = onAddAccount, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Connect Gmail")
                        }
                    }
                }
            }
            searchMode && searchState.isLoading -> {
                InboxSkeletonList(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(top = topPadding),
                )
            }
            !searchMode && isSyncing && visibleMessages.isEmpty() -> {
                InboxSkeletonList(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(top = topPadding),
                )
            }
            else -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface),
                    state = activeListState,
                    contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding),
                ) {
                    if (searchMode) {
                        item(key = "search_local_hint", contentType = "searchHint") {
                            Text(
                                text = "Results come from mail stored on this phone.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    } else if (appearance.showCategoryTabs) {
                        item(key = "category_chips", contentType = "categoryChips") {
                            LazyRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(GlassSpacing.xs),
                            ) {
                                items(MailCategory.all, key = { it }) { category ->
                                    CompactGlassChip(
                                        selected = restoredCategory == category,
                                        onClick = {
                                            restoredCategory = category
                                            vm.selectCategory(category)
                                        },
                                        label = categoryLabel(category),
                                        badgeCount = state.unreadByCategory[category] ?: 0,
                                    )
                                }
                            }
                        }
                    }

                    if (visibleMessages.isEmpty()) {
                        item(key = "empty_state", contentType = "emptyState") {
                            EmptyMailboxNotice(
                                searchMode = searchMode,
                                searchQuery = searchState.query,
                                activeFilter = activeFilter,
                                isSyncing = isSyncing,
                                onRefresh = vm::refresh,
                                onClearFilter = { activeFilter = InboxFilter.All },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 64.dp, horizontal = GlassSpacing.xl),
                            )
                        }
                    } else {
                        itemsIndexed(
                            items = visibleMessages,
                            key = { _, row -> row.messageId },
                            contentType = { _, _ -> "mailItem" },
                        ) { index, row ->
                            MailRow(
                                row = row,
                                open = open,
                                vm = vm,
                                selected = row.messageId in selectedThreadIds,
                                selectionMode = selectedThreadIds.isNotEmpty(),
                                onSelectionChange = { shouldSelect ->
                                    selectedThreadIds = if (shouldSelect) {
                                        selectedThreadIds + row.messageId
                                    } else {
                                        selectedThreadIds - row.messageId
                                    }
                                },
                            )
                            if (index < visibleMessages.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 16.dp + 40.dp + 12.dp, end = 16.dp),
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                )
                            }
                        }
                    }

                    if (!searchMode) {
                        items(
                            items = olderAccounts,
                            key = { "older:${it.accountId}" },
                            contentType = { "olderMail" },
                        ) { target ->
                            OlderMailFooter(
                                vm = vm,
                                account = target,
                                state = olderMail[target.accountId] ?: OlderMailUiState(),
                                syncing = isSyncing,
                                showAccount = state.unifiedInbox,
                            )
                        }
                    }
                }
            }
        }
    }

    if (labelDialogOpen && selectedThreadIds.isNotEmpty()) {
        SelectionLabelDialog(
            onDismiss = { labelDialogOpen = false },
            onApplyLabel = { label ->
                selectedThreadIds.forEach { id -> vm.setLabel(id, label, true) }
                labelDialogOpen = false
                selectedThreadIds = emptySet()
            },
        )
    }
}

@Composable
private fun FloatingInboxHeader(
    title: String,
    unreadCount: Int,
    unifiedInbox: Boolean,
    accountInitial: String,
    filterActive: Boolean,
    quality: GlassQuality,
    onAccountClick: () -> Unit,
    onFilterClick: () -> Unit,
) {
    GlassSurface(
        material = GlassPresets.Toolbar.copy(
            tint = MaterialTheme.colorScheme.surface,
            opacity = 0.68f,
            cornerRadius = 28.dp,
        ),
        tierOverride = quality,
        shape = RoundedCornerShape(28.dp),
        backdropSampling = true,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onAccountClick)
                    .semantics { contentDescription = "Switch account" },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    if (unifiedInbox) {
                        Icon(
                            imageVector = Icons.Outlined.Group,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    } else {
                        Text(
                            text = accountInitial,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$unreadCount unread",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onFilterClick)
                    .semantics {
                        contentDescription = if (filterActive) "Filter mail, active" else "Filter mail"
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.FilterList,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (filterActive) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 10.dp, end = 10.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
    }
}

@Composable
private fun FloatingSearchHeader(
    query: String,
    quality: GlassQuality,
    focusRequester: FocusRequester,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
) {
    GlassSurface(
        material = GlassPresets.Toolbar.copy(
            tint = MaterialTheme.colorScheme.surface,
            opacity = 0.90f,
            cornerRadius = 28.dp,
        ),
        tierOverride = quality,
        shape = RoundedCornerShape(28.dp),
        backdropSampling = true,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back to Inbox",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search mail",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Clear,
                        contentDescription = "Clear search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectionTopBar(
    count: Int,
    quality: GlassQuality,
    onClose: () -> Unit,
    onMarkUnread: () -> Unit,
    onArchive: () -> Unit,
    onTrash: () -> Unit,
    onStar: () -> Unit,
    onLabels: () -> Unit,
) {
    var moreExpanded by remember { mutableStateOf(false) }
    GlassSurface(
        material = GlassPresets.Toolbar.copy(
            tint = MaterialTheme.colorScheme.surface,
            opacity = 0.90f,
            cornerRadius = 28.dp,
        ),
        tierOverride = quality,
        shape = RoundedCornerShape(28.dp),
        backdropSampling = true,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Close, contentDescription = "Close selection")
            }
            Text(
                text = "$count selected",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = onMarkUnread, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.MarkEmailUnread, contentDescription = "Mark unread")
            }
            IconButton(onClick = onArchive, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Archive, contentDescription = "Archive")
            }
            IconButton(onClick = onTrash, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Trash")
            }
            Box {
                IconButton(onClick = { moreExpanded = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "More actions")
                }
                DropdownMenu(
                    expanded = moreExpanded,
                    onDismissRequest = { moreExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Star") },
                        onClick = {
                            moreExpanded = false
                            onStar()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Labels") },
                        onClick = {
                            moreExpanded = false
                            onLabels()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SlimStatusBar(
    text: String,
    actionLabel: String,
    isError: Boolean,
    onAction: () -> Unit,
    onDismiss: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(GlassRadius.md))
            .background(
                if (isError) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.90f),
            )
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(actionLabel)
        }
        if (onDismiss != null) {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Dismiss")
            }
        }
    }
}

@Composable
private fun GlassUndoBar(
    message: String,
    actionLabel: String?,
    quality: GlassQuality,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    GlassSurface(
        material = GlassPresets.BottomBar.copy(
            tint = MaterialTheme.colorScheme.surface,
            opacity = 0.92f,
            cornerRadius = 20.dp,
        ),
        tierOverride = quality,
        shape = RoundedCornerShape(20.dp),
        backdropSampling = true,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .semantics {
                liveRegion = LiveRegionMode.Polite
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (actionLabel != null) {
                TextButton(
                    onClick = onAction,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
private fun SelectionLabelDialog(
    onDismiss: () -> Unit,
    onApplyLabel: (String) -> Unit,
) {
    var labelText by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add label") },
        text = {
            OutlinedTextField(
                value = labelText,
                onValueChange = { labelText = it },
                label = { Text("Label name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = labelText.isNotBlank(),
                onClick = { onApplyLabel(labelText.trim()) },
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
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
            .clickable(role = Role.Tab, onClick = onClick)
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
private fun EmptyMailboxNotice(
    searchMode: Boolean,
    searchQuery: String,
    activeFilter: InboxFilter,
    isSyncing: Boolean,
    onRefresh: () -> Unit,
    onClearFilter: () -> Unit,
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
        val title = when {
            searchMode && searchQuery.isNotBlank() -> "No matching messages"
            searchMode -> "Search mail"
            activeFilter == InboxFilter.Unread -> "No unread mail"
            activeFilter == InboxFilter.Starred -> "No starred mail"
            else -> "Nothing here"
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(GlassSpacing.base))
        if (!searchMode) {
            if (activeFilter != InboxFilter.All) {
                Button(onClick = onClearFilter, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Show all mail")
                }
            } else {
                Button(
                    onClick = onRefresh,
                    enabled = !isSyncing,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(GlassSpacing.xs))
                    Text("Check for new mail")
                }
            }
        }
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
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = GlassSpacing.xs),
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
                "No older mail",
                modifier = Modifier.padding(GlassSpacing.md),
                style = MaterialTheme.typography.bodySmall,
            )
            else -> Button(
                onClick = { vm.loadOlder(account.accountId) },
                enabled = !state.isLoading && !syncing,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    when {
                        state.isLoading -> "Loading older mail…"
                        state.failed -> "Retry loading older mail"
                        else -> "Load older mail"
                    },
                )
            }
        }
    }
}

@Composable
private fun InboxSkeletonList(modifier: Modifier = Modifier) {
    val reduceMotion = LocalGlassPreferences.current.reduceMotion
    val transition = rememberInfiniteTransition(label = "skeleton")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.8f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skeletonPulse",
    )
    val alpha = if (reduceMotion) 0.5f else pulse
    Column(modifier = modifier) {
        repeat(8) { index ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 74.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f * alpha)),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(0.45f)
                                .height(14.dp)
                                .clip(RoundedCornerShape(GlassRadius.xs))
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f * alpha)),
                        )
                        Box(
                            Modifier
                                .width(36.dp)
                                .height(11.dp)
                                .clip(RoundedCornerShape(GlassRadius.xs))
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f * alpha)),
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxWidth(0.72f)
                            .height(13.dp)
                            .clip(RoundedCornerShape(GlassRadius.xs))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f * alpha)),
                    )
                    Box(
                        Modifier
                            .fillMaxWidth(0.88f)
                            .height(12.dp)
                            .clip(RoundedCornerShape(GlassRadius.xs))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f * alpha)),
                    )
                }
            }
            if (index < 7) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = 16.dp + 40.dp + 12.dp, end = 16.dp),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                )
            }
        }
    }
}
