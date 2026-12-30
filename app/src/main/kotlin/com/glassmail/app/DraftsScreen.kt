package com.glassmail.app

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Drafts
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glassmail.designsystem.GlassSpacing
import com.glassmail.designsystem.glass.GlassPresets
import com.glassmail.designsystem.glass.GlassQuality
import com.glassmail.designsystem.glass.GlassScaffold
import com.glassmail.designsystem.glass.GlassSurface
import com.glassmail.domain.mail.DraftStatus
import com.glassmail.domain.mail.MailDraft

data class DraftRowUiModel(
    val draftId: String,
    val recipientText: String,
    val subjectText: String,
    val timeText: String,
    val statusNote: String?,
    val isError: Boolean,
    val canEdit: Boolean,
)

fun mapDraftToRowUi(draft: MailDraft): DraftRowUiModel {
    val recipients = (draft.to + draft.cc + draft.bcc).filter { it.isNotBlank() }
    val recipientText = if (recipients.isEmpty()) "No recipient" else recipients.joinToString(", ")
    val subjectText = draft.subject.ifBlank { "No subject" }
    val timeText = if (draft.updatedAtEpochMillis > 0L) timeLabel(draft.updatedAtEpochMillis) else "—"
    val statusNote = when (draft.status) {
        DraftStatus.FAILED -> "Failed to send"
        DraftStatus.UNCERTAIN -> "Check Sent before sending again"
        DraftStatus.QUEUED -> "Queued to send"
        DraftStatus.SENDING -> "Sending…"
        DraftStatus.DRAFT, DraftStatus.SENT -> null
    }
    val isError = draft.status == DraftStatus.FAILED || draft.status == DraftStatus.UNCERTAIN
    val canEdit = draft.status == DraftStatus.DRAFT || draft.status == DraftStatus.FAILED || draft.status == DraftStatus.UNCERTAIN
    return DraftRowUiModel(
        draftId = draft.draftId,
        recipientText = recipientText,
        subjectText = subjectText,
        timeText = timeText,
        statusNote = statusNote,
        isError = isError,
        canEdit = canEdit,
    )
}

@Composable
fun DraftsScreen(
    vm: AppViewModel,
    quality: GlassQuality,
    onOpenDraft: (MailDraft) -> Unit,
    onCompose: () -> Unit,
    active: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val drafts by vm.drafts.collectAsStateWithLifecycle()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    GlassScaffold(
        active = active,
        modifier = modifier.fillMaxSize(),
        overlay = {
            StatusBarFade(Modifier.align(Alignment.TopCenter))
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
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp)
                    .height(56.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Drafts",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${drafts.size} saved",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
    ) {
        if (drafts.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = GlassSpacing.xl),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Drafts,
                    contentDescription = null,
                    modifier = Modifier.size(56.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                )
                Spacer(Modifier.height(GlassSpacing.md))
                Text(
                    text = "No drafts",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(GlassSpacing.base))
                Button(
                    onClick = onCompose,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Write a message")
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface),
                contentPadding = PaddingValues(
                    top = statusBarTop + 56.dp + 12.dp,
                    bottom = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding() + 128.dp,
                ),
            ) {
                itemsIndexed(
                    items = drafts,
                    key = { _, draft -> draft.draftId },
                ) { index, draft ->
                    val ui = remember(draft) { mapDraftToRowUi(draft) }
                    DraftRow(
                        ui = ui,
                        onOpen = { if (ui.canEdit) onOpenDraft(draft) },
                    )
                    if (index < drafts.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DraftRow(
    ui: DraftRowUiModel,
    onOpen: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 74.dp)
            .clickable(enabled = ui.canEdit, onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = ui.recipientText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = ui.timeText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Text(
            text = ui.subjectText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        ui.statusNote?.let { note ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ui.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (ui.canEdit) {
                    TextButton(
                        onClick = onOpen,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Edit")
                    }
                }
            }
        }
    }
}
