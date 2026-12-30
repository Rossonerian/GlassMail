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
import androidx.compose.foundation.layout.PaddingValues
import com.glassmail.designsystem.glass.GlassScaffold
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glassmail.designsystem.GlassRadius
import com.glassmail.designsystem.GlassSpacing
import com.glassmail.designsystem.glass.BackdropSource
import com.glassmail.designsystem.glass.GlassPresets
import com.glassmail.designsystem.glass.GlassQuality
import com.glassmail.designsystem.glass.GlassSurface
import com.glassmail.designsystem.glass.HideNavigationWhileShown
import com.glassmail.designsystem.glass.GlassTier
import com.glassmail.designsystem.glass.resolveGlassQuality
import com.glassmail.domain.mail.MailAccount

private enum class SettingsSheet {
    THEME,
    PALETTE,
    GLASS_QUALITY,
    SHORT_SWIPE_LEFT,
    LONG_SWIPE_LEFT,
    SHORT_SWIPE_RIGHT,
    LONG_SWIPE_RIGHT,
    UNDO_SEND,
    OFFLINE_COUNT,
    ATTACHMENT_LIMIT,
    READ_RETENTION,
}

@Composable
fun SettingsScreen(
    graph: AppGraph,
    vm: AppViewModel,
    account: MailAccount?,
    back: () -> Unit,
    openPalette: () -> Unit,
    openLab: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = back)
    val appearance by vm.appearance.collectAsStateWithLifecycle()
    val cacheSettings by vm.cacheSettings.collectAsStateWithLifecycle()
    val storageQuota by vm.storageQuota.collectAsStateWithLifecycle()
    val credentialUpdateState by vm.credentialUpdateState.collectAsStateWithLifecycle()
    var credentialDialogOpen by remember { mutableStateOf(false) }
    var credentialText by remember { mutableStateOf("") }
    var removeAccountDialogOpen by remember { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf<SettingsSheet?>(null) }
    val selectableGlassQualities = remember {
        GlassQuality.entries.filter { quality -> resolveGlassQuality(quality) == quality }
    }

    Box(modifier = modifier.fillMaxSize()) {
        GlassScaffold(
            active = true,
            overlay = {
                StatusBarFade(Modifier.align(Alignment.TopCenter))
                GlassMailTopCapsule(
                    title = "Settings",
                    subtitle = if (BuildConfig.DEBUG) "Preferences & Diagnostics" else "Preferences",
                    quality = appearance.glassQuality,
                    navigationIcon = {
                        IconButton(onClick = back) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        IconButton(onClick = openPalette) {
                            Icon(Icons.Outlined.MoreHoriz, contentDescription = "Open command palette")
                        }
                    },
                )
            },
        ) {
            val systemBars = WindowInsets.systemBars.asPaddingValues()
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = GlassSpacing.lg),
                contentPadding = PaddingValues(
                    top = systemBars.calculateTopPadding() + 72.dp,
                    bottom = systemBars.calculateBottomPadding() + 120.dp,
                ),
            ) {
                item { SettingsGroupHeading("Accounts") }
                item {
                    SettingsInfoRow(
                        title = account?.email ?: "No account connected",
                        value = account?.let { syncStatus(it.syncState) } ?: "Add an account to synchronize mail",
                    )
                }
                item {
                    SettingsValueRow(
                        title = "Sync now",
                        value = "Synchronize cached mailbox",
                        onClick = { vm.refresh() },
                    )
                }
                if (account != null) {
                    item {
                        val credentialStatusText = when (credentialUpdateState) {
                            CredentialUpdateState.Idle -> "Used to sign in to Gmail"
                            CredentialUpdateState.Checking -> "Checking app password…"
                            CredentialUpdateState.Saved -> "App password saved"
                            CredentialUpdateState.Rejected -> "Rejected; kept previous password"
                            CredentialUpdateState.Offline -> "Offline; could not verify"
                        }
                        SettingsValueRow(
                            title = "Update App Password",
                            value = credentialStatusText,
                            onClick = { credentialDialogOpen = true },
                        )
                    }
                    item {
                        SettingsValueRow(
                            title = "Remove Account",
                            value = "Delete local data for ${account.email}",
                            destructive = true,
                            onClick = { removeAccountDialogOpen = true },
                        )
                    }
                }

                item { SettingsGroupHeading("Appearance") }
                item {
                    SettingsValueRow(
                        title = "Theme",
                        value = prettyChoice(appearance.theme),
                        onClick = { activeSheet = SettingsSheet.THEME },
                    )
                }
                item {
                    SettingsValueRow(
                        title = "Color palette",
                        value = paletteLabel(appearance.palette),
                        onClick = { activeSheet = SettingsSheet.PALETTE },
                    )
                }
                item {
                    SettingsToggleRow(
                        title = "Reduce transparency",
                        checked = appearance.reduceTransparency,
                        onToggle = { vm.updateAppearance { it.copy(reduceTransparency = !it.reduceTransparency) } },
                    )
                }
                item {
                    SettingsToggleRow(
                        title = "Reduce motion",
                        checked = appearance.reduceMotion,
                        onToggle = { vm.updateAppearance { it.copy(reduceMotion = !it.reduceMotion) } },
                    )
                }

                item { SettingsGroupHeading("Inbox") }
                item {
                    SettingsToggleRow(
                        title = "Categories",
                        subtitle = "Show Primary, Social, Promotions, Updates",
                        checked = appearance.showCategoryTabs,
                        onToggle = { vm.updateAppearance { it.copy(showCategoryTabs = !it.showCategoryTabs) } },
                    )
                }
                item {
                    SettingsValueRow(
                        title = "Swipe left",
                        value = prettyChoice(appearance.shortSwipeLeft),
                        onClick = { activeSheet = SettingsSheet.SHORT_SWIPE_LEFT },
                    )
                }
                item {
                    SettingsValueRow(
                        title = "Swipe left farther",
                        value = prettyChoice(appearance.longSwipeLeft),
                        onClick = { activeSheet = SettingsSheet.LONG_SWIPE_LEFT },
                    )
                }
                item {
                    SettingsValueRow(
                        title = "Swipe right",
                        value = prettyChoice(appearance.shortSwipeRight),
                        onClick = { activeSheet = SettingsSheet.SHORT_SWIPE_RIGHT },
                    )
                }
                item {
                    SettingsValueRow(
                        title = "Swipe right farther",
                        value = prettyChoice(appearance.longSwipeRight),
                        onClick = { activeSheet = SettingsSheet.LONG_SWIPE_RIGHT },
                    )
                }
                item {
                    SettingsValueRow(
                        title = "Undo send window",
                        value = "${appearance.sendDelaySeconds} seconds",
                        onClick = { activeSheet = SettingsSheet.UNDO_SEND },
                    )
                }

                item { SettingsGroupHeading("Notifications") }
                item {
                    SettingsToggleRow(
                        title = "Show message previews",
                        checked = appearance.showNotificationPreviews,
                        onToggle = { vm.updateAppearance { it.copy(showNotificationPreviews = !it.showNotificationPreviews) } },
                    )
                }

                item { SettingsGroupHeading("Privacy") }
                item {
                    SettingsToggleRow(
                        title = "Block screenshots",
                        subtitle = "Prevent screenshots and screen recording",
                        checked = appearance.blockScreenshots,
                        onToggle = { vm.updateAppearance { it.copy(blockScreenshots = !it.blockScreenshots) } },
                    )
                }

                item { SettingsGroupHeading("Storage") }
                item {
                    SettingsValueRow(
                        title = "Offline message bodies",
                        value = "${cacheSettings.offlineMessageCount} messages",
                        onClick = { activeSheet = SettingsSheet.OFFLINE_COUNT },
                    )
                }
                item {
                    SettingsValueRow(
                        title = "Attachment cache limit",
                        value = "${cacheSettings.attachmentCacheLimitMb} MB",
                        onClick = { activeSheet = SettingsSheet.ATTACHMENT_LIMIT },
                    )
                }
                item {
                    SettingsValueRow(
                        title = "Read body retention",
                        value = "${cacheSettings.autoEvictReadOlderThanDays} days",
                        onClick = { activeSheet = SettingsSheet.READ_RETENTION },
                    )
                }
                item {
                    SettingsToggleRow(
                        title = "Prefetch unread bodies",
                        checked = cacheSettings.prefetchUnreadBodies,
                        onToggle = { vm.updateCacheSettings { it.copy(prefetchUnreadBodies = !it.prefetchUnreadBodies) } },
                    )
                }
                item {
                    val quotaText = if (storageQuota == null) {
                        "Tap to check quota"
                    } else {
                        val quota = storageQuota!!
                        val fraction = (quota.usedKb.toFloat() / quota.limitKb.coerceAtLeast(1)).coerceIn(0f, 1f)
                        "${formatStorage(quota.usedKb)} of ${formatStorage(quota.limitKb)} (${(fraction * 100).toInt()}%)"
                    }
                    SettingsValueRow(
                        title = "Gmail storage",
                        value = "$quotaText · Shared with Drive and Photos",
                        onClick = vm::refreshStorageQuota,
                    )
                }

                item { SettingsGroupHeading("Advanced") }
                item {
                    SettingsValueRow(
                        title = "Command palette",
                        value = "Quick actions and navigation",
                        onClick = openPalette,
                    )
                }
                item {
                    SettingsValueRow(
                        title = "Glass quality",
                        value = prettyChoice(appearance.glassQuality),
                        onClick = { activeSheet = SettingsSheet.GLASS_QUALITY },
                    )
                }
                if (BuildConfig.DEBUG) {
                    item {
                        SettingsValueRow(
                            title = "Glass Optical Lab",
                            value = "Shader test sandbox",
                            onClick = openLab,
                        )
                    }
                }
            }
        }

        activeSheet?.let { sheet ->
            SettingsSheetOverlay(
                sheet = sheet,
                appearance = appearance,
                cacheSettings = cacheSettings,
                selectableGlassQualities = selectableGlassQualities,
                onDismiss = { activeSheet = null },
                onUpdateAppearance = vm::updateAppearance,
                onUpdateCacheSettings = vm::updateCacheSettings,
            )
        }
    }

    if (credentialDialogOpen && account != null) {
        AlertDialog(
            onDismissRequest = {
                credentialDialogOpen = false
                credentialText = ""
            },
            title = { Text("Update Gmail Credential") },
            text = {
                OutlinedTextField(
                    value = credentialText,
                    onValueChange = { credentialText = it },
                    label = { Text("Google App Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = credentialText.isNotBlank(),
                    onClick = {
                        val chars = credentialText.toCharArray()
                        credentialText = ""
                        credentialDialogOpen = false
                        vm.updateCredential(account.accountId, chars)
                    },
                ) {
                    Text("Store Securely")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        credentialDialogOpen = false
                        credentialText = ""
                    },
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    if (removeAccountDialogOpen && account != null) {
        AlertDialog(
            onDismissRequest = { removeAccountDialogOpen = false },
            title = { Text("Remove Account") },
            text = {
                Text(
                    "Are you sure you want to remove ${account.email}? All locally cached messages, credentials, and offline data will be permanently deleted from this device.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    onClick = {
                        removeAccountDialogOpen = false
                        vm.removeAccount()
                    },
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { removeAccountDialogOpen = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun SettingsGroupHeading(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = GlassSpacing.lg, bottom = GlassSpacing.xs),
    )
}

@Composable
private fun SettingsInfoRow(
    title: String,
    value: String,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(vertical = GlassSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
    }
}

@Composable
private fun SettingsValueRow(
    title: String,
    value: String,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(vertical = GlassSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(role = Role.Switch, onClick = onToggle)
                .semantics { stateDescription = if (checked) "On" else "Off" }
                .padding(vertical = GlassSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(GlassSpacing.md))
            Switch(
                checked = checked,
                onCheckedChange = { onToggle() },
                colors = SwitchDefaults.colors(uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant),
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
    }
}

@Composable
private fun SettingsSheetOverlay(
    sheet: SettingsSheet,
    appearance: AppearanceSettings,
    cacheSettings: com.glassmail.domain.mail.MailCacheSettings,
    selectableGlassQualities: List<GlassQuality>,
    onDismiss: () -> Unit,
    onUpdateAppearance: ((AppearanceSettings) -> AppearanceSettings) -> Unit,
    onUpdateCacheSettings: ((com.glassmail.domain.mail.MailCacheSettings) -> com.glassmail.domain.mail.MailCacheSettings) -> Unit,
) {
    BackHandler(onBack = onDismiss)
    HideNavigationWhileShown()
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
            tierOverride = appearance.glassQuality,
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

                when (sheet) {
                    SettingsSheet.THEME -> {
                        SheetTitle("Theme")
                        ThemeChoice.entries.forEach { choice ->
                            SheetOptionRow(prettyChoice(choice), appearance.theme == choice) {
                                onUpdateAppearance { it.copy(theme = choice) }
                                onDismiss()
                            }
                        }
                    }
                    SettingsSheet.PALETTE -> {
                        SheetTitle("Color palette")
                        PaletteChoice.entries.forEach { choice ->
                            val preset = when (choice) {
                                PaletteChoice.DYNAMIC -> null
                                PaletteChoice.BOTANICAL -> com.glassmail.designsystem.GlassPalettes.Botanical
                                PaletteChoice.MIDNIGHT -> com.glassmail.designsystem.GlassPalettes.Midnight
                                PaletteChoice.WARMPAPER -> com.glassmail.designsystem.GlassPalettes.WarmPaper
                                PaletteChoice.PORCELAIN -> com.glassmail.designsystem.GlassPalettes.PorcelainInk
                            }
                            val swatchA = preset?.interactivePrimaryLight ?: MaterialTheme.colorScheme.primary
                            val swatchB = preset?.canvasDark ?: MaterialTheme.colorScheme.inverseSurface
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(GlassRadius.md))
                                    .background(
                                        if (appearance.palette == choice) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                        else Color.Transparent,
                                    )
                                    .clickable(role = Role.RadioButton) {
                                        onUpdateAppearance { it.copy(palette = choice) }
                                        onDismiss()
                                    }
                                    .padding(horizontal = GlassSpacing.md, vertical = GlassSpacing.sm),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(18.dp).clip(CircleShape).background(swatchA))
                                Spacer(Modifier.width(GlassSpacing.xs))
                                Box(Modifier.size(18.dp).clip(CircleShape).background(swatchB))
                                Spacer(Modifier.width(GlassSpacing.md))
                                Text(
                                    text = paletteLabel(choice),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                if (appearance.palette == choice) {
                                    Icon(Icons.Outlined.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                    SettingsSheet.GLASS_QUALITY -> {
                        SheetTitle("Glass quality")
                        selectableGlassQualities.forEach { choice ->
                            SheetOptionRow(prettyChoice(choice), appearance.glassQuality == choice) {
                                onUpdateAppearance { it.copy(glassQuality = choice) }
                                onDismiss()
                            }
                        }
                        LiveGlassPreviewBox(appearance.glassQuality)
                    }
                    SettingsSheet.SHORT_SWIPE_LEFT -> {
                        SheetTitle("Swipe left")
                        SwipeAction.entries.forEach { action ->
                            SheetOptionRow(prettyChoice(action), appearance.shortSwipeLeft == action) {
                                onUpdateAppearance { it.copy(shortSwipeLeft = action) }
                                onDismiss()
                            }
                        }
                    }
                    SettingsSheet.LONG_SWIPE_LEFT -> {
                        SheetTitle("Swipe left farther")
                        SwipeAction.entries.forEach { action ->
                            SheetOptionRow(prettyChoice(action), appearance.longSwipeLeft == action) {
                                onUpdateAppearance { it.copy(longSwipeLeft = action) }
                                onDismiss()
                            }
                        }
                    }
                    SettingsSheet.SHORT_SWIPE_RIGHT -> {
                        SheetTitle("Swipe right")
                        SwipeAction.entries.forEach { action ->
                            SheetOptionRow(prettyChoice(action), appearance.shortSwipeRight == action) {
                                onUpdateAppearance { it.copy(shortSwipeRight = action) }
                                onDismiss()
                            }
                        }
                    }
                    SettingsSheet.LONG_SWIPE_RIGHT -> {
                        SheetTitle("Swipe right farther")
                        SwipeAction.entries.forEach { action ->
                            SheetOptionRow(prettyChoice(action), appearance.longSwipeRight == action) {
                                onUpdateAppearance { it.copy(longSwipeRight = action) }
                                onDismiss()
                            }
                        }
                    }
                    SettingsSheet.UNDO_SEND -> {
                        SheetTitle("Undo send window")
                        listOf(5, 10, 15, 30).forEach { seconds ->
                            SheetOptionRow("$seconds seconds", appearance.sendDelaySeconds == seconds) {
                                onUpdateAppearance { it.copy(sendDelaySeconds = seconds) }
                                onDismiss()
                            }
                        }
                    }
                    SettingsSheet.OFFLINE_COUNT -> {
                        SheetTitle("Offline message bodies")
                        listOf(50, 100, 200, 500, 1_000, 2_000, 5_000).forEach { count ->
                            SheetOptionRow("$count messages", cacheSettings.offlineMessageCount == count) {
                                onUpdateCacheSettings { it.copy(offlineMessageCount = count) }
                                onDismiss()
                            }
                        }
                    }
                    SettingsSheet.ATTACHMENT_LIMIT -> {
                        SheetTitle("Attachment cache limit")
                        listOf(100, 250, 500, 1_000, 2_000).forEach { limit ->
                            SheetOptionRow("$limit MB", cacheSettings.attachmentCacheLimitMb == limit) {
                                onUpdateCacheSettings { it.copy(attachmentCacheLimitMb = limit) }
                                onDismiss()
                            }
                        }
                    }
                    SettingsSheet.READ_RETENTION -> {
                        SheetTitle("Read body retention")
                        listOf(30, 60, 90).forEach { days ->
                            SheetOptionRow("$days days", cacheSettings.autoEvictReadOlderThanDays == days) {
                                onUpdateCacheSettings { it.copy(autoEvictReadOlderThanDays = days) }
                                onDismiss()
                            }
                        }
                    }
                }
                Spacer(Modifier.height(GlassSpacing.xs))
            }
        }
    }
}

@Composable
private fun SheetTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(horizontal = GlassSpacing.md, vertical = GlassSpacing.xs),
    )
}

@Composable
private fun SheetOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(GlassRadius.md))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                else Color.Transparent,
            )
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics {
                role = Role.RadioButton
                stateDescription = if (selected) "Selected" else "Not selected"
            }
            .padding(horizontal = GlassSpacing.md, vertical = GlassSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun LiveGlassPreviewBox(quality: GlassQuality) {
    val previewLayer = rememberGraphicsLayer()
    var previewOffset by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(100.dp)
            .padding(top = GlassSpacing.xs)
            .clip(RoundedCornerShape(GlassRadius.card))
            .onGloballyPositioned { coords ->
                val b = coords.boundsInWindow()
                previewOffset = Offset(b.left, b.top)
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawWithContent {
                    previewLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(previewLayer)
                }
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(0xFF7FC9C2),
                            Color(0xFF4E93A3),
                            Color(0xFF33647E),
                            Color(0xFF22405C),
                        ),
                    ),
                ),
        )
        val material = when (quality) {
            GlassQuality.FULL, GlassQuality.BALANCED -> GlassPresets.Toolbar.copy(refraction = 0.20f, dispersion = 0.15f)
            GlassQuality.LIGHT -> GlassPresets.Toolbar.copy(refraction = 0f, dispersion = 0f)
            GlassQuality.OFF -> GlassPresets.Toolbar.copy(opacity = 0.75f, refraction = 0f, dispersion = 0f, blur = 0.dp)
        }
        val tier = when (quality) {
            GlassQuality.FULL -> GlassTier.FULL
            GlassQuality.BALANCED -> GlassTier.BALANCED
            GlassQuality.LIGHT -> GlassTier.LIGHT
            GlassQuality.OFF -> GlassTier.OFF
        }
        GlassSurface(
            material = material,
            tierOverride = tier,
            shape = RoundedCornerShape(GlassRadius.card),
            backdropSampling = true,
            backdropSource = BackdropSource(layer = previewLayer, providerOffsetInWindow = previewOffset),
            modifier = Modifier.fillMaxWidth(0.9f),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(GlassSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Glass preview · ${prettyChoice(quality)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

private fun formatStorage(kb: Long): String {
    val gib = kb / (1024.0 * 1024.0)
    return if (gib >= 1.0) "%.1f GB".format(java.util.Locale.US, gib) else "${kb / 1024} MB"
}

private fun paletteLabel(choice: PaletteChoice): String = when (choice) {
    PaletteChoice.PORCELAIN -> "Porcelain & Ink"
    PaletteChoice.BOTANICAL -> "Botanical"
    PaletteChoice.MIDNIGHT -> "Midnight"
    PaletteChoice.WARMPAPER -> "Warm Paper"
    PaletteChoice.DYNAMIC -> "Material You (wallpaper)"
}

private fun prettyChoice(value: Any?): String =
    value.toString().lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
