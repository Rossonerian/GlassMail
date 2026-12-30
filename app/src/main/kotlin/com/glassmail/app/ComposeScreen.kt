@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.glassmail.app

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.glassmail.designsystem.GlassRadius
import com.glassmail.designsystem.GlassSpacing
import com.glassmail.designsystem.LocalGlassPalette
import com.glassmail.designsystem.glass.GlassPresets
import com.glassmail.designsystem.glass.GlassQuality
import com.glassmail.designsystem.glass.GlassScaffold
import com.glassmail.designsystem.glass.GlassSurface
import com.glassmail.designsystem.glass.glassPress
import com.glassmail.domain.mail.DraftAttachment
import com.glassmail.domain.mail.DraftRepository
import com.glassmail.domain.mail.DraftStatus
import com.glassmail.domain.mail.MailAccount
import com.glassmail.domain.mail.MailDraft
import com.glassmail.domain.mail.isBlankContent
import com.glassmail.domain.mail.normalizeAddresses
import com.glassmail.domain.mail.validateAddresses
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ComposeSendButtonState(
    val label: String,
    val enabled: Boolean,
)

fun composeTitle(draft: MailDraft): String = when {
    draft.inReplyTo != null -> "Reply"
    draft.subject.trimStart().startsWith("Fwd:", ignoreCase = true) -> "Forward"
    else -> "New message"
}

fun composeStatusLine(status: DraftStatus, undoCountdownSeconds: Int): String = when (status) {
    DraftStatus.DRAFT -> "Draft saved"
    DraftStatus.QUEUED -> if (undoCountdownSeconds > 0) "Sending in $undoCountdownSeconds seconds" else "Sending"
    DraftStatus.SENDING -> "Sending"
    DraftStatus.SENT -> "Sent"
    DraftStatus.FAILED, DraftStatus.UNCERTAIN -> "Not sent"
}

fun composeSendButtonState(status: DraftStatus, undoCountdownSeconds: Int): ComposeSendButtonState = when (status) {
    DraftStatus.DRAFT -> ComposeSendButtonState("Send", enabled = true)
    DraftStatus.QUEUED -> if (undoCountdownSeconds > 0) {
        ComposeSendButtonState("Undo send", enabled = true)
    } else {
        ComposeSendButtonState("Sending", enabled = false)
    }
    DraftStatus.SENDING -> ComposeSendButtonState("Sending", enabled = false)
    DraftStatus.SENT -> ComposeSendButtonState("Sent", enabled = false)
    DraftStatus.FAILED -> ComposeSendButtonState("Send again", enabled = true)
    DraftStatus.UNCERTAIN -> ComposeSendButtonState("Send again", enabled = true)
}

fun invalidAddressReason(address: String): String? {
    val trimmed = address.trim()
    if (trimmed.isEmpty()) return null
    return when {
        '@' !in trimmed -> "Not an email address: $trimmed"
        trimmed.any { it.isWhitespace() || it == '\r' || it == '\n' } -> "Remove spaces from $trimmed"
        trimmed.length > 254 -> "Address is too long: $trimmed"
        trimmed.count { it == '@' } != 1 -> "Enter a valid email with one @: $trimmed"
        trimmed.substringBefore('@').isBlank() -> "Missing name before @: $trimmed"
        !trimmed.substringAfter('@').contains('.') -> "Missing domain after @: $trimmed"
        else -> null
    }
}

