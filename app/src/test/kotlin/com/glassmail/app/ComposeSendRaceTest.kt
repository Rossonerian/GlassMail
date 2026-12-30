package com.glassmail.app

import android.content.ContentResolver
import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.net.Uri
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.glassmail.core.imap.GmailImapClient
import com.glassmail.core.imap.GmailSmtpMailSender
import com.glassmail.core.imap.SmtpCredentialProvider
import com.glassmail.domain.mail.DraftAttachment
import com.glassmail.domain.mail.DraftRepository
import com.glassmail.domain.mail.DraftStatus
import com.glassmail.domain.mail.MailAccount
import com.glassmail.domain.mail.MailDraft
import com.glassmail.domain.mail.MailRepository
import com.glassmail.domain.mail.OutgoingAttachment
import com.glassmail.domain.mail.OutgoingMail
import com.glassmail.domain.mail.SendMailError
import com.glassmail.domain.mail.SendMailResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import androidx.lifecycle.viewModelScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ComposeSendRaceTest {
    private val dispatcher = StandardTestDispatcher()
    private val account = MailAccount(
        accountId = "acc-1",
        email = "me@example.com",
        syncState = "READY",
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        mockkObject(RemoteDraftSyncWorker.Companion)
        mockkObject(DelayedSendWorker.Companion)
        every { RemoteDraftSyncWorker.cancel(any(), any()) } returns Unit
        every { RemoteDraftSyncWorker.enqueue(any(), any()) } returns Unit
        every { DelayedSendWorker.cancel(any(), any()) } returns Unit
        every { DelayedSendWorker.enqueue(any(), any(), any()) } returns Unit
    }

    @After
    fun tearDown() {
        unmockkObject(RemoteDraftSyncWorker.Companion)
        unmockkObject(DelayedSendWorker.Companion)
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        drafts: DraftRepository = mockk(relaxed = true),
        sendDelaySeconds: Int = 0,
        draftId: String? = null,
    ): ComposeViewModel = ComposeViewModel(
        drafts = drafts,
        account = account,
        draftId = draftId,
        context = mockk(relaxed = true),
        contentResolver = mockk(relaxed = true),
        sendDelaySeconds = sendDelaySeconds,
    )

    @Test
    fun updateAndImmediateSendLeavesDraftQueuedWithoutRemoteDraftSync() = runTest(dispatcher) {
        val drafts = mockk<DraftRepository>(relaxed = true)
        val vm = createViewModel(drafts = drafts, sendDelaySeconds = 0)

        vm.updateTo("a@b.com")
        vm.updateBody("hi")
        vm.send()
        advanceTimeBy(500)
        runCurrent()

        assertEquals(DraftStatus.QUEUED, vm.state.value.status)
        verify(exactly = 0) { RemoteDraftSyncWorker.enqueue(any(), any()) }
        verify(exactly = 1) { DelayedSendWorker.enqueue(any(), any(), 0) }
    }

    @Test
    fun doubleTapSendWhileSendJobActiveDoesNotCancelOrEnqueueTwice() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val drafts = mockk<DraftRepository>(relaxed = true)
        coEvery { drafts.saveDraft(any()) } coAnswers {
            gate.await()
        }
        val vm = createViewModel(drafts = drafts, sendDelaySeconds = 5)
        vm.updateTo("a@b.com")

        vm.send()
        runCurrent()
        // Second tap while saveDraft is suspended inside sendJob
        vm.send()
        runCurrent()

        gate.complete(Unit)
        runCurrent()

        assertEquals(DraftStatus.QUEUED, vm.state.value.status)
        verify(exactly = 1) { DelayedSendWorker.enqueue(any(), any(), 5) }
    }

    @Test
    fun updateDuringInFlightSendJobCancelsSendAndNeverEnqueuesDelayedSend() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val drafts = mockk<DraftRepository>(relaxed = true)
        var firstSave = true
        coEvery { drafts.saveDraft(any()) } coAnswers {
            if (firstSave) {
                firstSave = false
                gate.await()
            }
        }
        val vm = createViewModel(drafts = drafts, sendDelaySeconds = 5)
        vm.updateTo("a@b.com")

        vm.send()
        runCurrent()
        vm.updateBody("edited during send")
        gate.complete(Unit)
        advanceTimeBy(500)
        runCurrent()

        assertEquals(DraftStatus.DRAFT, vm.state.value.status)
        verify(exactly = 0) { DelayedSendWorker.enqueue(any(), any(), any()) }
    }

    @Test
    fun cancelQueuedSendDuringInFlightSendJobCancelsSendAndNeverEnqueuesDelayedSend() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val drafts = mockk<DraftRepository>(relaxed = true)
        var firstSave = true
        coEvery { drafts.saveDraft(any()) } coAnswers {
            if (firstSave) {
                firstSave = false
                gate.await()
            }
        }
        val vm = createViewModel(drafts = drafts, sendDelaySeconds = 5)
        vm.updateTo("a@b.com")

        vm.send()
        runCurrent()
        vm.cancelQueuedSend()
        gate.complete(Unit)
        advanceTimeBy(500)
        runCurrent()

        assertEquals(DraftStatus.DRAFT, vm.state.value.status)
        verify(exactly = 0) { DelayedSendWorker.enqueue(any(), any(), any()) }
        verify(atLeast = 1) { RemoteDraftSyncWorker.enqueue(any(), any()) }
    }

    @Test
    fun rapidCancelQueuedSendFollowedImmediatelyBySendCancelsRestoreAndQueuesResend() = runTest(dispatcher) {
        val drafts = mockk<DraftRepository>(relaxed = true)
        val vm = createViewModel(drafts = drafts, sendDelaySeconds = 5)
        vm.updateTo("a@b.com")

        vm.send()
        runCurrent()
        assertEquals(DraftStatus.QUEUED, vm.state.value.status)

        vm.cancelQueuedSend()
        assertEquals(DraftStatus.DRAFT, vm.state.value.status)
        vm.send()
        runCurrent()

        assertEquals(DraftStatus.QUEUED, vm.state.value.status)
        verify(exactly = 0) { RemoteDraftSyncWorker.enqueue(any(), any()) }
        verify(exactly = 2) { DelayedSendWorker.enqueue(any(), any(), 5) }
        coVerify(exactly = 0) { drafts.saveDraft(match { it.status == DraftStatus.DRAFT }) }
    }

    @Test
    fun rapidUpdateSubjectDuringCancellingSendJobJoinsSendJobBeforeSaving() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val drafts = mockk<DraftRepository>(relaxed = true)
        val saved = mutableListOf<Pair<DraftStatus, String>>()
        var firstSave = true
        coEvery { drafts.saveDraft(any()) } coAnswers {
            val draft = firstArg<MailDraft>()
            saved += draft.status to draft.subject
            if (firstSave) {
                firstSave = false
                withContext(NonCancellable) {
                    gate.await()
                }
            }
        }
        val vm = createViewModel(drafts = drafts, sendDelaySeconds = 5)
        vm.updateTo("a@b.com")

        vm.send()
        runCurrent()
        assertEquals(listOf(DraftStatus.QUEUED to ""), saved)

        // Cancel puts sendJob into Cancelling (isActive=false, isCompleted=false) while blocked on gate.
        vm.cancelQueuedSend()
        vm.updateSubject("Updated subject")

        advanceTimeBy(500)
        runCurrent()
        // Autosave must still be waiting for the Cancelling sendJob to finish before saving.
        assertEquals(listOf(DraftStatus.QUEUED to ""), saved)

        gate.complete(Unit)
        advanceTimeBy(500)
        runCurrent()

        assertEquals(DraftStatus.DRAFT, vm.state.value.status)
        assertEquals("Updated subject", vm.state.value.draft.subject)
        assertEquals(
            listOf(DraftStatus.QUEUED to "", DraftStatus.DRAFT to "Updated subject"),
            saved,
        )
        verify(exactly = 0) { DelayedSendWorker.enqueue(any(), any(), any()) }
        verify(exactly = 1) { RemoteDraftSyncWorker.enqueue(any(), any()) }
    }

    @Test
    fun invalidRecipientPreservesPendingAutosaveAndSendingSentBlocksUpdateTo() = runTest(dispatcher) {
        val drafts = mockk<DraftRepository>(relaxed = true)
        val draftFlow = MutableStateFlow<MailDraft?>(
            MailDraft(
                draftId = "d-1",
                accountId = account.accountId,
                to = listOf("a@b.com"),
                status = DraftStatus.SENDING,
            ),
        )
        every { drafts.observeDraft("d-1") } returns draftFlow

        val vmNew = createViewModel(drafts = drafts)
        vmNew.updateBody("pending body")
        vmNew.send()
        advanceTimeBy(500)
        runCurrent()

        coVerify(atLeast = 1) { drafts.saveDraft(match { it.body == "pending body" && it.status == DraftStatus.DRAFT }) }

        val vmSending = createViewModel(drafts = drafts, draftId = "d-1")
        runCurrent()
        assertEquals(DraftStatus.SENDING, vmSending.state.value.status)
        vmSending.updateTo("changed@example.com")
        assertEquals("a@b.com", vmSending.state.value.rawTo)

        draftFlow.value = draftFlow.value!!.copy(status = DraftStatus.SENT)
        runCurrent()
        assertEquals(DraftStatus.SENT, vmSending.state.value.status)
        vmSending.updateTo("changed2@example.com")
        assertEquals("a@b.com", vmSending.state.value.rawTo)
    }

    @Test
    fun delayedSendWorkerMapsNullAndSecurityExceptionStreamsToAttachmentFailure() = runTest(dispatcher) {
        val contentResolver = mockk<ContentResolver>()
        val uri = mockk<Uri>()
        mockkStatic(Uri::class)
        try {
            every { Uri.parse("content://test/file.txt") } returns uri

            val credentialProvider = object : SmtpCredentialProvider {
                override suspend fun <T> withCredential(accountId: String, block: suspend (CharArray) -> T): T? =
                    block("pass".toCharArray())
            }
            var smtpCalled = false
            val mailSender = GmailSmtpMailSender(
                credentialProvider = credentialProvider,
                smtpSubmitOverride = { _, _, _, _, _ -> smtpCalled = true },
            )
            val draftRepository = mockk<DraftRepository>(relaxed = true)
            val mailRepository = mockk<MailRepository>()
            val app = mockk<GlassMailApplication>(relaxed = true)
            val graph = mockk<AppGraph>(relaxed = true)
            every { app.contentResolver } returns contentResolver
            every { app.graph } returns graph
            every { graph.draftRepository } returns draftRepository
            every { graph.mailRepository } returns mailRepository
            every { graph.mailSender } returns mailSender
            every { mailRepository.observeAccounts() } returns flowOf(listOf(account))

            val draftWithAttachment = MailDraft(
                draftId = "d-att",
                accountId = account.accountId,
                to = listOf("to@example.com"),
                subject = "Attachment test",
                body = "body",
                attachments = listOf(DraftAttachment("content://test/file.txt", "file.txt", "text/plain", 3L)),
                status = DraftStatus.QUEUED,
            )
            every { draftRepository.observeDraft("d-att") } returns flowOf(draftWithAttachment)

            val params = mockk<WorkerParameters>(relaxed = true)
            every { params.inputData } returns workDataOf(DelayedSendWorker.KEY_DRAFT_ID to "d-att")

            // 1. Pre-flight stream succeeds, then second open during SMTP encoding returns null -> IOException -> SendMailError.Attachment -> FAILED.
            every { contentResolver.openInputStream(uri) } returns ByteArrayInputStream(byteArrayOf(1, 2, 3)) andThen null
            assertEquals(ListenableWorker.Result.failure(), DelayedSendWorker(app, params).doWork())
            assertTrue(!smtpCalled)

            // 2. Pre-flight stream succeeds, then second open throws SecurityException -> IOException -> SendMailError.Attachment -> FAILED.
            every { contentResolver.openInputStream(uri) } returns ByteArrayInputStream(byteArrayOf(1, 2, 3)) andThenThrows SecurityException("denied")
            assertEquals(ListenableWorker.Result.failure(), DelayedSendWorker(app, params).doWork())
            assertTrue(!smtpCalled)

            // 3. Pre-flight open returns null -> FAILED before SMTP.
            every { contentResolver.openInputStream(uri) } returns null
            assertEquals(ListenableWorker.Result.failure(), DelayedSendWorker(app, params).doWork())

            coVerify(exactly = 3) { draftRepository.saveDraft(match { it.status == DraftStatus.FAILED }) }
        } finally {
            unmockkStatic(Uri::class)
        }
    }

    @Test
    fun delayedSendWorkerReturnsSuccessOnSqliteConstraintException() = runTest(dispatcher) {
        val draftRepository = mockk<DraftRepository>()
        val mailRepository = mockk<MailRepository>()
        val mailSender = mockk<GmailSmtpMailSender>()
        val app = mockk<GlassMailApplication>(relaxed = true)
        val graph = mockk<AppGraph>(relaxed = true)
        every { app.graph } returns graph
        every { graph.draftRepository } returns draftRepository
        every { graph.mailRepository } returns mailRepository
        every { graph.mailSender } returns mailSender
        every { mailRepository.observeAccounts() } returns flowOf(listOf(account))

        val queuedDraft = MailDraft(
            draftId = "d-fk",
            accountId = account.accountId,
            to = listOf("to@example.com"),
            status = DraftStatus.QUEUED,
        )
        every { draftRepository.observeDraft("d-fk") } returns flowOf(queuedDraft)
        coEvery { draftRepository.saveDraft(any()) } throws SQLiteConstraintException("FK")

        val params = mockk<WorkerParameters>(relaxed = true)
        every { params.inputData } returns workDataOf(DelayedSendWorker.KEY_DRAFT_ID to "d-fk")
        val worker = DelayedSendWorker(app, params)

        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), result)
    }

    @Test
    fun delayedSendWorkerReturnsSuccessOnSqliteConstraintExceptionAcrossLifecycleSites() = runTest(dispatcher) {
        val draftRepository = mockk<DraftRepository>()
        val mailRepository = mockk<MailRepository>()
        val mailSender = mockk<GmailSmtpMailSender>()
        val app = mockk<GlassMailApplication>(relaxed = true)
        val graph = mockk<AppGraph>(relaxed = true)
        every { app.graph } returns graph
        every { graph.draftRepository } returns draftRepository
        every { graph.mailRepository } returns mailRepository
        every { graph.mailSender } returns mailSender
        every { mailRepository.observeAccounts() } returns flowOf(listOf(account))

        val params = mockk<WorkerParameters>(relaxed = true)

        // 1. DraftStatus.SENDING recovery save throws SQLiteConstraintException.
        every { params.inputData } returns workDataOf(DelayedSendWorker.KEY_DRAFT_ID to "d-sending")
        every { draftRepository.observeDraft("d-sending") } returns flowOf(
            MailDraft("d-sending", account.accountId, to = listOf("to@example.com"), status = DraftStatus.SENDING),
        )
        coEvery { draftRepository.saveDraft(any()) } throws SQLiteConstraintException("FK sending")
        assertEquals(ListenableWorker.Result.success(), DelayedSendWorker(app, params).doWork())

        // 2. Invalid-recipient FAILED save throws SQLiteConstraintException.
        every { params.inputData } returns workDataOf(DelayedSendWorker.KEY_DRAFT_ID to "d-invalid")
        every { draftRepository.observeDraft("d-invalid") } returns flowOf(
            MailDraft("d-invalid", account.accountId, to = emptyList(), status = DraftStatus.QUEUED),
        )
        coEvery { draftRepository.saveDraft(any()) } throws SQLiteConstraintException("FK invalid")
        assertEquals(ListenableWorker.Result.success(), DelayedSendWorker(app, params).doWork())

        // 3. Post-SMTP Sent save throws SQLiteConstraintException.
        every { params.inputData } returns workDataOf(DelayedSendWorker.KEY_DRAFT_ID to "d-sent")
        every { draftRepository.observeDraft("d-sent") } returns flowOf(
            MailDraft("d-sent", account.accountId, to = listOf("to@example.com"), status = DraftStatus.QUEUED),
        )
        coEvery { mailSender.send(any(), any()) } returns SendMailResult.Sent
        coEvery { draftRepository.saveDraft(match { it.status == DraftStatus.SENDING }) } returns Unit
        coEvery { draftRepository.saveDraft(match { it.status == DraftStatus.SENT }) } throws SQLiteConstraintException("FK sent")
        assertEquals(ListenableWorker.Result.success(), DelayedSendWorker(app, params).doWork())

        // 4. Post-SMTP Failed and Uncertain saves throw SQLiteConstraintException.
        coEvery { mailSender.send(any(), any()) } returns SendMailResult.Failed(SendMailError.Protocol)
        coEvery { draftRepository.saveDraft(match { it.status == DraftStatus.FAILED }) } throws SQLiteConstraintException("FK failed")
        assertEquals(ListenableWorker.Result.success(), DelayedSendWorker(app, params).doWork())

        coEvery { mailSender.send(any(), any()) } returns SendMailResult.Uncertain
        coEvery { draftRepository.saveDraft(match { it.status == DraftStatus.UNCERTAIN }) } throws SQLiteConstraintException("FK uncertain")
        assertEquals(ListenableWorker.Result.success(), DelayedSendWorker(app, params).doWork())
    }

    @Test
    fun smtpSenderReturnsAttachmentErrorWhenAttachmentStreamThrowsIOException() = runTest(dispatcher) {
        val credentialProvider = object : SmtpCredentialProvider {
            override suspend fun <T> withCredential(accountId: String, block: suspend (CharArray) -> T): T? {
                return block("pass".toCharArray())
            }
        }
        val sender = GmailSmtpMailSender(credentialProvider = credentialProvider)
        val outgoing = OutgoingMail(
            operationId = "op-1",
            accountId = account.accountId,
            from = account.email,
            to = listOf("to@example.com"),
            subject = "hi",
            body = "body",
        )

        // Verify SendMailError.Attachment is returned when attachment openStream throws IOException
        val failingAttachment = OutgoingAttachment("a.txt", "text/plain", 4L) {
            throw IOException("unreadable")
        }
        val result = sender.send(account, outgoing.copy(attachments = listOf(failingAttachment)))
        assertEquals(SendMailResult.Failed(SendMailError.Attachment), result)
    }

    @Test
    fun smtpSenderReturnsSentWhenCancelledAfterSmtpAccepted() = runTest(dispatcher) {
        val credentialProvider = object : SmtpCredentialProvider {
            override suspend fun <T> withCredential(accountId: String, block: suspend (CharArray) -> T): T? {
                return block("pass".toCharArray())
            }
        }
        val imapClient = mockk<GmailImapClient>(relaxed = true)
        lateinit var childJob: kotlinx.coroutines.Job
        val sender = GmailSmtpMailSender(
            credentialProvider = credentialProvider,
            imapClient = imapClient,
            smtpSubmitOverride = { _, _, _, _, _ ->
                childJob.cancel()
            },
        )
        val outgoing = OutgoingMail(
            operationId = "op-post-smtp-cancel",
            accountId = account.accountId,
            from = account.email,
            to = listOf("to@example.com"),
            subject = "hi",
            body = "body",
        )

        var result: SendMailResult? = null
        childJob = launch {
            result = sender.send(account, outgoing)
        }
        childJob.join()
        assertEquals(SendMailResult.Sent, result)
        coVerify(exactly = 1) { imapClient.deleteRemoteDraft(account.email, any(), outgoing.operationId) }
    }

    @Test
    fun smtpSenderRethrowsCancellationWhenCancelledBeforeSmtpAccepted() = runTest(dispatcher) {
        val credentialProvider = object : SmtpCredentialProvider {
            override suspend fun <T> withCredential(accountId: String, block: suspend (CharArray) -> T): T? {
                return block("pass".toCharArray())
            }
        }
        val sender = GmailSmtpMailSender(
            credentialProvider = credentialProvider,
            smtpSubmitOverride = { _, _, _, _, _ ->
                throw CancellationException("cancelled before SMTP accept")
            },
        )
        val outgoing = OutgoingMail(
            operationId = "op-pre-smtp-cancel",
            accountId = account.accountId,
            from = account.email,
            to = listOf("to@example.com"),
            subject = "hi",
            body = "body",
        )

        var caught: Throwable? = null
        try {
            sender.send(account, outgoing)
        } catch (error: CancellationException) {
            caught = error
        }

        assertTrue(caught is CancellationException)
        assertEquals("cancelled before SMTP accept", caught?.message)
    }

    @Test
    fun leavingComposeBeforeAutosaveKeepsTheLastEdit() = runTest(dispatcher) {
        val drafts = mockk<DraftRepository>(relaxed = true)
        every { drafts.observeDraft("quick-exit") } returns flowOf(null)
        val vm = createViewModel(drafts = drafts, draftId = "quick-exit")

        vm.updateBody("last words")
        vm.flushPendingSave()
        vm.viewModelScope.cancel()
        advanceTimeBy(1_000)
        runCurrent()

        coVerify(exactly = 1) { drafts.saveDraft(match { it.body == "last words" }) }
    }

    @Test
    fun blankComposeWithoutRowAcceptsTypingAndDoesNotSaveWhileBlank() = runTest(dispatcher) {
        val drafts = mockk<DraftRepository>(relaxed = true)
        every { drafts.observeDraft("missing-id") } returns flowOf(null)
        val vm = createViewModel(drafts = drafts, draftId = "missing-id")

        vm.updateSubject("x")
        vm.updateSubject("")
        advanceTimeBy(500)
        runCurrent()

        coVerify(exactly = 0) { drafts.saveDraft(any()) }
        coVerify(exactly = 0) { drafts.deleteDraft(any()) }

        vm.updateBody("hello")
        advanceTimeBy(500)
        runCurrent()

        coVerify(exactly = 1) { drafts.saveDraft(match { it.draftId == "missing-id" && it.body == "hello" }) }
        verify(exactly = 1) { RemoteDraftSyncWorker.enqueue(any(), "missing-id") }
    }

    @Test
    fun clearingExistingDraftDeletesRowAndCancelsRemoteDraftSync() = runTest(dispatcher) {
        val existing = MailDraft(
            draftId = "draft-1",
            accountId = account.accountId,
            subject = "Hello",
            status = DraftStatus.DRAFT,
        )
        val drafts = mockk<DraftRepository>(relaxed = true)
        every { drafts.observeDraft("draft-1") } returns flowOf(existing)
        val vm = createViewModel(drafts = drafts, draftId = "draft-1")
        runCurrent()

        vm.updateSubject("")
        advanceTimeBy(500)
        runCurrent()

        verify(atLeast = 1) { RemoteDraftSyncWorker.cancel(any(), "draft-1") }
        coVerify(exactly = 1) { drafts.deleteDraft("draft-1") }
    }

    @Test
    fun clearingNonDraftStatusNeverDeletesRow() = runTest(dispatcher) {
        for (status in listOf(DraftStatus.QUEUED, DraftStatus.FAILED, DraftStatus.UNCERTAIN)) {
            val existing = MailDraft(
                draftId = "draft-${status.name}",
                accountId = account.accountId,
                subject = "Hello",
                status = status,
            )
            val drafts = mockk<DraftRepository>(relaxed = true)
            every { drafts.observeDraft(existing.draftId) } returns flowOf(existing)
            val vm = createViewModel(drafts = drafts, draftId = existing.draftId)
            runCurrent()

            vm.updateSubject("")
            advanceTimeBy(500)
            runCurrent()

            coVerify(exactly = 0) { drafts.deleteDraft(existing.draftId) }
        }
    }
}
