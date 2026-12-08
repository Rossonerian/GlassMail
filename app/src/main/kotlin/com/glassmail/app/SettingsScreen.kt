@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.glassmail.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glassmail.designsystem.GlassRadius
import com.glassmail.designsystem.LocalGlassPalette
import com.glassmail.designsystem.GlassSpacing
import com.glassmail.designsystem.glass.BackdropSource
import com.glassmail.designsystem.glass.GlassPresets
import com.glassmail.designsystem.glass.GlassQuality
import com.glassmail.designsystem.glass.GlassSurface
import com.glassmail.designsystem.glass.GlassTier
import com.glassmail.designsystem.glass.resolveGlassQuality
import com.glassmail.domain.mail.MailAccount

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
    var credentialDialogOpen by remember { mutableStateOf(false) }
    var credentialText by remember { mutableStateOf("") }
    var removeAccountDialogOpen by remember { mutableStateOf(false) }
    val selectableGlassQualities = remember {
        GlassQuality.entries.filter { quality -> resolveGlassQuality(quality) == quality }
    }

    Scaffold(
        topBar = {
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
        modifier = modifier.fillMaxSize(),
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = GlassSpacing.lg),
            contentPadding = PaddingValues(bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(GlassSpacing.md),
        ) {
            // Section 1: Account
            item {
                Text("Account", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            item {
                SettingsSurfaceCard {
                    Text(
                        account?.email ?: "No account connected",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        account?.let { syncStatus(it.syncState) } ?: "Add an account to synchronize mail",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            item {
                SettingsActionRow("Sync now", "Synchronize cached mailbox now") { vm.refresh() }
            }
            if (account != null) {
                item {
                    SettingsActionRow("Update App Password", "Replace the Android Keystore credential") {
                        credentialDialogOpen = true
                    }
                }
                item {
                    SettingsActionRow("Remove Account", "Delete local mailbox metadata and credential", destructive = true) {
                        removeAccountDialogOpen = true
                    }
                }
            }

            item {
                Spacer(Modifier.height(GlassSpacing.xs))
                Text("Cache & storage", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(GlassSpacing.md)) {
                    ChoiceSection("Offline message bodies", listOf(50, 100, 200, 500, 1_000, 2_000, 5_000), cacheSettings.offlineMessageCount) { count ->
                        vm.updateCacheSettings { it.copy(offlineMessageCount = count) }
                    }
                    ChoiceSection("Attachment cache limit", listOf(100, 250, 500, 1_000, 2_000), cacheSettings.attachmentCacheLimitMb) { limit ->
                        vm.updateCacheSettings { it.copy(attachmentCacheLimitMb = limit) }
                    }
                    ChoiceSection("Read body retention", listOf(30, 60, 90), cacheSettings.autoEvictReadOlderThanDays) { days ->
                        vm.updateCacheSettings { it.copy(autoEvictReadOlderThanDays = days) }
                    }
                    PreferenceRow("Prefetch unread bodies", cacheSettings.prefetchUnreadBodies) {
                        vm.updateCacheSettings { it.copy(prefetchUnreadBodies = !it.prefetchUnreadBodies) }
                    }
                }
            }
            item {
                SettingsSurfaceCard(spacing = GlassSpacing.xs) {
                    Text("Gmail storage", style = MaterialTheme.typography.titleSmall)
                    if (storageQuota == null) {
                        Text("Quota not available yet", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        val quota = storageQuota!!
                        val fraction = (quota.usedKb.toFloat() / quota.limitKb.coerceAtLeast(1)).coerceIn(0f, 1f)
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                        Text("${formatStorage(quota.usedKb)} of ${formatStorage(quota.limitKb)} (${(fraction * 100).toInt()}%)", style = MaterialTheme.typography.bodySmall)
                        Text("Gmail storage is shared with Drive and Photos.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = vm::refreshStorageQuota) { Text("Refresh quota") }
                }
            }

            // Section 2: Look and Feel
            item {
                Spacer(Modifier.height(GlassSpacing.xs))
                Text("Look and feel", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            item {
                ChoiceSection("Theme Mode", ThemeChoice.entries, appearance.theme) { choice ->
                    vm.updateAppearance { it.copy(theme = choice) }
                }
            }
            item {
                PaletteSection(appearance.palette) { choice ->
                    vm.updateAppearance { it.copy(palette = choice) }
                }
            }
            item {
                ChoiceSection("Glass Quality Tier", selectableGlassQualities, appearance.glassQuality) { choice ->
                    vm.updateAppearance { it.copy(glassQuality = choice) }
                }
            }
            item {
                Text("Live Glass Preview", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(GlassSpacing.xxs))
                val previewLayer = rememberGraphicsLayer()
                var previewOffset by remember { mutableStateOf(Offset.Zero) }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                        .clip(RoundedCornerShape(GlassRadius.card))
                        .onGloballyPositioned { coords ->
                            val b = coords.boundsInWindow()
                            previewOffset = Offset(b.left, b.top)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    // Vibrant rich pattern backdrop
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .drawWithContent {
                                previewLayer.record {
                                    this@drawWithContent.drawContent()
                                }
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
                    ) {
                        Box(
                            Modifier
                                .size(80.dp)
                                .align(Alignment.TopStart)
                                .offset((-20).dp, (-20).dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.35f)),
                        )
                        Box(
                            Modifier
                                .size(100.dp)
                                .align(Alignment.BottomEnd)
                                .offset(20.dp, 20.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.25f)),
                        )
                        Text(
                            if (BuildConfig.DEBUG) "OPTICAL GLASS TEST" else "GLASS PREVIEW",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.5f),
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }

                    // Floating Glass Surface sampling the backdrop
                    val material = when (appearance.glassQuality) {
                        GlassQuality.FULL, GlassQuality.BALANCED -> GlassPresets.Toolbar.copy(refraction = 0.20f, dispersion = 0.15f)
                        GlassQuality.LIGHT -> GlassPresets.Toolbar.copy(refraction = 0f, dispersion = 0f)
                        GlassQuality.OFF -> GlassPresets.Toolbar.copy(opacity = 0.75f, refraction = 0f, dispersion = 0f, blur = 0.dp)
                    }
                    val tier = when (appearance.glassQuality) {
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
                        modifier = Modifier
                            .fillMaxWidth(0.92f)
                            .padding(GlassSpacing.xs),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(GlassSpacing.base),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text("Realtime Lens Surface", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Quality: ${prettyChoice(appearance.glassQuality)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // Section 3: Comfort
            item {
                Spacer(Modifier.height(GlassSpacing.xs))
                Text("Comfort", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(GlassRadius.card))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))
                        .padding(GlassSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(GlassSpacing.xs),
                ) {
                    PreferenceRow(
                        title = "Reduce Transparency",
                        selected = appearance.reduceTransparency,
                        onClick = { vm.updateAppearance { it.copy(reduceTransparency = !it.reduceTransparency) } },
                    )
                    PreferenceRow(
                        title = "Reduce Motion",
                        selected = appearance.reduceMotion,
                        onClick = { vm.updateAppearance { it.copy(reduceMotion = !it.reduceMotion) } },
                    )
                }
            }

            item {
                Spacer(Modifier.height(GlassSpacing.xs))
                Text("Send safety", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            item {
                ChoiceSection("Undo send window", listOf(5, 10, 15, 30), appearance.sendDelaySeconds) { seconds ->
                    vm.updateAppearance { it.copy(sendDelaySeconds = seconds) }
                }
            }

            item {
                Spacer(Modifier.height(GlassSpacing.xs))
                Text("Swipe actions", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(GlassSpacing.md)) {
                    Text("Short swipes are under 144 dp; longer swipes use the extended action.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ChoiceSection("Swipe left", SwipeAction.entries, appearance.shortSwipeLeft) { action ->
                        vm.updateAppearance { it.copy(shortSwipeLeft = action) }
                    }
                    ChoiceSection("Swipe left farther", SwipeAction.entries, appearance.longSwipeLeft) { action ->
                        vm.updateAppearance { it.copy(longSwipeLeft = action) }
                    }
                    ChoiceSection("Swipe right", SwipeAction.entries, appearance.shortSwipeRight) { action ->
                        vm.updateAppearance { it.copy(shortSwipeRight = action) }
                    }
                    ChoiceSection("Swipe right farther", SwipeAction.entries, appearance.longSwipeRight) { action ->
                        vm.updateAppearance { it.copy(longSwipeRight = action) }
                    }
                }
            }

            // Section 4: Notifications
            item {
                Spacer(Modifier.height(GlassSpacing.xs))
                Text("Notifications", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            item {
                PreferenceRow(
                    title = "Show Message Previews",
                    selected = appearance.showNotificationPreviews,
                    onClick = { vm.updateAppearance { it.copy(showNotificationPreviews = !it.showNotificationPreviews) } },
                )
            }

            // Section 5: Advanced
            if (BuildConfig.DEBUG) {
                item {
                    Spacer(Modifier.height(GlassSpacing.xs))
                    Text("Advanced", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(GlassRadius.card))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
                            .clickable(onClick = openLab)
                            .padding(GlassSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Outlined.Science,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(GlassSpacing.md))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Glass Optical Lab",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                "Interactive AGSL shader test sandbox & frame diagnostics",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                            )
                        }
                        Icon(
                            Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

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
private fun SettingsSurfaceCard(
    spacing: androidx.compose.ui.unit.Dp = GlassSpacing.xxs,
    content: @Composable ColumnScope.() -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val fill = if (isDark) LocalGlassPalette.current.glassSurfaceFillDark else LocalGlassPalette.current.glassSurfaceFillLight
    GlassSurface(
        material = GlassPresets.Card.copy(
            tint = fill,
            opacity = 0.78f,
            rimLight = 0.36f,
            specularIntensity = 0.42f,
        ),
        shape = RoundedCornerShape(GlassRadius.card),
        backdropSampling = false,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(GlassSpacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
    }
}

private fun formatStorage(kb: Long): String {
    val gib = kb / (1024.0 * 1024.0)
    return if (gib >= 1.0) "%.1f GB".format(java.util.Locale.US, gib) else "${kb / 1024} MB"
}

@Composable
fun <T> ChoiceSection(
    title: String,
    choices: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(GlassSpacing.xs)) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        val rows = if (choices.size > 3) choices.chunked(2) else listOf(choices)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(GlassRadius.md))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f))
                .padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            rows.forEach { row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { choice ->
                        val isSelected = choice == selected
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .clickable { onSelect(choice) }
                                .semantics {
                                    role = Role.RadioButton
                                    stateDescription = if (isSelected) "Selected" else "Not selected"
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = prettyChoice(choice),
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PreferenceRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(GlassRadius.sm))
            .background(if (selected) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f) else Color.Transparent)
            .clickable(onClick = onClick)
            .semantics { stateDescription = if (selected) "Selected" else "Not selected" }
            .padding(horizontal = GlassSpacing.md, vertical = GlassSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.weight(1f))
        Switch(checked = selected, onCheckedChange = { onClick() })
    }
}

@Composable
fun SettingsActionRow(
    title: String,
    description: String,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(onClick = onClick)
                .padding(horizontal = GlassSpacing.xs, vertical = GlassSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
    }
}

private fun prettyChoice(value: Any?): String =
    value.toString().lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

@Composable
private fun PaletteSection(selected: PaletteChoice, onChoice: (PaletteChoice) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(GlassSpacing.xxs)) {
        Text("Color Palette", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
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
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onChoice(choice) }.padding(horizontal = GlassSpacing.sm, vertical = GlassSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(20.dp).clip(CircleShape).background(swatchA))
                Spacer(Modifier.width(GlassSpacing.xs))
                Box(Modifier.size(20.dp).clip(CircleShape).background(swatchB))
                Spacer(Modifier.width(GlassSpacing.md))
                Text(
                    when (choice) {
                        PaletteChoice.PORCELAIN -> "Porcelain & Ink"
                        PaletteChoice.BOTANICAL -> "Botanical"
                        PaletteChoice.MIDNIGHT -> "Midnight"
                        PaletteChoice.WARMPAPER -> "Warm Paper"
                        PaletteChoice.DYNAMIC -> "Material You (wallpaper)"
                    },
                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (selected == choice) Icon(Icons.Outlined.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