fun invalidAddressesReason(addresses: List<String>, pendingInput: String = ""): String? {
    for (address in addresses) {
        invalidAddressReason(address)?.let { return it }
    }
    if (pendingInput.isNotBlank()) {
        invalidAddressReason(pendingInput)?.let { return it }
    }
    return null
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
fun ComposeRoute(
    graph: AppGraph,
    account: MailAccount?,
    quality: GlassQuality,
    draftId: String?,
    back: () -> Unit,
) {
    BackHandler(onBack = back)
    if (account == null) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(Modifier.fillMaxSize().padding(24.dp)) {
                Text(
                    "No account is available for composing mail.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        return
    }
    val vm: ComposeViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
        key = draftId ?: "new",
        factory = ComposeViewModel.factory(graph.draftRepository, account, draftId, graph.context, graph.contentResolver, graph.appearancePreferences.read().sendDelaySeconds),
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val sendFill = if (isDarkTheme) LocalGlassPalette.current.interactivePrimaryDark else LocalGlassPalette.current.interactivePrimaryLight
    val sendContent = if (isDarkTheme) LocalGlassPalette.current.onInteractivePrimaryDark else LocalGlassPalette.current.onInteractivePrimaryLight
    val draft = state.draft
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val attachments = uris.mapNotNull { uri ->
            runCatching {
                graph.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val name = graph.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) to if (cursor.isNull(1)) -1L else cursor.getLong(1) else null
            } ?: ((uri.lastPathSegment ?: "attachment") to -1L)
            DraftAttachment(uri.toString(), name.first, graph.contentResolver.getType(uri) ?: "application/octet-stream", name.second)
        }
        vm.addAttachments(attachments)
    }
    var showCcBcc by rememberSaveable { mutableStateOf(state.rawCc.isNotBlank() || state.rawBcc.isNotBlank()) }
    LaunchedEffect(state.rawCc, state.rawBcc) {
        if (state.rawCc.isNotBlank() || state.rawBcc.isNotBlank()) showCcBcc = true
    }

    val toChips = remember(state.rawTo) { normalizeAddresses(state.rawTo) }
    val ccChips = remember(state.rawCc) { normalizeAddresses(state.rawCc) }
    val bccChips = remember(state.rawBcc) { normalizeAddresses(state.rawBcc) }
    var toInput by rememberSaveable { mutableStateOf("") }
    var ccInput by rememberSaveable { mutableStateOf("") }
    var bccInput by rememberSaveable { mutableStateOf("") }

    var showDiscardConfirm by remember { mutableStateOf(false) }
    var showUncertainConfirm by remember { mutableStateOf(false) }

    val toFocusRequester = remember { FocusRequester() }
    val ccFocusRequester = remember { FocusRequester() }
    val bccFocusRequester = remember { FocusRequester() }
    val subjectFocusRequester = remember { FocusRequester() }
    val bodyFocusRequester = remember { FocusRequester() }

    var initialFocusApplied by remember(draft.draftId) { mutableStateOf(false) }
    LaunchedEffect(draftId, draft.updatedAtEpochMillis, draft.inReplyTo) {
        if (!initialFocusApplied && (draftId == null || draft.updatedAtEpochMillis > 0L || draft.inReplyTo != null)) {
            initialFocusApplied = true
            if (draft.inReplyTo != null) {
                bodyFocusRequester.requestFocus()
            } else {
                toFocusRequester.requestFocus()
            }
        }
    }

    fun commitPendingRecipients() {
        if (toInput.isNotBlank()) {
            vm.updateTo((toChips + normalizeAddresses(toInput)).distinctBy(String::lowercase).joinToString(", "))
            toInput = ""
        }
        if (ccInput.isNotBlank()) {
            vm.updateCc((ccChips + normalizeAddresses(ccInput)).distinctBy(String::lowercase).joinToString(", "))
            ccInput = ""
        }
        if (bccInput.isNotBlank()) {
            vm.updateBcc((bccChips + normalizeAddresses(bccInput)).distinctBy(String::lowercase).joinToString(", "))
            bccInput = ""
        }
    }

    // Registered after the route-level handler, so an address still being typed is kept on system Back.
    BackHandler {
        commitPendingRecipients()
        vm.flushPendingSave()
        back()
    }

    val editable = state.status != DraftStatus.SENDING && state.status != DraftStatus.SENT
    val closeInteraction = remember { MutableInteractionSource() }
    val ccBccInteraction = remember { MutableInteractionSource() }
    val attachInteraction = remember { MutableInteractionSource() }
    val discardInteraction = remember { MutableInteractionSource() }
    val sendInteraction = remember { MutableInteractionSource() }

    GlassScaffold(
        active = true,
        overlay = {
            StatusBarFade(Modifier.align(Alignment.TopCenter))
            GlassMailTopCapsule(
                title = composeTitle(draft),
                subtitle = composeStatusLine(state.status, state.undoCountdownSeconds)
                    .takeUnless { state.status == DraftStatus.DRAFT && draft.isBlankContent() },
                quality = quality,
                modifier = Modifier.align(Alignment.TopCenter),
                navigationIcon = {
                    IconButton(
                        onClick = {
                            commitPendingRecipients()
                            vm.flushPendingSave()
                            back()
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .glassPress(closeInteraction),
                        interactionSource = closeInteraction,
                    ) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close")
                    }
                },
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = GlassSpacing.md, vertical = GlassSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(GlassSpacing.xs),
            ) {
                val bannerMessage = when {
                    state.status == DraftStatus.UNCERTAIN -> "Check Sent before sending again"
                    state.status == DraftStatus.FAILED -> state.error ?: "Could not send this message."
                    state.error != null -> state.error
                    else -> null
                }
                bannerMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = GlassSpacing.sm),
                    )
                }

                val sendButtonState = composeSendButtonState(state.status, state.undoCountdownSeconds)
                GlassSurface(
                    material = GlassPresets.ComposeChrome,
                    tierOverride = quality,
                    shape = RoundedCornerShape(GlassRadius.card),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(horizontal = GlassSpacing.sm, vertical = GlassSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { picker.launch(arrayOf("*/*")) },
                            enabled = editable && state.status != DraftStatus.QUEUED,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .glassPress(attachInteraction),
                            interactionSource = attachInteraction,
                        ) {
                            Icon(
                                Icons.Outlined.AttachFile,
                                contentDescription = "Attach",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        TextButton(
                            onClick = {
                                val hasContent = !draft.isBlankContent() ||
                                    toInput.isNotBlank() ||
                                    ccInput.isNotBlank() ||
                                    bccInput.isNotBlank()
                                if (hasContent) {
                                    showDiscardConfirm = true
                                } else {
                                    vm.discard()
                                    back()
                                }
                            },
                            enabled = editable,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .glassPress(discardInteraction),
                            interactionSource = discardInteraction,
                        ) {
                            Text("Discard", style = MaterialTheme.typography.labelLarge)
                        }

                        Spacer(Modifier.weight(1f))

                        Button(
                            enabled = sendButtonState.enabled,
                            onClick = {
                                if (state.status == DraftStatus.QUEUED) {
                                    vm.cancelQueuedSend()
                                } else {
                                    if (state.status == DraftStatus.UNCERTAIN) {
                                        // Committing an address resets the status, so wait for the confirmation.
                                        showUncertainConfirm = true
                                    } else {
                                        commitPendingRecipients()
                                        val allRecipients = toChips + normalizeAddresses(toInput) +
                                            ccChips + normalizeAddresses(ccInput) +
                                            bccChips + normalizeAddresses(bccInput)
                                        if (validateAddresses(allRecipients)) {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }
                                        vm.send()
                                    }
                                }
                            },
                            modifier = Modifier
                                .defaultMinSize(minWidth = 132.dp, minHeight = 48.dp)
                                .glassPress(sendInteraction),
                            interactionSource = sendInteraction,
                            shape = RoundedCornerShape(GlassRadius.innerLens),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = sendFill,
                                contentColor = sendContent,
                            ),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = sendButtonState.label,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        },
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(top = 72.dp, bottom = 92.dp)
                    .padding(horizontal = 20.dp),
            ) {
                RecipientChipsRow(
                    label = "To",
                    chips = toChips,
                    input = toInput,
                    onInputChange = { toInput = it },
                    onChipsChange = { vm.updateTo(it.joinToString(", ")) },
                    placeholder = "Recipients",
                    focusRequester = toFocusRequester,
                    onNext = { subjectFocusRequester.requestFocus() },
                    invalidReason = invalidAddressesReason(toChips),
                    trailingAction = if (!showCcBcc) {
                        {
                            TextButton(
                                onClick = { showCcBcc = true },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .glassPress(ccBccInteraction),
                                interactionSource = ccBccInteraction,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    "Cc Bcc",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    } else null,
                )

                if (showCcBcc) {
                    RecipientChipsRow(
                        label = "Cc",
                        chips = ccChips,
                        input = ccInput,
                        onInputChange = { ccInput = it },
                        onChipsChange = { vm.updateCc(it.joinToString(", ")) },
                        placeholder = "Optional",
                        focusRequester = ccFocusRequester,
                        onNext = { bccFocusRequester.requestFocus() },
                        invalidReason = invalidAddressesReason(ccChips),
                    )
                    RecipientChipsRow(
                        label = "Bcc",
                        chips = bccChips,
                        input = bccInput,
                        onInputChange = { bccInput = it },
                        onChipsChange = { vm.updateBcc(it.joinToString(", ")) },
                        placeholder = "Optional",
                        focusRequester = bccFocusRequester,
                        onNext = { subjectFocusRequester.requestFocus() },
                        invalidReason = invalidAddressesReason(bccChips),
                    )
                }

                ComposeLine(
                    label = "Subject",
                    value = draft.subject,
                    onValueChange = vm::updateSubject,
                    hint = "Subject",
                    focusRequester = subjectFocusRequester,
                    onNext = { bodyFocusRequester.requestFocus() },
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 14.dp, bottom = 8.dp),
                ) {
                    BasicTextField(
                        value = draft.body,
                        onValueChange = vm::updateBody,
                        modifier = Modifier
                            .fillMaxSize()
                            .heightIn(min = 180.dp)
                            .focusRequester(bodyFocusRequester)
                            .semantics { contentDescription = "Message body" },
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        decorationBox = { inner ->
                            if (draft.body.isBlank()) {
                                Text(
                                    "Write your message…",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                )
                            }
                            inner()
                        },
                    )
                }

                if (draft.attachments.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 160.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        draft.attachments.forEach { attachment ->
                            val removeInteraction = remember(attachment.uri) { MutableInteractionSource() }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    when {
                                        attachment.mimeType.startsWith("image/") -> Icons.Outlined.Image
                                        attachment.mimeType.startsWith("video/") -> Icons.Outlined.VideoFile
                                        attachment.mimeType.startsWith("audio/") -> Icons.Outlined.AudioFile
                                        attachment.mimeType == "application/pdf" -> Icons.Outlined.PictureAsPdf
                                        else -> Icons.Outlined.InsertDriveFile
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                    Text(
                                        attachment.fileName,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        if (attachment.sizeBytes >= 0) {
                                            android.text.format.Formatter.formatFileSize(context, attachment.sizeBytes)
                                        } else {
                                            "Size unknown"
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(
                                    onClick = { vm.removeAttachment(attachment.uri) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .glassPress(removeInteraction),
                                    interactionSource = removeInteraction,
                                ) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Remove ${attachment.fileName}")
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        }
                    }
                }
            }
        }
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text("Discard draft?") },
            text = { Text("This draft will be deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    showDiscardConfirm = false
                    vm.discard()
                    back()
                }) {
                    Text("Discard")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) {
                    Text("Keep editing")
                }
            },
        )
    }

    if (showUncertainConfirm) {
        AlertDialog(
            onDismissRequest = { showUncertainConfirm = false },
            title = { Text("Send again?") },
            text = { Text("Check Sent before sending again. Sending again may deliver a duplicate.") },
            confirmButton = {
                TextButton(onClick = {
                    showUncertainConfirm = false
                    commitPendingRecipients()
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    vm.send()
                }) {
                    Text("Send again")
                }
            },
            dismissButton = {
                TextButton(onClick = { showUncertainConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun RecipientChipsRow(
    label: String,
    chips: List<String>,
    input: String,
    onInputChange: (String) -> Unit,
    onChipsChange: (List<String>) -> Unit,
    placeholder: String,
    focusRequester: FocusRequester,
    onNext: () -> Unit,
    invalidReason: String?,
    trailingAction: (@Composable () -> Unit)? = null,
) {
    fun commitInput() {
        if (input.isNotBlank()) {
            val parts = normalizeAddresses(input)
            if (parts.isNotEmpty()) {
                onChipsChange((chips + parts).distinctBy(String::lowercase))
            }
            onInputChange("")
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                modifier = Modifier.widthIn(min = 56.dp).padding(end = 6.dp),
                maxLines = 1,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                chips.forEach { address ->
                    val removeChipInteraction = remember(address) { MutableInteractionSource() }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(GlassRadius.chip))
                            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f))
                            .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            address,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 220.dp),
                        )
                        IconButton(
                            onClick = { onChipsChange(chips.filter { it != address }) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .glassPress(removeChipInteraction),
                            interactionSource = removeChipInteraction,
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Remove $address", modifier = Modifier.size(14.dp))
                        }
                    }
                }
                BasicTextField(
                    value = input,
                    onValueChange = { raw ->
                        if (raw.any { it == ',' || it == ';' || it == '\n' }) {
                            val parts = normalizeAddresses(raw)
                            if (parts.isNotEmpty()) {
                                onChipsChange((chips + parts).distinctBy(String::lowercase))
                            }
                            onInputChange("")
                        } else {
                            onInputChange(raw)
                        }
                    },
                    modifier = Modifier
                        .widthIn(min = 120.dp)
                        .focusRequester(focusRequester)
                        .onFocusChanged { focusState ->
                            if (!focusState.isFocused) commitInput()
                        }
                        .semantics { contentDescription = label },
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next,
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = {
                            commitInput()
                            onNext()
                        },
                    ),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    decorationBox = { inner ->
                        if (input.isBlank() && chips.isEmpty()) {
                            Text(
                                placeholder,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            )
                        }
                        inner()
                    },
                )
            }
            trailingAction?.invoke()
        }
        invalidReason?.let { reason ->
            Text(
                text = reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 56.dp, bottom = 6.dp),
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }
}

