package com.glassmail.data.mail

import android.database.sqlite.SQLiteException
import androidx.room.withTransaction
import com.glassmail.core.database.AccountEntity
import com.glassmail.core.database.AttachmentEntity
import com.glassmail.core.database.GlassMailDatabase
import com.glassmail.core.database.MailboxEntity
import com.glassmail.core.database.MailboxMessageEntity
import com.glassmail.core.database.MessageEntity
import com.glassmail.core.database.MessageLabelEntity
import com.glassmail.core.database.DraftEntity
import com.glassmail.core.database.MutationState
import com.glassmail.core.database.SyncCheckpointEntity
import com.glassmail.core.database.PendingMutationEntity
import com.glassmail.core.database.NotificationStateEntity
import com.glassmail.core.database.CacheConfigEntity
import com.glassmail.core.database.StorageQuotaEntity
import com.glassmail.core.imap.GmailImapClient
import com.glassmail.core.imap.ImapException
import com.glassmail.core.model.GmailInboxSnapshot
import com.glassmail.core.model.MailSyncError
import com.glassmail.core.model.MailSyncResult
import com.glassmail.core.security.CredentialStore
import com.glassmail.domain.mail.AccountSyncSummary
import com.glassmail.domain.mail.MailAccount
import com.glassmail.domain.mail.MailAttachment
import com.glassmail.domain.mail.MailListItem
import com.glassmail.domain.mail.MailMessage
import com.glassmail.domain.mail.MailCategory
import com.glassmail.domain.mail.MailRepository
import com.glassmail.domain.mail.OlderMailResult
import com.glassmail.domain.mail.DraftRepository
import com.glassmail.domain.mail.MailDraft
import com.glassmail.domain.mail.DraftStatus
import com.glassmail.domain.mail.DraftAttachment
import com.glassmail.domain.mail.sanitizeAttachmentName
import com.glassmail.domain.mail.MailMutation
import com.glassmail.domain.mail.AttachmentRepository
import com.glassmail.domain.mail.DownloadedAttachment
import com.glassmail.domain.mail.MailCacheSettings
import com.glassmail.domain.mail.StorageQuota
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class ImapMailRepository(
    private val database: GlassMailDatabase,
    private val credentialStore: CredentialStore,
    private val imapClient: GmailImapClient,
    private val attachmentRoot: File? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onNewMessages: suspend (List<MailListItem>) -> Unit = {},
    private val onBeforeAccountRemoval: suspend (String, List<String>) -> Unit = { _, _ -> },
    private val onAccountRemoved: suspend (String) -> Unit = {},
    private val onMutationsQueued: (String, Long) -> Unit = { _, _ -> },
) : MailRepository, DraftRepository, AttachmentRepository {
    private val accountMutexes = ConcurrentHashMap<String, Mutex>()
    private val mutationExecutor = PendingMutationExecutor(database, credentialStore, imapClient, clock)

    override fun observeAccounts(): Flow<List<MailAccount>> = database.accountDao().observeAccounts().map { accounts ->
        accounts.map { MailAccount(it.accountId, it.email, it.syncState) }
    }

    override fun observeAccount(accountId: String): Flow<AccountSyncSummary?> = database.accountDao()
        .observeSummary(accountId)
        .map { row ->
            row?.let {
                AccountSyncSummary(
                    accountId = it.accountId,
                    email = it.email,
                    syncState = it.syncState,
                    messageCount = it.messageCount,
                    gmailExtensionsEnabled = it.gmailExtensionsEnabled,
                    lastSyncedAtEpochMillis = it.lastSyncedAtEpochMillis,
                )
            }
        }

    override fun observeInbox(accountId: String): Flow<List<MailListItem>> = observeInbox(accountId, MailCategory.PRIMARY)

    override fun observeInbox(accountId: String, category: String): Flow<List<MailListItem>> = database.mailDao()
        .observeInbox("$accountId:INBOX", category).map { rows -> rows.toThreadItems() }

    override fun observeCategoryUnreadCounts(accountId: String): Flow<Map<String, Int>> = database.mailDao()
        .observeCategoryUnreadCounts("$accountId:INBOX")
        .map { rows -> rows.associate { it.category to it.unreadCount } }

    override fun search(accountId: String, query: String): Flow<List<MailListItem>> {
        val expression = query.toFtsMatchExpression() ?: return flowOf(emptyList())
        return database.mailDao().search("$accountId:INBOX", expression).map { rows -> rows.toThreadItems() }
    }

    override fun observeMessage(messageId: String): Flow<MailMessage?> = database.mailDao().observeMessage(messageId)
        .combine(database.mailDao().observeAttachments(messageId)) { row, attachments ->
            row?.toMailMessage()?.copy(attachments = attachments.map(AttachmentEntity::toMailAttachment))
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeThread(messageId: String): Flow<List<MailMessage>> = database.mailDao().observeThread(messageId)
        .flatMapLatest { rows ->
            if (rows.isEmpty()) {
                flowOf(emptyList())
            } else {
                database.mailDao().observeAttachmentsForMessages(rows.map { it.messageId })
                    .map { attachments ->
                        val byMessageId = attachments.groupBy { it.messageId }
                        rows.map { row ->
                            row.toMailMessage().copy(
                                attachments = byMessageId[row.messageId].orEmpty().map(AttachmentEntity::toMailAttachment),
                            )
                        }
                    }
            }
        }

    override fun observeDrafts(accountId: String): Flow<List<MailDraft>> = database.draftDao().observeDrafts(accountId).map { drafts -> drafts.map(DraftEntity::toDraft) }

    override fun observeDraft(draftId: String): Flow<MailDraft?> = database.draftDao().observeDraft(draftId).map { it?.toDraft() }

    override fun observeCacheSettings(accountId: String): Flow<MailCacheSettings> = database.cacheConfigDao().observe(accountId).map { it?.toSettings() ?: MailCacheSettings() }

    override fun observeStorageQuota(accountId: String): Flow<StorageQuota?> = database.cacheConfigDao().observeQuota(accountId).map { entity ->
        entity?.let { StorageQuota(it.usedKb, it.limitKb, it.checkedAtEpochMillis) }
    }

    override suspend fun saveCacheSettings(accountId: String, settings: MailCacheSettings) {
        accountMutexes.getOrPut(accountId) { Mutex() }.withLock {
            require(database.accountDao().account(accountId) != null)
            require(settings.offlineMessageCount in CACHE_MESSAGE_PRESETS)
            require(settings.attachmentCacheLimitMb in CACHE_ATTACHMENT_PRESETS)
            require(settings.autoEvictReadOlderThanDays in setOf(30, 60, 90))
            database.cacheConfigDao().upsert(settings.toEntity(accountId))
            enforceCacheLimits(accountId)
        }
    }

    override suspend fun enforceCacheLimits(accountId: String) {
        enforceCacheLimitsInternal(accountId)
    }

    private suspend fun enforceCacheLimitsInternal(accountId: String, preserveAttachmentId: String? = null) {
        val settings = database.cacheConfigDao().get(accountId)?.toSettings() ?: MailCacheSettings()
        database.mailDao().evictExcessBodies(accountId, settings.offlineMessageCount)
        database.mailDao().evictOldReadBodies(accountId, clock() - settings.autoEvictReadOlderThanDays * DAY_MILLIS)
        val attachments = database.mailDao().cachedAttachments(accountId)
        var bytes = attachments.sumOf { it.sizeBytes ?: 0L }
        val limitBytes = settings.attachmentCacheLimitMb * 1024L * 1024L
        val evictIds = mutableListOf<String>()
        attachments.forEach { attachment ->
            if (bytes <= limitBytes) return@forEach
            if (attachment.attachmentId == preserveAttachmentId) return@forEach
            attachmentPath(attachment)?.delete()
            evictIds.add(attachment.attachmentId)
            bytes -= attachment.sizeBytes ?: 0L
        }
        if (evictIds.isNotEmpty()) {
            database.mailDao().setAttachmentStates(evictIds, com.glassmail.core.database.DownloadState.NOT_FETCHED)
        }
    }

    override suspend fun refreshStorageQuota(accountId: String): Result<StorageQuota> = runCatching {
        val account = database.accountDao().account(accountId) ?: error("Account unavailable")
        val remote = credentialStore.withCredential(accountId) { password -> imapClient.fetchStorageQuota(account.email, password) }
            ?: error("Storage quota is unsupported or credentials are unavailable")
        val quota = StorageQuota(remote.usedKb, remote.limitKb, clock())
        database.cacheConfigDao().saveQuota(StorageQuotaEntity(accountId, quota.usedKb, quota.limitKb, quota.checkedAtEpochMillis))
        quota
    }.onFailure { if (it is CancellationException) throw it }

    override suspend fun verifyCredential(accountId: String, credential: CharArray): Result<Unit> = runCatching {
        val account = database.accountDao().account(accountId) ?: error("Account unavailable")
        imapClient.verifyLogin(account.email, credential)
    }.onFailure { if (it is CancellationException) throw it }

    override suspend fun saveDraft(draft: MailDraft) {
        require(draft.draftId.isNotBlank() && draft.accountId.isNotBlank())
        database.draftDao().upsert(draft.toEntity())
    }

    override suspend fun deleteDraft(draftId: String) {
        val draft = database.draftDao().observeDraft(draftId).first()?.toDraft()
        if (draft != null && draft.status == DraftStatus.DRAFT) {
            val account = database.accountDao().account(draft.accountId)
            if (account != null) {
                runCatching {
                    credentialStore.withCredential(draft.accountId) { password ->
                        imapClient.deleteRemoteDraft(account.email, password, draftId)
                    }
                }.onFailure { if (it is CancellationException) throw it }
            }
        }
        database.draftDao().delete(draftId)
    }

    override suspend fun loadMessageBody(messageId: String): Result<MailMessage> = runCatching {
        val existingState = database.mailDao().bodyDownloadState(messageId)
        if (existingState == com.glassmail.core.database.DownloadState.AVAILABLE) {
            val cached = database.mailDao().observeMessage(messageId).firstOrNull()?.toMailMessage()
            if (cached != null && !cached.body.isNullOrBlank()) {
                return@runCatching cached
            }
        }

        val membership = database.mailDao().membershipsForMessage(messageId).firstOrNull()
            ?: error("Mailbox mapping unavailable for message $messageId")
        val accountId = membership.mailboxId.substringBefore(':')
        val account = database.accountDao().account(accountId)
            ?: error("Account unavailable for message $messageId")
        val mailboxName = membership.mailboxId.substringAfter(':', "INBOX")
        val expectedUidValidity = database.mailDao().mailboxUidValidity(membership.mailboxId)

        val parsed = try {
            credentialStore.withCredential(accountId) { password ->
                imapClient.fetchMessageBody(
                    account.email,
                    password,
                    mailboxName,
                    membership.uid,
                    expectedUidValidity = expectedUidValidity,
                )
            } ?: error("Authentication required to fetch message body")
        } catch (error: ImapException.UidValidityChanged) {
            database.syncDao().deleteCheckpoint(membership.mailboxId)
            onMutationsQueued(accountId, 0L)
            throw error
        }

        val bodyToStore = parsed.htmlText?.takeIf { it.isNotBlank() } ?: parsed.plainText.orEmpty()
        database.mailDao().updateMessageBody(
            messageId = messageId,
            body = bodyToStore,
            preview = parsed.previewSnippet,
            contentKind = if (!parsed.htmlText.isNullOrBlank()) "HTML" else "PLAIN",
            downloadState = com.glassmail.core.database.DownloadState.AVAILABLE,
        )
        persistParsedAttachments(messageId, parsed)

        database.mailDao().observeMessage(messageId).firstOrNull()?.toMailMessage()
            ?: error("Could not load updated message from database")
    }.onFailure { if (it is CancellationException) throw it }

    private suspend fun persistParsedAttachments(messageId: String, parsed: com.glassmail.core.imap.ParsedMessageBody) {
        if (parsed.attachments.isEmpty()) return
        database.mailDao().insertAttachmentsIfAbsent(parsed.attachments.map { info ->
            AttachmentEntity(
                attachmentId = "$messageId:${info.partId}",
                messageId = messageId,
                partId = info.partId,
                fileName = info.fileName,
                mimeType = info.mimeType,
                sizeBytes = info.sizeBytes.takeIf { it > 0 },
            )
        })
    }

    override suspend fun downloadAttachment(accountId: String, attachmentId: String): Result<DownloadedAttachment> =
        accountMutexes.getOrPut(accountId) { Mutex() }.withLock {
            var fetchStarted = false
            var tempFile: File? = null
            var stored = false
            try {
                check(attachmentRoot != null) { "Attachment storage is unavailable" }
                val account = database.accountDao().account(accountId) ?: error("Account is unavailable")
                val attachment = database.mailDao().attachment(attachmentId) ?: error("Attachment is unavailable")
                require(attachment.messageId.startsWith("gmail:$accountId:") || attachment.messageId.startsWith("imap:$accountId:")) {
                    "Attachment does not belong to account"
                }
                val (accountDir, target, temp) = resolveAttachmentFiles(accountId, attachmentId, attachment.fileName.orEmpty())
                    ?: throw IllegalArgumentException("Invalid attachment path")
                val safeName = sanitizeAttachmentName(attachment.fileName.orEmpty())
                if (target.isFile && attachment.downloadState == com.glassmail.core.database.DownloadState.AVAILABLE) {
                    database.mailDao().markAttachmentAccessed(attachmentId, clock())
                    return@withLock Result.success(
                        DownloadedAttachment(target.canonicalPath, safeName, attachment.mimeType ?: "application/octet-stream"),
                    )
                }
                val membership = database.mailDao().membershipsForMessage(attachment.messageId).firstOrNull()
                    ?: error("Mailbox mapping is unavailable")
                val expectedUidValidity = database.mailDao().mailboxUidValidity(membership.mailboxId)
                tempFile = temp
                database.mailDao().setAttachmentState(attachmentId, com.glassmail.core.database.DownloadState.FETCHING)
                fetchStarted = true
                val payload = try {
                    credentialStore.withCredential(accountId) { password ->
                        imapClient.fetchAttachment(
                            account.email,
                            password,
                            membership.mailboxId.substringAfter(':', "INBOX"),
                            membership.uid,
                            attachment.partId,
                            expectedUidValidity = expectedUidValidity,
                        )
                    } ?: error("Authentication required")
                } catch (error: ImapException.UidValidityChanged) {
                    database.syncDao().deleteCheckpoint(membership.mailboxId)
                    onMutationsQueued(accountId, 0L)
                    throw error
                }
                check(accountDir.isDirectory || accountDir.mkdirs()) { "Could not create attachment directory" }
                temp.outputStream().use { it.write(payload) }
                check(temp.renameTo(target)) { "Could not store attachment" }
                stored = true
                database.mailDao().setAttachmentState(attachmentId, com.glassmail.core.database.DownloadState.AVAILABLE)
                fetchStarted = false
                database.mailDao().markAttachmentAccessed(attachmentId, clock())
                enforceCacheLimitsInternal(accountId, preserveAttachmentId = attachmentId)
                Result.success(DownloadedAttachment(target.canonicalPath, safeName, attachment.mimeType ?: "application/octet-stream"))
            } catch (error: CancellationException) {
                if (fetchStarted) {
                    withContext(NonCancellable) {
                        database.mailDao().setAttachmentState(attachmentId, com.glassmail.core.database.DownloadState.NOT_FETCHED)
                    }
                }
                throw error
            } catch (error: Exception) {
                if (fetchStarted) {
                    database.mailDao().setAttachmentState(attachmentId, com.glassmail.core.database.DownloadState.FAILED)
                }
                Result.failure(error)
            } finally {
                if (!stored) tempFile?.delete()
            }
        }

    override suspend fun createAccount(accountId: String, email: String, syncState: String) {
        require(email.isNotBlank() && email.none { it == '\r' || it == '\n' }) { "Invalid account email" }
        database.accountDao().upsert(
            AccountEntity(
                accountId = accountId,
                email = email.trim(),
                createdAtEpochMillis = clock(),
                syncState = syncState,
            ),
        )
    }

    override suspend fun removeAccount(accountId: String) {
        // Once removal starts, finish cleanup even if the initiating screen goes away.
        withContext(NonCancellable + Dispatchers.IO) {
            accountMutexes.getOrPut(accountId) { Mutex() }.withLock {
                // Serialize with sync and attachment writes so they cannot recreate
                // notifications or cached files after cleanup. Preserve draft IDs
                // before their rows cascade away (workers are named by draft ID).
                val draftIds = database.draftDao().observeDrafts(accountId).first().map { it.draftId }
                onBeforeAccountRemoval(accountId, draftIds)
                try {
                    database.accountDao().deleteWithAccountData(accountId)
                } finally {
                    try {
                        credentialStore.delete(accountId)
                    } finally {
                        try {
                            attachmentRoot?.let { root ->
                                val attachments = File(root, "attachments").canonicalFile
                                val accountDir = File(attachments, accountId).canonicalFile
                                require(accountDir.parentFile == attachments) { "Invalid attachment account path" }
                                check(!accountDir.exists() || accountDir.deleteRecursively()) { "Could not delete account attachment cache" }
                            }
                        } finally {
                            onAccountRemoved(accountId)
                        }
                    }
                }
            }
        }
    }

    override suspend fun clearDebugMailbox() { removeAccount(DEBUG_ACCOUNT_ID) }

    override suspend fun seedDebugMailbox(count: Int) {
        require(count in setOf(10, 100, 1_000, 10_000))
        clearDebugMailbox()
        createAccount(DEBUG_ACCOUNT_ID, "debug@glassmail.local")
        database.withTransaction {
            database.mailDao().upsertMailboxes(listOf(MailboxEntity("$DEBUG_ACCOUNT_ID:INBOX", DEBUG_ACCOUNT_ID, "INBOX", 1, count.toLong() + 1, count)))
            database.syncDao().upsertCheckpoint(SyncCheckpointEntity("$DEBUG_ACCOUNT_ID:INBOX", DEBUG_ACCOUNT_ID, 1, count.toLong(), 1, clock()))
        }
        (1..count).chunked(BATCH_SIZE).forEach { ids -> database.withTransaction {
            val messages = ids.map { fixtureMessage(it) }
            database.mailDao().upsertMessages(messages)
            database.mailDao().upsertMailboxMessages(messages.mapIndexed { index, message -> MailboxMessageEntity("$DEBUG_ACCOUNT_ID:INBOX", ids[index].toLong(), message.messageId, buildString { if (ids[index] % 3 != 0) append("\\Seen "); if (ids[index] % 5 == 0) append("\\Flagged") }.trim(), if (ids[index] % 5 == 0) "STARRED" else "INBOX") })
            database.mailDao().upsertLabels(messages.filterIndexed { index, _ -> ids[index] % 7 == 0 }.map { MessageLabelEntity(it.messageId, "Travel") })
            database.mailDao().upsertAttachments(messages.filterIndexed { index, _ -> ids[index] % 9 == 0 }.map { AttachmentEntity("${it.messageId}:1", it.messageId, "1", "fixture-${it.messageId}.pdf", "application/pdf", 4_096) })
        } }
    }

    override suspend fun synchronize(accountId: String): MailSyncResult = accountMutexes
        .getOrPut(accountId) { Mutex() }
        .withLock {
            synchronizeLocked(accountId)
        }

    override suspend fun loadOlder(accountId: String): OlderMailResult = accountMutexes
        .getOrPut(accountId) { Mutex() }.withLock {
            val account = database.accountDao().account(accountId)
                ?: return@withLock OlderMailResult.Failure(MailSyncError.Protocol)
            val inboxId = "$accountId:INBOX"
            val checkpoint = database.syncDao().checkpoint(inboxId)
                ?: return@withLock OlderMailResult.Failure(MailSyncError.Protocol)
            val settings = database.cacheConfigDao().get(accountId)?.toSettings() ?: MailCacheSettings()
            try {
                loadOlderInbox(
                    inboxId, settings.offlineMessageCount, database.mailDao(),
                    fetch = { low, limit ->
                        credentialStore.withCredential(accountId) { password ->
                            imapClient.fetchOlderInbox(account.email, password, low, checkpoint.uidValidity, limit)
                        }
                    },
                    persist = { page ->
                        persistInboxBatch(
                            database.mailDao(), database.syncDao(), database.pendingMutationDao(), database.accountDao(),
                            { block -> database.withTransaction { block() } }, clock, advanceCheckpoint = false, cacheCap = settings.offlineMessageCount,
                            accountId = accountId, inboxId = inboxId, snapshot = page.snapshot,
                            batch = page.snapshot.messages, isFinalBatch = true,
                        )
                    },
                    enforceLimits = { enforceCacheLimits(accountId) },
                )
            } catch (error: CancellationException) {
                throw error
            } catch (_: ImapException.Authentication) {
                OlderMailResult.Failure(MailSyncError.Authentication)
            } catch (_: ImapException.Transport) {
                OlderMailResult.Failure(MailSyncError.Network)
            } catch (_: ImapException.UidValidityChanged) {
                synchronizeLocked(accountId)
                OlderMailResult.Failure(MailSyncError.Protocol)
            } catch (_: ImapException.Protocol) {
                OlderMailResult.Failure(MailSyncError.Protocol)
            }
        }

    private suspend fun applyMutationInternal(mutation: MailMutation, actionId: String): Boolean {
        val inboxId = "${mutation.accountId}:INBOX"
        val hasGmailThreadRoute = mutation.gmailThreadId?.matches(Regex("[0-9]+")) == true
        val targetMailboxId = mutation.mailboxId
            ?: if (mutation is MailMutation.MarkRead && !hasGmailThreadRoute) inboxId else null
        val previousMembership = database.mailDao().membershipsForMessage(mutation.messageId)
            .firstOrNull { targetMailboxId == null || it.mailboxId == targetMailboxId }
        if (mutation is MailMutation.MarkRead &&
            !hasGmailThreadRoute &&
            (targetMailboxId != inboxId || previousMembership?.uid == null)
        ) {
            return false
        }
        val targetUid = previousMembership?.uid
        when (mutation) {
            is MailMutation.MarkRead -> updateFlags(mutation.messageId, mutation.mailboxId) { it.withFlag("\\Seen", mutation.read) }
            is MailMutation.Star -> updateFlags(mutation.messageId, mutation.mailboxId) { it.withFlag("\\Flagged", mutation.starred) }
            is MailMutation.Archive -> database.mailDao().removeMailboxMembership(mutation.mailboxId, mutation.messageId)
            is MailMutation.Delete -> {
                val mId = mutation.mailboxId
                if (mId != null) {
                    database.mailDao().removeMailboxMembership(mId, mutation.messageId)
                } else {
                    database.mailDao().membershipsForMessage(mutation.messageId).forEach {
                        database.mailDao().removeMailboxMembership(it.mailboxId, mutation.messageId)
                    }
                }
            }
            is MailMutation.Label -> applyLocalLabel(database.mailDao(), mutation)
        }
        database.pendingMutationDao().insert(
            PendingMutationEntity(
                mutationId = UUID.randomUUID().toString(),
                accountId = mutation.accountId,
                mailboxId = mutation.mailboxId,
                messageId = mutation.messageId,
                targetUid = targetUid,
                type = mutation.type(),
                payload = mutation.payload(actionId),
                state = MutationState.PENDING,
                createdAtEpochMillis = clock(),
                previousFlags = previousMembership?.flags.orEmpty(),
                previousLabels = previousMembership?.labels.orEmpty(),
            ),
        )
        return true
    }

    override suspend fun applyMutation(mutation: MailMutation) {
        applyMutations(listOf(mutation))
    }

    override suspend fun applyMutations(mutations: List<MailMutation>) {
        val actionId = UUID.randomUUID().toString()
        val queuedAccounts = mutableSetOf<String>()
        database.withTransaction {
            mutations.forEach { mutation ->
                if (applyMutationInternal(mutation, actionId)) queuedAccounts.add(mutation.accountId)
            }
        }
        queuedAccounts.forEach { accountId ->
            scheduleMutationFlush(accountId)
        }
    }

    private suspend fun scheduleMutationFlush(accountId: String) {
        val remainingGrace = database.pendingMutationDao().activeForAccount(accountId)
            .filter { it.type in setOf("ARCHIVE", "DELETE") && it.state == MutationState.PENDING }
            .maxOfOrNull { it.createdAtEpochMillis + com.glassmail.domain.mail.ARCHIVE_UNDO_MILLIS - clock() } ?: 0L
        onMutationsQueued(accountId, maxOf(500L, remainingGrace))
    }

    override fun observeFailedMutationCount(accountId: String): Flow<Int> = database.pendingMutationDao().observeFailedCount(accountId)

    override suspend fun retryFailedMutations(accountId: String) {
        database.pendingMutationDao().retryFailed(accountId)
        scheduleMutationFlush(accountId)
    }

    override suspend fun dismissFailedMutations(accountId: String) {
        accountMutexes.getOrPut(accountId) { Mutex() }.withLock {
            database.withTransaction {
                // Restore removed memberships so reconcile can inspect them again.
                database.pendingMutationDao().failedForAccount(accountId).filter { it.type in setOf("ARCHIVE", "DELETE") }.distinctBy { it.messageId }.forEach { failed ->
                    val uid = failed.targetUid
                    val mailboxId = failed.mailboxId
                    val remaining = database.pendingMutationDao().activeForMessage(failed.messageId)
                        .filter { it.state != MutationState.FAILED_PERMANENT }
                    if (failed.type in setOf("ARCHIVE", "DELETE") && uid != null && mailboxId != null &&
                        mailboxId == "$accountId:INBOX" && failed.lastErrorCode != "UIDVALIDITY_CHANGED" &&
                        remaining.none { it.type in setOf("ARCHIVE", "DELETE") }) {
                        database.mailDao().upsertMailboxMessages(listOf(MailboxMessageEntity(
                            mailboxId, uid, failed.messageId,
                            reconcilePendingFlags(failed.previousFlags.toFlagSet(), remaining).sorted().joinToString(" "),
                            reconcilePendingLabels(failed.previousLabels.toLabels().toSet(), remaining).sorted().joinToString("\u001F"),
                        )))
                    }
                }
                database.pendingMutationDao().deleteFailed(accountId)
            }
            // Re-seed to recover dismissed archives even after a UID namespace reset.
            database.syncDao().deleteCheckpoint("$accountId:INBOX")
        }
        scheduleMutationFlush(accountId)
    }

    override suspend fun undoPendingRemovals(messageIds: List<String>): Boolean = database.withTransaction {
        val ids = messageIds.distinct()
        val removals = ids.map { database.pendingMutationDao().undoableArchive(it) ?: return@withTransaction false }
        for (removal in removals) {
            val mailboxId = removal.mailboxId ?: return@withTransaction false
            val checkpoint = database.syncDao().checkpoint(mailboxId) ?: return@withTransaction false
            if (removal.targetUid == null || removal.lastErrorCode == "UIDVALIDITY_CHANGED" ||
                mailboxId != "${removal.accountId}:INBOX" ||
                checkpoint.uidValidity != database.mailDao().mailboxUidValidity(mailboxId)) return@withTransaction false
        }
        ids.all { undoArchiveInCurrentNamespace(it, database.mailDao(), database.syncDao(), database.pendingMutationDao()) }
    }

    override suspend fun undoPendingRemoval(messageId: String): Boolean = database.withTransaction {
        undoArchiveInCurrentNamespace(messageId, database.mailDao(), database.syncDao(), database.pendingMutationDao())
    }

    private suspend fun synchronizeLocked(accountId: String): MailSyncResult {
        val account = database.accountDao().account(accountId)
            ?: return MailSyncResult.Failure(MailSyncError.Protocol)
        return try {
            database.accountDao().setSyncState(accountId, "SYNCING")
            database.mailDao().invalidateTextStoredAsHtml()
            val inboxId = "$accountId:INBOX"
            val checkpoint = database.syncDao().checkpoint(inboxId)
            // Keep this even when re-seeding deletes the checkpoint below. A mailbox
            // row also records the old namespace when no checkpoint exists.
            val storedUidValidity = checkpoint?.uidValidity ?: database.mailDao().mailboxUidValidity(inboxId)
            val cachedMessages = database.mailDao().countMessagesForAccount(accountId)
            val cachedInboxMessages = database.mailDao().countMailboxMessages(inboxId)
            val knownRemoteInboxCount = database.mailDao().inboxMessageCount(inboxId) ?: 0
            val recoverMissingInboxMemberships = cachedMessages > 0 &&
                cachedInboxMessages == 0 && knownRemoteInboxCount > 0
            val startWithLatest = checkpoint == null || cachedMessages == 0 || recoverMissingInboxMemberships
            if (checkpoint != null && startWithLatest) {
                // Older builds walked UID space from 1, which can spend many retries in
                // empty ranges for long-lived Gmail accounts. Re-seed empty or detached
                // Inbox caches from the newest message sequence numbers so mail appears fast.
                database.syncDao().deleteCheckpoint(inboxId)
                if (cachedMessages == 0 || recoverMissingInboxMemberships) {
                    database.notificationStateDao().delete(accountId)
                }
            }
            val snapshot = credentialStore.withCredential(accountId) { password ->
                val fetched = if (startWithLatest) {
                    imapClient.fetchLatestInbox(account.email, password, limit = INITIAL_MAIL_LIMIT)
                } else {
                    imapClient.fetchInboxPage(
                        email = account.email,
                        password = password,
                        afterUid = checkpoint?.highestKnownUid ?: 0,
                        limit = BATCH_SIZE,
                    )
                }
                recoverInboxSnapshot(
                    accountId = accountId,
                    storedUidValidity = storedUidValidity,
                    snapshot = fetched,
                    mailDao = database.mailDao(),
                    syncDao = database.syncDao(),
                    mutationDao = database.pendingMutationDao(),
                    inTransaction = { block -> database.withTransaction { block() } },
                    fetchLatest = { imapClient.fetchLatestInbox(account.email, password, limit = INITIAL_MAIL_LIMIT) },
                )
            } ?: return fail(accountId, MailSyncError.MissingCredential)
            val newMessages = persistSnapshot(accountId, snapshot)
            if (newMessages.isNotEmpty()) onNewMessages(newMessages.map { it.toListItem(accountId, snapshot.inbox.uidValidity) })
            // Reconcile BEFORE flush: acknowledgements must not expose these cached
            // messages to a server response obtained before their local intent was sent.
            credentialStore.withCredential(accountId) { password ->
                reconcileCachedInbox(
                    accountId, snapshot.inbox.uidValidity, database.syncDao().checkpoint(inboxId)?.highestKnownUid ?: 0,
                    database.mailDao(), database.pendingMutationDao(),
                    { block -> database.withTransaction { block() } },
                ) { uids -> imapClient.fetchFlagsAndLabels(account.email, password, uids.map { it..it }, snapshot.inbox.uidValidity) }
            } ?: return fail(accountId, MailSyncError.MissingCredential)
            mutationExecutor.flush(accountId, account.email)

            // Prefetch recent message bodies (up to 12) so inbox list immediately displays rich previews
            val cacheSettings = database.cacheConfigDao().get(accountId)?.toSettings() ?: MailCacheSettings()
            val recentToPrefetch = if (cacheSettings.prefetchUnreadBodies) snapshot.messages.filter { "\\Seen" !in it.flags }.take(12) else emptyList()
            val prefetchIds = recentToPrefetch.map { it.canonicalId(accountId, snapshot.inbox.uidValidity) }
            val existingBodyDownloadStates = if (prefetchIds.isNotEmpty()) {
                database.mailDao().existingBodyDownloadStates(prefetchIds).associateBy { it.messageId }
            } else {
                emptyMap()
            }
            credentialStore.withCredential(accountId) { password ->
                val prefetchSemaphore = Semaphore(4)
                coroutineScope {
                    recentToPrefetch.map { meta ->
                        async {
                            prefetchSemaphore.withPermit {
                                val mId = meta.canonicalId(accountId, snapshot.inbox.uidValidity)
                                val existingState = existingBodyDownloadStates[mId]?.bodyDownloadState
                                    ?: com.glassmail.core.database.DownloadState.NOT_FETCHED
                                if (existingState != com.glassmail.core.database.DownloadState.AVAILABLE) {
                                    runCatching {
                                        val parsed = imapClient.fetchMessageBody(
                                            account.email,
                                            password,
                                            "INBOX",
                                            meta.uid,
                                            expectedUidValidity = snapshot.inbox.uidValidity,
                                        )
                                        val bodyToStore = parsed.htmlText?.takeIf { it.isNotBlank() } ?: parsed.plainText.orEmpty()
                                        database.mailDao().updateMessageBody(
                                            messageId = mId,
                                            body = bodyToStore,
                                            preview = parsed.previewSnippet,
                                            contentKind = if (!parsed.htmlText.isNullOrBlank()) "HTML" else "PLAIN",
                                            downloadState = com.glassmail.core.database.DownloadState.AVAILABLE,
                                        )
                                        persistParsedAttachments(mId, parsed)
                                    }.onFailure {
                                        if (it is CancellationException || it is ImapException.UidValidityChanged) throw it
                                    }
                                }
                            }
                        }
                    }.awaitAll()
                }
            }
            runCatching { refreshStorageQuota(accountId) }.onFailure { if (it is CancellationException) throw it }
            enforceCacheLimits(accountId)
            if (!snapshot.hasMoreUids) runCatching { synchronizeRemoteDrafts(account) }.onFailure { if (it is CancellationException) throw it }

            MailSyncResult.Success(
                messageCount = snapshot.messages.size,
                gmailExtensionsEnabled = snapshot.supportsGmailExtensions,
                hasMore = snapshot.hasMoreUids,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: ImapException.Authentication) {
            fail(accountId, MailSyncError.Authentication)
        } catch (_: ImapException.Transport) {
            fail(accountId, MailSyncError.Network)
        } catch (_: ImapException.UidValidityChanged) {
            // Next sync re-seeds the changed namespace using the existing recovery path.
            fail(accountId, MailSyncError.Protocol)
        } catch (_: ImapException.Protocol) {
            fail(accountId, MailSyncError.Protocol)
        } catch (_: SQLiteException) {
            fail(accountId, MailSyncError.Storage)
        }
    }

    private suspend fun fail(accountId: String, error: MailSyncError): MailSyncResult.Failure {
        database.accountDao().setSyncState(accountId, "ERROR_${error.javaClass.simpleName}")
        return MailSyncResult.Failure(error)
    }

    private suspend fun synchronizeRemoteDrafts(account: AccountEntity) {
        val remoteDrafts = credentialStore.withCredential(account.accountId) { password ->
            imapClient.fetchRemoteDrafts(account.email, password)
        } ?: return
        remoteDrafts.forEach { remote ->
            val localId = remote.draftId ?: "remote-${account.accountId.filter { it.isLetterOrDigit() || it in "._-" }}-${remote.uid}"
            val existing = database.draftDao().observeDraft(localId).first()?.toDraft()
            val remoteTime = remote.updatedAtEpochMillis.takeIf { it > 0L } ?: clock()
            if (existing == null || (existing.status == DraftStatus.DRAFT && existing.updatedAtEpochMillis < remoteTime)) {
                database.draftDao().upsert(
                    MailDraft(
                        draftId = localId,
                        accountId = account.accountId,
                        to = remote.to,
                        cc = remote.cc,
                        bcc = remote.bcc,
                        subject = remote.subject,
                        body = remote.body,
                        inReplyTo = remote.inReplyTo,
                        references = remote.references,
                        status = DraftStatus.DRAFT,
                        updatedAtEpochMillis = remoteTime,
                        attachments = existing?.attachments.orEmpty(),
                    ).toEntity(),
                )
            }
        }
    }

    private suspend fun persistSnapshot(accountId: String, snapshot: GmailInboxSnapshot): List<com.glassmail.core.model.ImapMessageMetadata> {
        val state = database.notificationStateDao().state(accountId)
        val ids = snapshot.messages.map { it.canonicalId(accountId, snapshot.inbox.uidValidity) }
        val existing = if (state?.baselineEstablished == true) database.mailDao().messageIds(ids).toSet() else emptySet()
        val inboxId = "$accountId:INBOX"
        snapshot.messages.chunked(BATCH_SIZE).forEachIndexed { index, batch ->
            persistInboxBatch(
                mailDao = database.mailDao(), syncDao = database.syncDao(), mutationDao = database.pendingMutationDao(),
                accountDao = database.accountDao(), inTransaction = { block -> database.withTransaction { block() } }, clock = clock,
                accountId = accountId,
                inboxId = inboxId,
                snapshot = snapshot,
                batch = batch,
                isFinalBatch = index == snapshot.messages.chunked(BATCH_SIZE).lastIndex,
            )
        }
        if (snapshot.messages.isEmpty()) {
            persistInboxBatch(
                database.mailDao(), database.syncDao(), database.pendingMutationDao(), database.accountDao(),
                { block -> database.withTransaction { block() } }, clock,
                accountId = accountId, inboxId = inboxId, snapshot = snapshot, batch = emptyList(), isFinalBatch = true,
            )
        }
        database.notificationStateDao().upsert(NotificationStateEntity(accountId, baselineEstablished = true))
        return if (state?.baselineEstablished == true) snapshot.messages.filterNot { it.canonicalId(accountId, snapshot.inbox.uidValidity) in existing } else emptyList()
    }

    private companion object {
        const val BATCH_SIZE = 200
        const val INITIAL_MAIL_LIMIT = 50
        const val DEBUG_ACCOUNT_ID = "debug-fixture"
        const val DAY_MILLIS = 24L * 60 * 60 * 1000
        val CACHE_MESSAGE_PRESETS = setOf(50, 100, 200, 500, 1_000, 2_000, 5_000)
        val CACHE_ATTACHMENT_PRESETS = setOf(100, 250, 500, 1_000, 2_000)
    }

    private fun resolveAttachmentFiles(accountId: String, attachmentId: String, fileName: String): Triple<File, File, File>? {
        val root = attachmentRoot ?: return null
        if (accountId.isBlank() || '/' in accountId || '\\' in accountId) return null
        val attachmentsDir = File(root, "attachments").canonicalFile
        val accountDir = File(attachmentsDir, accountId).canonicalFile
        if (accountDir.parentFile != attachmentsDir) return null
        val safeName = sanitizeAttachmentName(fileName)
        val target = File(accountDir, "${attachmentId.hashCode().toUInt().toString(16)}-$safeName")
        val temp = File(accountDir, ".${target.name}.part")
        if (target.canonicalFile.parentFile != accountDir || temp.canonicalFile.parentFile != accountDir) return null
        return Triple(accountDir, target.canonicalFile, temp.canonicalFile)
    }

    private fun attachmentPath(attachment: AttachmentEntity): File? {
        val accountId = attachment.messageId.split(':').getOrNull(1) ?: return null
        return resolveAttachmentFiles(accountId, attachment.attachmentId, attachment.fileName.orEmpty())?.second
    }

    private suspend fun updateFlags(messageId: String, mailboxId: String?, transform: (Set<String>) -> Set<String>) {
        val memberships = database.mailDao().membershipsForMessage(messageId)
            .filter { mailboxId == null || it.mailboxId == mailboxId }
        database.mailDao().upsertMailboxMessages(memberships.map { membership ->
            membership.copy(flags = transform(membership.flags.toFlagSet()).sorted().joinToString(" "))
        })
    }
}

private fun CacheConfigEntity.toSettings() = MailCacheSettings(offlineMessageCount, attachmentCacheLimitMb, autoEvictReadOlderThanDays, prefetchUnreadBodies)
private fun MailCacheSettings.toEntity(accountId: String) = CacheConfigEntity(accountId, offlineMessageCount, attachmentCacheLimitMb, autoEvictReadOlderThanDays, prefetchUnreadBodies)

internal fun com.glassmail.core.model.ImapMessageMetadata.canonicalId(accountId: String, uidValidity: Long): String =
    gmailMessageId?.let { "gmail:$accountId:$it" } ?: "imap:$accountId:$uidValidity:$uid"

private fun com.glassmail.core.model.ImapMessageMetadata.toListItem(accountId: String, uidValidity: Long) = MailListItem(
    messageId = canonicalId(accountId, uidValidity), threadId = gmailThreadId, sender = sender.orEmpty(),
    subject = subject.orEmpty(), preview = "New message", sentAtEpochMillis = sentAtEpochMillis,
    unread = "\\Seen" !in flags, starred = "\\Flagged" in flags, labels = labels.toList(), hasAttachment = false,
    category = resolveCategory(),
)

private fun MailMutation.type(): String = when (this) {
    is MailMutation.MarkRead -> if (read) "MARK_READ" else "MARK_UNREAD"
    is MailMutation.Star -> if (starred) "STAR" else "UNSTAR"
    is MailMutation.Archive -> "ARCHIVE"
    is MailMutation.Delete -> "DELETE"
    is MailMutation.Label -> if (add) "ADD_LABEL" else "REMOVE_LABEL"
}

// One action ID lets all cached conversation members be claimed and acknowledged together.
private fun MailMutation.payload(actionId: String): String? = (this as? MailMutation.Label)?.label
    ?: gmailThreadId?.takeIf { it.matches(Regex("[0-9]+")) }?.let { "gmail-thread:$it:$accountId:$actionId:${type()}" }

private fun Set<String>.withFlag(flag: String, enabled: Boolean): Set<String> = if (enabled) this + flag else this - flag

private fun String.toFlagSet(): Set<String> = split(' ').filter(String::isNotBlank).toSet()

internal fun String.toLabels(): List<String> = split('\u001F').filter(String::isNotBlank).distinct()

private fun List<String>.encodeList(): String = joinToString("\u001F")
private fun String.decodeList(): List<String> = split('\u001F').filter(String::isNotBlank)

private fun MailDraft.toEntity() = DraftEntity(draftId, accountId, to.encodeList(), cc.encodeList(), bcc.encodeList(), subject, body, inReplyTo, references.encodeList(), status.name, updatedAtEpochMillis, attachments.encodeDraftAttachments())
private fun DraftEntity.toDraft() = MailDraft(draftId, accountId, toAddresses.decodeList(), ccAddresses.decodeList(), bccAddresses.decodeList(), subject, body, inReplyTo, references.decodeList(), runCatching { DraftStatus.valueOf(status) }.getOrDefault(DraftStatus.DRAFT), updatedAtEpochMillis, attachments.decodeDraftAttachments())

private fun List<DraftAttachment>.encodeDraftAttachments(): String = joinToString("\u001E") {
    listOf(it.uri, it.fileName, it.mimeType, it.sizeBytes.toString()).joinToString("\u001F")
}

private fun String.decodeDraftAttachments(): List<DraftAttachment> = split('\u001E').mapNotNull { encoded ->
    val fields = encoded.split('\u001F')
    if (fields.size != 4) return@mapNotNull null
    DraftAttachment(fields[0], fields[1], fields[2], fields[3].toLongOrNull() ?: return@mapNotNull null)
}

private fun com.glassmail.core.database.MailboxMessageRow.toListItem() = MailListItem(
    messageId, gmailThreadId, sender.orEmpty(), subject.orEmpty(), preview.orEmpty(), sentAtEpochMillis,
    unread = "\\Seen" !in flags.toFlagSet(), starred = "\\Flagged" in flags.toFlagSet(), labels.toLabels(), hasAttachment,
    category = category,
)

private fun List<com.glassmail.core.database.MailboxMessageRow>.toThreadItems(): List<MailListItem> =
    groupBy { row -> row.gmailThreadId?.takeIf(String::isNotBlank) ?: row.messageId }
        .values
        .map { messages ->
            val latest = messages.maxWithOrNull(compareBy<com.glassmail.core.database.MailboxMessageRow> { it.sentAtEpochMillis ?: Long.MIN_VALUE }.thenBy { it.messageId })!!
            latest.toListItem().copy(
                unread = messages.any { "\\Seen" !in it.flags.toFlagSet() },
                starred = messages.any { "\\Flagged" in it.flags.toFlagSet() },
                labels = messages.flatMap { it.labels.toLabels() }.distinct(),
                hasAttachment = messages.any { it.hasAttachment },
                messageCount = messages.size,
                participantCount = messages.mapNotNull { it.sender?.trim()?.takeIf(String::isNotBlank) }.distinctBy(String::lowercase).size.coerceAtLeast(1),
                threadMessageIds = messages.map { it.messageId },
            )
        }
        .sortedByDescending { it.sentAtEpochMillis ?: Long.MIN_VALUE }

internal fun com.glassmail.core.model.ImapMessageMetadata.resolveCategory(): String {
    labels.firstNotNullOfOrNull { label ->
        MailCategory.all.firstOrNull { label.equals("\\Category$it", ignoreCase = true) }
    }?.let { return it }

    val normalizedSender = sender.orEmpty().lowercase()
    val host = normalizedSender.substringAfter('@', "").substringBefore('>').substringBefore(' ')
    val normalizedSubject = subject.orEmpty().lowercase()
    val normalizedListId = listId.orEmpty().lowercase()
    val listMail = precedence.equals("list", ignoreCase = true) || normalizedListId.isNotBlank()
    return when {
        host == "facebook.com" || host.endsWith(".facebook.com") || host == "linkedin.com" || host.endsWith(".linkedin.com") || host == "instagram.com" || host.endsWith(".instagram.com") || host == "twitter.com" || host.endsWith(".twitter.com") || host == "x.com" || host.endsWith(".x.com") -> MailCategory.SOCIAL
        listMail || "discussion" in normalizedSubject || "new reply" in normalizedSubject -> MailCategory.FORUMS
        precedence.equals("bulk", ignoreCase = true) || hasListUnsubscribe -> MailCategory.PROMOTIONS
        normalizedSender.contains("no-reply") || normalizedSender.contains("noreply") || "security alert" in normalizedSubject || "verification code" in normalizedSubject || "receipt" in normalizedSubject || "shipping update" in normalizedSubject -> MailCategory.UPDATES
        "sale" in normalizedSubject || "discount" in normalizedSubject || "special offer" in normalizedSubject || "newsletter" in normalizedSubject -> MailCategory.PROMOTIONS
        else -> MailCategory.PRIMARY
    }
}

internal fun String.toFtsMatchExpression(): String? {
    val tokens = Regex("[\\p{L}\\p{N}_]+")
        .findAll(lowercase())
        // unicode61 treats underscores as separators; prefix every resulting word.
        .flatMap { it.value.split('_').asSequence() }
        .filter(String::isNotEmpty)
        .distinct()
        .toList()
    return tokens.takeIf { it.isNotEmpty() }?.joinToString(" AND ") { "\"$it*\"" }
}

private fun com.glassmail.core.database.MessageDetailRow.toMailMessage() = MailMessage(
    messageId, gmailThreadId, sender.orEmpty(), subject.orEmpty(), preview.orEmpty(), body,
    contentKind == "HTML", sentAtEpochMillis, "\\Seen" !in flags.toFlagSet(),
    "\\Flagged" in flags.toFlagSet(), labels.toLabels(), listUnsubscribe = listUnsubscribe, listUnsubscribePost = listUnsubscribePost,
    replyTo = replyTo.toAddresses(), to = toRecipients.toAddresses(), cc = ccRecipients.toAddresses(), rfcMessageId = rfcMessageId,
)

private fun String?.toAddresses(): List<String> = orEmpty().split(',').filter(String::isNotBlank)

private fun AttachmentEntity.toMailAttachment() = MailAttachment(
    attachmentId, fileName, mimeType, sizeBytes, downloadState,
)

private fun fixtureMessage(index: Int): MessageEntity {
    val senders = listOf("Ada Lovelace", "Grace Hopper", "Linus Torvalds", "Margaret Hamilton", "Katherine Johnson")
    val name = senders[index % senders.size]
    fun address(of: String) = "${of.lowercase(java.util.Locale.ROOT).replace(' ', '.')}@example.com"
    val sender = "$name <${address(name)}>"
    val long = if (index % 11 == 0) " — a deliberately long subject to exercise truncation and accessibility with a realistic amount of descriptive text" else ""
    val subject = listOf("Quarterly update", "Design review", "Travel itinerary", "Build status", "Welcome to GlassMail")[index % 5] + long
    val html = index % 4 == 0
    val preview = "Deterministic fixture $index: this local message is available offline for inbox, search, and reader testing."
    return MessageEntity(
        messageId = "debug:$index", accountId = "debug-fixture", gmailMessageId = "debug-$index", gmailThreadId = "thread-${index / 3}",
        subject = subject, sender = sender, sentAtEpochMillis = 1_735_689_600_000L - index * 60_000L, sizeBytes = 1024L + index,
        category = when {
            index % 17 == 0 -> MailCategory.SOCIAL
            index % 13 == 0 -> MailCategory.PROMOTIONS
            index % 11 == 0 -> MailCategory.UPDATES
            index % 7 == 0 -> MailCategory.FORUMS
            else -> MailCategory.PRIMARY
        },
        preview = preview, body = if (html) "<p>$preview</p><p>Remote images are blocked in this local preview.</p>" else preview, contentKind = if (html) "HTML" else "PLAIN",
        toRecipients = "debug@glassmail.local", ccRecipients = if (index % 3 == 0) address(senders[(index + 1) % senders.size]) else null,
        rfcMessageId = "<debug-$index@example.com>",
    )
}

internal suspend fun applyLocalLabel(mailDao: com.glassmail.core.database.MailDao, mutation: MailMutation.Label) {
    if (mutation.add) mailDao.upsertLabels(listOf(MessageLabelEntity(mutation.messageId, mutation.label)))
    else mailDao.removeLabel(mutation.messageId, mutation.label)
    val memberships = mailDao.membershipsForMessage(mutation.messageId)
    mailDao.upsertMailboxMessages(memberships.map { membership ->
        val labels = membership.labels.toLabels().toSet()
        membership.copy(labels = (if (mutation.add) labels + mutation.label else labels - mutation.label).sorted().joinToString("\u001F"))
    })
}