@Composable
private fun ComposeLine(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    focusRequester: FocusRequester,
    onNext: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                modifier = Modifier.widthIn(min = 56.dp).padding(end = 6.dp),
                maxLines = 1,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
                    .semantics { contentDescription = label },
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { onNext() }),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                decorationBox = { inner ->
                    if (value.isBlank()) {
                        Text(
                            hint,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        )
                    }
                    inner()
                },
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }
}

data class ComposeUiState(
    val draft: MailDraft,
    val rawTo: String = draft.to.joinToString(", "),
    val rawCc: String = draft.cc.joinToString(", "),
    val rawBcc: String = draft.bcc.joinToString(", "),
    val status: DraftStatus = DraftStatus.DRAFT,
    val error: String? = null,
    val undoCountdownSeconds: Int = 0,
)

class ComposeViewModel(
    private val drafts: DraftRepository,
    private val account: MailAccount,
    draftId: String?,
    private val context: android.content.Context,
    private val contentResolver: android.content.ContentResolver,
    private val sendDelaySeconds: Int,
) : ViewModel() {
    private val id = draftId ?: UUID.randomUUID().toString()
    private val _state = MutableStateFlow(ComposeUiState(MailDraft(id, account.accountId)))
    val state: StateFlow<ComposeUiState> = _state.asStateFlow()
    private var saveJob: Job? = null
    private var countdownJob: Job? = null
    private var sendJob: Job? = null

    init {
        if (draftId != null) viewModelScope.launch {
            var initialized = false
            drafts.observeDraft(draftId).collect { loaded ->
                if (loaded == null) return@collect
                val current = _state.value
                if (!initialized) {
                    initialized = true
                    _state.value = ComposeUiState(
                        draft = loaded,
                        rawTo = loaded.to.joinToString(", "),
                        rawCc = loaded.cc.joinToString(", "),
                        rawBcc = loaded.bcc.joinToString(", "),
                        status = loaded.status,
                    )
                    if (loaded.status == DraftStatus.QUEUED) startCountdown(loaded.updatedAtEpochMillis)
                } else if (loaded.status in setOf(DraftStatus.SENDING, DraftStatus.SENT, DraftStatus.FAILED, DraftStatus.UNCERTAIN) && current.status != loaded.status) {
                    countdownJob?.cancel()
                    _state.value = current.copy(
                        draft = loaded,
                        status = loaded.status,
                        undoCountdownSeconds = 0,
                        error = when (loaded.status) {
                            DraftStatus.UNCERTAIN -> "Check Sent before sending again"
                            DraftStatus.FAILED -> "Could not send this message."
                            else -> null
                        },
                    )
                }
            }
        }
    }

    fun updateTo(value: String) {
        if (_state.value.status == DraftStatus.SENDING || _state.value.status == DraftStatus.SENT) return
        _state.value = _state.value.copy(rawTo = value)
        update { it.copy(to = normalizeAddresses(value), status = DraftStatus.DRAFT) }
    }

    fun updateCc(value: String) {
        if (_state.value.status == DraftStatus.SENDING || _state.value.status == DraftStatus.SENT) return
        _state.value = _state.value.copy(rawCc = value)
        update { it.copy(cc = normalizeAddresses(value), status = DraftStatus.DRAFT) }
    }

    fun updateBcc(value: String) {
        if (_state.value.status == DraftStatus.SENDING || _state.value.status == DraftStatus.SENT) return
        _state.value = _state.value.copy(rawBcc = value)
        update { it.copy(bcc = normalizeAddresses(value), status = DraftStatus.DRAFT) }
    }

    fun updateSubject(value: String) = update { it.copy(subject = value.take(MAX_SUBJECT), status = DraftStatus.DRAFT) }
    fun updateBody(value: String) = update { it.copy(body = value.take(MAX_BODY), status = DraftStatus.DRAFT) }
    fun addAttachments(value: List<DraftAttachment>) = update { it.copy(attachments = (it.attachments + value).distinctBy(DraftAttachment::uri), status = DraftStatus.DRAFT) }
    fun removeAttachment(uri: String) = update { it.copy(attachments = it.attachments.filterNot { attachment -> attachment.uri == uri }, status = DraftStatus.DRAFT) }

    fun send() {
        if (sendJob?.isCompleted == false) return
        val current = _state.value
        if (current.status == DraftStatus.QUEUED) return cancelQueuedSend()
        if (current.status == DraftStatus.SENDING || current.status == DraftStatus.SENT) return
        if (!validateAddresses(current.draft.to + current.draft.cc + current.draft.bcc)) {
            _state.value = current.copy(error = "Enter at least one valid recipient.")
            return
        }
        val pendingSave = saveJob
        pendingSave?.cancel()
        sendJob = viewModelScope.launch {
            pendingSave?.cancelAndJoin()
            val now = System.currentTimeMillis()
            val queued = current.draft.copy(status = DraftStatus.QUEUED, updatedAtEpochMillis = now)
            RemoteDraftSyncWorker.cancel(context, queued.draftId)
            coroutineContext.ensureActive()
            drafts.saveDraft(queued)
            coroutineContext.ensureActive()
            runCatching { DelayedSendWorker.enqueue(context, queued.draftId, sendDelaySeconds) }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    val failed = queued.copy(status = DraftStatus.FAILED)
                    drafts.saveDraft(failed)
                    _state.value = current.copy(draft = failed, status = DraftStatus.FAILED, error = "Could not queue this email. Try again.")
                    return@launch
                }
            coroutineContext.ensureActive()
            _state.value = current.copy(draft = queued, status = DraftStatus.QUEUED, undoCountdownSeconds = sendDelaySeconds)
            startCountdown(now)
        }
    }

    fun cancelQueuedSend() {
        val current = _state.value
        if (sendJob?.isActive != true && (current.status != DraftStatus.QUEUED || current.undoCountdownSeconds <= 0)) return
        val activeSend = sendJob
        activeSend?.cancel()
        countdownJob?.cancel()
        saveJob?.cancel()
        DelayedSendWorker.cancel(context, current.draft.draftId)
        val restored = current.draft.copy(status = DraftStatus.DRAFT, updatedAtEpochMillis = System.currentTimeMillis())
        _state.value = current.copy(draft = restored, status = DraftStatus.DRAFT, undoCountdownSeconds = 0, error = null)
        saveJob = viewModelScope.launch {
            activeSend?.cancelAndJoin()
            coroutineContext.ensureActive()
            drafts.saveDraft(restored)
            coroutineContext.ensureActive()
            RemoteDraftSyncWorker.enqueue(context, restored.draftId)
        }
    }

    fun discard() {
        val currentId = _state.value.draft.draftId
        val activeSend = sendJob
        activeSend?.cancel()
        countdownJob?.cancel()
        saveJob?.cancel()
        DelayedSendWorker.cancel(context, currentId)
        RemoteDraftSyncWorker.cancel(context, currentId)
        viewModelScope.launch {
            withContext(NonCancellable) {
                drafts.deleteDraft(currentId)
            }
        }
    }

    private fun startCountdown(queuedAt: Long) {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            while (true) {
                val remaining = ((queuedAt + sendDelaySeconds * 1_000L - System.currentTimeMillis() + 999) / 1_000L).toInt().coerceAtLeast(0)
                _state.value = _state.value.copy(undoCountdownSeconds = remaining)
                if (remaining == 0) break
                delay(250)
            }
        }
    }

    private fun update(transform: (MailDraft) -> MailDraft) {
        val current = _state.value
        if (current.status == DraftStatus.SENDING || current.status == DraftStatus.SENT) return
        val activeSend = sendJob
        val wasQueuedOrSending = current.status == DraftStatus.QUEUED || activeSend?.isCompleted == false
        if (wasQueuedOrSending) {
            activeSend?.cancel()
            countdownJob?.cancel()
            DelayedSendWorker.cancel(context, current.draft.draftId)
        }
        val next = transform(current.draft).copy(updatedAtEpochMillis = System.currentTimeMillis())
        _state.value = current.copy(draft = next, status = DraftStatus.DRAFT, error = null, undoCountdownSeconds = 0)
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            if (wasQueuedOrSending) activeSend?.cancelAndJoin()
            delay(AUTOSAVE_DELAY_MILLIS)
            coroutineContext.ensureActive()
            persist(next)
        }
    }

    private suspend fun persist(next: MailDraft) {
        if (next.isBlankContent()) {
            if (next.status == DraftStatus.DRAFT) {
                val existing = drafts.observeDraft(next.draftId).first()
                if (existing?.status == DraftStatus.DRAFT) {
                    RemoteDraftSyncWorker.cancel(context, next.draftId)
                    drafts.deleteDraft(next.draftId)
                }
            }
        } else {
            drafts.saveDraft(next)
            currentCoroutineContext().ensureActive()
            if (next.status == DraftStatus.DRAFT) RemoteDraftSyncWorker.enqueue(context, next.draftId)
        }
    }

    /** Autosave waits a moment after typing; leaving the screen must not drop what is still waiting. */
    fun flushPendingSave() {
        val pending = saveJob?.takeIf { it.isActive } ?: return
        val activeSend = sendJob
        val next = _state.value.draft
        if (next.status != DraftStatus.DRAFT) return
        // Undispatched: the save must be under way before this screen's scope is cancelled.
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) {
                pending.cancelAndJoin()
                activeSend?.cancelAndJoin()
                persist(next)
            }
        }
    }

    companion object {
        private const val AUTOSAVE_DELAY_MILLIS = 400L
        private const val MAX_SUBJECT = 998
        private const val MAX_BODY = 2_000_000
        fun factory(drafts: DraftRepository, account: MailAccount, draftId: String?, context: android.content.Context, contentResolver: android.content.ContentResolver, sendDelaySeconds: Int) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T = ComposeViewModel(drafts, account, draftId, context, contentResolver, sendDelaySeconds) as T
        }
    }
}
