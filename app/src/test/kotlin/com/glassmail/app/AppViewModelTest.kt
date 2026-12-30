package com.glassmail.app

import android.content.Context
import androidx.lifecycle.ViewModelStore
import com.glassmail.core.imap.ImapException
import com.glassmail.core.model.MailSyncError
import com.glassmail.core.model.MailSyncResult
import com.glassmail.core.security.CredentialStore
import com.glassmail.domain.mail.DraftRepository
import com.glassmail.domain.mail.DraftStatus
import com.glassmail.domain.mail.MailAccount
import com.glassmail.domain.mail.MailCategory
import com.glassmail.domain.mail.MailDraft
import com.glassmail.domain.mail.MailListItem
import com.glassmail.domain.mail.MailMessage
import com.glassmail.domain.mail.MailMutation
import com.glassmail.domain.mail.isBlankContent
import kotlinx.coroutines.flow.flowOf
import com.glassmail.domain.mail.OlderMailResult
import com.glassmail.domain.mail.MailRepository
import com.glassmail.sync.AccountSyncScheduler
import com.glassmail.sync.IdleServiceController
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModelTest {
    private lateinit var viewModel: AppViewModel
    private val viewModelStore = ViewModelStore()
    private val context: Context = mockk(relaxed = true)
    private val repository: MailRepository = mockk(relaxed = true)
    private val syncScheduler: AccountSyncScheduler = mockk(relaxed = true)
    private val appearancePreferences: AppearancePreferences = mockk(relaxed = true)
    private val draftRepository: DraftRepository = mockk(relaxed = true)
    private val credentialStore: CredentialStore = mockk(relaxed = true)
    private val testDispatcher = StandardTestDispatcher()
    private val accountsFlow = MutableStateFlow(listOf(MailAccount("account1", "test@test.com", "READY")))

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        mockkObject(IdleServiceController)
        every { IdleServiceController.start(any()) } returns Unit
        every { appearancePreferences.read() } returns AppearanceSettings(selectedAccountId = "account1")
        every { repository.observeAccounts() } returns accountsFlow
        coEvery { repository.loadMessageBody(any()) } returns Result.failure(IllegalStateException("offline"))
        viewModel = AppViewModel(
            context = context,
            repository = repository,
            syncScheduler = syncScheduler,
            appearancePreferences = appearancePreferences,
            draftRepository = draftRepository,
            credentialStore = credentialStore,
        )
        viewModelStore.put("test", viewModel)
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        Dispatchers.resetMain()
        unmockkObject(IdleServiceController)
    }

    @Test
    fun `older mail exposes loading suppresses duplicate request and becomes exhausted`() = runTest(testDispatcher) {
        val response = CompletableDeferred<OlderMailResult>()
        var requests = 0
        coEvery { repository.loadOlder("account1") } coAnswers { requests++; response.await() }
        val first = viewModel.loadOlder("account1")
        runCurrent()
        assertEquals(true, viewModel.olderMail.value["account1"]?.isLoading)
        viewModel.loadOlder("account1")
        runCurrent()
        assertEquals(1, requests)
        response.complete(OlderMailResult.Success(2, hasMoreOlder = false))
        first.join()
        assertEquals(OlderMailUiState(hasMoreOlder = false), viewModel.olderMail.value["account1"])
    }

    @Test
    fun `cache setting change during older request clears stale exhausted result`() = runTest(testDispatcher) {
        val response = CompletableDeferred<OlderMailResult>()
        coEvery { repository.loadOlder("account1") } coAnswers { response.await() }
        val request = viewModel.loadOlder("account1")
        runCurrent()
        viewModel.updateCacheSettings { it.copy(offlineMessageCount = 500) }.join()
        response.complete(OlderMailResult.Success(0, hasMoreOlder = false, cacheLimitReached = true))
        request.join()
        assertEquals(OlderMailUiState(), viewModel.olderMail.value["account1"])
    }

    @Test
    fun `failed older mail remains retryable and cancellation clears loading`() = runTest(testDispatcher) {
        coEvery { repository.loadOlder("account1") } returns OlderMailResult.Failure(com.glassmail.core.model.MailSyncError.Network)
        viewModel.loadOlder("account1").join()
        assertEquals(OlderMailUiState(failed = true), viewModel.olderMail.value["account1"])
        val response = CompletableDeferred<OlderMailResult>()
        coEvery { repository.loadOlder("account1") } coAnswers { response.await() }
        val request = viewModel.loadOlder("account1")
        runCurrent()
        assertEquals(true, viewModel.olderMail.value["account1"]?.isLoading)
        request.cancel()
        request.join()
        assertEquals(OlderMailUiState(failed = true), viewModel.olderMail.value["account1"])
    }

    @Test
    fun `removeAccount delegates all cleanup to repository entry point`() = runTest(testDispatcher) {
        advanceUntilIdle()

        viewModel.removeAccount()
        advanceUntilIdle()

        verify(exactly = 0) { syncScheduler.cancel(any()) }
        coVerify(exactly = 1) { repository.removeAccount("account1") }
        verify(exactly = 0) { IdleServiceController.start(any()) }
    }

    @Test
    fun `clear invokes repository clearDebugMailbox`() = runTest(testDispatcher) {
        advanceUntilIdle()

        viewModel.clear()
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.clearDebugMailbox() }
    }

    @Test
    fun `setSearchQuery exposes loading then debounced results and clears blank query`() = runTest(testDispatcher) {
        val result = MailListItem(
            messageId = "message1",
            threadId = null,
            sender = "sender@test.com",
            subject = "hello",
            preview = "matching message",
            sentAtEpochMillis = 1L,
            unread = true,
            starred = false,
            labels = emptyList(),
            hasAttachment = false,
        )
        every { repository.search("account1", "hello") } returns MutableStateFlow(listOf(result))
        // These states use WhileSubscribed; keep a collector alive for the test.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.searchUiState.collect()
        }
        runCurrent()
        assertEquals(SearchUiState(), viewModel.searchUiState.value)

        viewModel.setSearchQuery("hello")
        runCurrent()
        assertEquals(SearchUiState(query = "hello", isLoading = true), viewModel.searchUiState.value)
        advanceTimeBy(249)
        runCurrent()
        verify(exactly = 0) { repository.search(any(), any()) }

        advanceTimeBy(1)
        runCurrent()
        verify(exactly = 1) { repository.search("account1", "hello") }
        assertEquals(SearchUiState(query = "hello", messages = listOf(result)), viewModel.searchUiState.value)

        viewModel.setSearchQuery("")
        runCurrent()
        assertEquals(SearchUiState(), viewModel.searchUiState.value)
        advanceTimeBy(250)
        runCurrent()
        verify(exactly = 1) { repository.search(any(), any()) }
    }

    @Test
    fun `searchUiState clears results and loading on whitespace blank query`() = runTest(testDispatcher) {
        advanceUntilIdle()
        viewModel.setSearchQuery("   ")
        runCurrent()
        advanceTimeBy(250)
        runCurrent()
        assertEquals(SearchUiState(), viewModel.searchUiState.value)
        verify(exactly = 0) { repository.search(any(), any()) }
    }

    @Test
    fun `refresh resets isRefreshing even if repository synchronize throws`() = runTest(testDispatcher) {
        coEvery { repository.synchronize("account1") } throws IllegalStateException("Network failed")
        advanceUntilIdle()

        viewModel.refresh()
        advanceUntilIdle()

        assertEquals(false, viewModel.isRefreshing.value)
        coVerify(exactly = 1) { repository.synchronize("account1") }
    }

    @Test
    fun `updateCredential verifies first stores original credential once and wipes input`() = runTest(testDispatcher) {
        var storedCredential: CharArray? = null
        coEvery { repository.verifyCredential("account1", any()) } returns Result.success(Unit)
        coEvery { credentialStore.store("account1", any()) } coAnswers {
            // Copy at call time because production wipes the caller's array afterward.
            storedCredential = secondArg<CharArray>().copyOf()
        }
        coEvery { repository.synchronize("account1") } returns MailSyncResult.Success(0, false)
        advanceUntilIdle()
        val password = charArrayOf('p', 'a', 's', 's')

        viewModel.updateCredential("account1", password)
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.verifyCredential("account1", any()) }
        coVerify(exactly = 1) { credentialStore.store("account1", any()) }
        coVerify(exactly = 1) { repository.synchronize("account1") }
        coVerifyOrder {
            repository.verifyCredential("account1", any())
            credentialStore.store("account1", any())
            repository.synchronize("account1")
        }
        assertEquals(CredentialUpdateState.Saved, viewModel.credentialUpdateState.value)
        assertArrayEquals(charArrayOf('p', 'a', 's', 's'), storedCredential)
        assertArrayEquals(CharArray(4), password)
    }

    @Test
    fun `updateCredential never stores rejected or offline credential and wipes input`() = runTest(testDispatcher) {
        advanceUntilIdle()
        coEvery { repository.verifyCredential("account1", any()) } returns Result.failure(ImapException.Authentication())
        val rejected = charArrayOf('b', 'a', 'd')

        viewModel.updateCredential("account1", rejected)
        advanceUntilIdle()

        coVerify(exactly = 0) { credentialStore.store(any(), any()) }
        assertEquals(CredentialUpdateState.Rejected, viewModel.credentialUpdateState.value)
        assertArrayEquals(CharArray(3), rejected)

        coEvery { repository.verifyCredential("account1", any()) } returns Result.failure(ImapException.Transport(java.io.IOException("offline")))
        val offline = charArrayOf('o', 'f', 'f')

        viewModel.updateCredential("account1", offline)
        advanceUntilIdle()

        coVerify(exactly = 0) { credentialStore.store(any(), any()) }
        assertEquals(CredentialUpdateState.Offline, viewModel.credentialUpdateState.value)
        assertArrayEquals(CharArray(3), offline)
    }
    @Test fun `inbox archive submits every cached member once atomically with remote thread identity`() = runTest(testDispatcher) {
        advanceUntilIdle()
        val submitted = mutableListOf<List<MailMutation>>()
        coEvery { repository.applyMutations(any()) } coAnswers { submitted.add(firstArg()) }
        val item = MailListItem("gmail:account1:1", "123", "sender", "subject", "", 1, true, true, emptyList(), false,
            threadMessageIds = listOf("gmail:account1:1", "gmail:account1:2", "gmail:account1:1"))
        viewModel.mutation(item, "archive").join()
        assertEquals(1, submitted.size)
        assertEquals(listOf(
            MailMutation.Archive("account1", "gmail:account1:1", "account1:INBOX", "123"),
            MailMutation.Archive("account1", "gmail:account1:2", "account1:INBOX", "123"),
        ), submitted.single())
        assertEquals(listOf("gmail:account1:1", "gmail:account1:2"), viewModel.undoableRemoval.value?.messageIds)
        assertEquals("archive", viewModel.undoableRemoval.value?.type)
        coVerify(exactly = 0) { repository.applyMutation(any()) }
    }

    @Test fun `mixed starred reader conversation unstars all members using the displayed aggregate`() = runTest(testDispatcher) {
        val first = MailMessage("gmail:account1:1", "123", "s", "subject", "", "cached", false, 1, false, true, emptyList())
        val second = first.copy(messageId = "gmail:account1:2", starred = false)
        every { repository.observeMessage(first.messageId) } returns flowOf(first)
        every { repository.observeThread(first.messageId) } returns flowOf(listOf(first, second))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.readerUiState.collect() }
        viewModel.selectReaderMessage(first.messageId)
        runCurrent()
        val submitted = mutableListOf<List<MailMutation>>()
        coEvery { repository.applyMutations(any()) } coAnswers { submitted.add(firstArg()) }
        viewModel.threadMutation(listOf(first.messageId, second.messageId), "star").join()
        assertEquals(listOf(
            MailMutation.Star("account1", first.messageId, "account1:INBOX", false, "123"),
            MailMutation.Star("account1", second.messageId, "account1:INBOX", false, "123"),
        ), submitted.single())
    }

    @Test fun `opening unread cached message enqueues offline read but background body fetch does not`() = runTest(testDispatcher) {
        advanceUntilIdle()
        val message = MailMessage("gmail:account1:1", "123", "s", "subject", "", "cached", false, 1, true, false, emptyList())
        val current = MutableStateFlow(message)
        every { repository.observeMessage(message.messageId) } returns current
        val sent = mutableListOf<MailMutation>()
        coEvery { repository.applyMutation(any()) } coAnswers {
            sent.add(firstArg())
            current.value = current.value.copy(unread = false)
        }
        viewModel.loadMessageBody(message.messageId).join()
        assertEquals(emptyList<MailMutation>(), sent)
        viewModel.selectReaderMessage(message.messageId)
        runCurrent()
        assertEquals(
            listOf(MailMutation.MarkRead("account1", message.messageId, null, true, "123")),
            sent,
        )
        viewModel.openReaderMessage(message.messageId)
        runCurrent()
        assertEquals(1, sent.size)
    }

    @Test fun `failed actions flow follows selected account and unified view`() = runTest(testDispatcher) {
        val a = MutableStateFlow(2)
        val b = MutableStateFlow(1)
        every { repository.observeFailedMutationCount("account1") } returns a
        every { repository.observeFailedMutationCount("account2") } returns b
        accountsFlow.value = accountsFlow.value + MailAccount("account2", "other@example.com", "READY")
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.failedMutations.collect() }
        runCurrent()
        assertEquals(mapOf("account1" to 2), viewModel.failedMutations.value)
        viewModel.selectAccount("account2")
        runCurrent()
        assertEquals(mapOf("account2" to 1), viewModel.failedMutations.value)
        viewModel.setUnifiedInbox(true)
        runCurrent()
        assertEquals(mapOf("account1" to 2, "account2" to 1), viewModel.failedMutations.value)
        a.value = 0
        runCurrent()
        assertEquals(mapOf("account2" to 1), viewModel.failedMutations.value)
    }

    @Test fun `system labels are skipped while user labels with spaces remain visible`() {
        val labels = listOf("\\Important", "\\Inbox", "\\Seen", "\\Flagged", "\\Sent", "\\Draft", "STARRED", "Important", "Project Alpha", "Work")
        assertEquals("Project Alpha", labels.firstOrNull(::isUserLabelChip))
    }

    @Test fun `mutation and threadMutation populate undoableRemoval for archive and delete and undoRemoval reports failure`() = runTest(testDispatcher) {
        advanceUntilIdle()
        val id = "gmail:account1:1"
        viewModel.threadMutation(listOf(id), "archive").join()
        assertEquals(listOf(id), viewModel.undoableRemoval.value?.messageIds)
        assertEquals("archive", viewModel.undoableRemoval.value?.type)

        viewModel.dismissUndoRemoval(viewModel.undoableRemoval.value!!.actionId)
        assertEquals(null, viewModel.undoableRemoval.value)

        viewModel.threadMutation(listOf(id), "delete").join()
        assertEquals(listOf(id), viewModel.undoableRemoval.value?.messageIds)
        assertEquals("delete", viewModel.undoableRemoval.value?.type)

        coEvery { repository.undoPendingRemovals(listOf(id)) } returns false
        viewModel.undoRemoval(viewModel.undoableRemoval.value!!.actionId).join()
        coVerify(exactly = 1) { repository.undoPendingRemovals(listOf(id)) }
        assertEquals(null, viewModel.undoableRemoval.value)
        assertEquals("Too late to undo", viewModel.oneShotMessage.value)
        viewModel.consumeOneShotMessage()
        assertEquals(null, viewModel.oneShotMessage.value)

        val item = MailListItem(id, "123", "sender", "subject", "", 1, true, false, emptyList(), false)
        viewModel.mutation(item, "delete").join()
        assertEquals(listOf(id), viewModel.undoableRemoval.value?.messageIds)
        assertEquals("delete", viewModel.undoableRemoval.value?.type)
    }

    @Test fun `saveDraft ignores new blank drafts deletes existing DRAFT row and never deletes non-DRAFT rows`() = runTest(testDispatcher) {
        mockkObject(RemoteDraftSyncWorker.Companion)
        try {
            every { RemoteDraftSyncWorker.cancel(any(), any()) } returns Unit
            every { RemoteDraftSyncWorker.enqueue(any(), any()) } returns Unit

            val blankNew = MailDraft(draftId = "d-new", accountId = "account1")
            assertEquals(true, blankNew.isBlankContent())
            every { draftRepository.observeDraft("d-new") } returns flowOf(null)
            viewModel.saveDraft(blankNew).join()
            coVerify(exactly = 0) { draftRepository.saveDraft(any()) }
            coVerify(exactly = 0) { draftRepository.deleteDraft("d-new") }
            verify(exactly = 0) { RemoteDraftSyncWorker.enqueue(any(), "d-new") }

            val existingDraft = MailDraft(draftId = "d-existing", accountId = "account1", body = "old", status = DraftStatus.DRAFT)
            every { draftRepository.observeDraft("d-existing") } returns flowOf(existingDraft)
            viewModel.saveDraft(MailDraft(draftId = "d-existing", accountId = "account1")).join()
            verify(exactly = 1) { RemoteDraftSyncWorker.cancel(any(), "d-existing") }
            coVerify(exactly = 1) { draftRepository.deleteDraft("d-existing") }

            for (protectedStatus in listOf(DraftStatus.QUEUED, DraftStatus.SENDING, DraftStatus.FAILED, DraftStatus.UNCERTAIN, DraftStatus.SENT)) {
                val protectedId = "d-${protectedStatus.name}"
                every { draftRepository.observeDraft(protectedId) } returns flowOf(
                    MailDraft(draftId = protectedId, accountId = "account1", status = protectedStatus),
                )
                viewModel.saveDraft(MailDraft(draftId = protectedId, accountId = "account1")).join()
                coVerify(exactly = 0) { draftRepository.deleteDraft(protectedId) }
            }

            val replySeed = MailDraft(draftId = "d-reply", accountId = "account1", to = listOf("a@b.com"), body = "\n> quoted")
            assertEquals(false, replySeed.isBlankContent())
            viewModel.saveDraft(replySeed).join()
            coVerify(exactly = 1) { draftRepository.saveDraft(replySeed) }
            verify(exactly = 1) { RemoteDraftSyncWorker.enqueue(any(), "d-reply") }
        } finally {
            unmockkObject(RemoteDraftSyncWorker.Companion)
        }
    }

    @Test
    fun `inboxUiState populates promotionsSummary in primary and clears on empty or non primary category`() = runTest(testDispatcher) {
        val primaryMsg = MailListItem("p1", null, "Alice <alice@test.com>", "Hello", "Preview", 200L, true, false, emptyList(), false, MailCategory.PRIMARY)
        val promo1 = MailListItem("pr1", null, "Acme <deals@acme.com>", "50% off", "Weekend deals", 300L, true, false, emptyList(), false, MailCategory.PROMOTIONS)
        val promo2 = MailListItem("pr2", null, "Shop <news@shop.com>", "New arrivals", "See what's new", 250L, false, false, emptyList(), false, MailCategory.PROMOTIONS)
        val promosFlow = MutableStateFlow(listOf(promo1, promo2))
        val unreadCountsFlow = MutableStateFlow(mapOf(MailCategory.PRIMARY to 3, MailCategory.PROMOTIONS to 4))

        every { repository.observeInbox("account1", MailCategory.PRIMARY) } returns flowOf(listOf(primaryMsg))
        every { repository.observeInbox("account1", MailCategory.PROMOTIONS) } returns promosFlow
        every { repository.observeInbox("account1", MailCategory.UPDATES) } returns flowOf(emptyList())
        every { repository.observeCategoryUnreadCounts("account1") } returns unreadCountsFlow

        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.inboxUiState.collect() }
        runCurrent()

        assertEquals(
            mapOf(MailCategory.PRIMARY to 3, MailCategory.PROMOTIONS to 4),
            viewModel.inboxUiState.value.unreadByCategory,
        )
        assertEquals(
            PromotionsSummary(
                unreadCount = 4,
                totalCount = 2,
                latestSender = "Acme <deals@acme.com>",
                latestSubject = "50% off",
                latestPreview = "Weekend deals",
            ),
            viewModel.inboxUiState.value.promotionsSummary,
        )

        unreadCountsFlow.value = emptyMap()
        runCurrent()
        assertEquals(1, viewModel.inboxUiState.value.promotionsSummary?.unreadCount)

        unreadCountsFlow.value = mapOf(MailCategory.PRIMARY to 2, MailCategory.PROMOTIONS to 4)
        viewModel.selectCategory(MailCategory.PROMOTIONS)
        runCurrent()
        assertEquals(null, viewModel.inboxUiState.value.promotionsSummary)
        assertEquals(2, viewModel.inboxUiState.value.unreadByCategory[MailCategory.PRIMARY])

        viewModel.selectCategory(MailCategory.PRIMARY)
        promosFlow.value = emptyList()
        runCurrent()
        assertEquals(null, viewModel.inboxUiState.value.promotionsSummary)
    }

    @Test
    fun `inboxUiState computes unified promotionsSummary across accounts`() = runTest(testDispatcher) {
        val promo1 = MailListItem("pr1", null, "Store A", "Flash sale", "Today only", 500L, true, false, emptyList(), false, MailCategory.PROMOTIONS)
        val promo2 = MailListItem("pr2", null, "Store B", "Clearance", "Save 30%", 400L, true, false, emptyList(), false, MailCategory.PROMOTIONS)
        accountsFlow.value = listOf(
            MailAccount("account1", "one@test.com", "READY"),
            MailAccount("account2", "two@test.com", "READY"),
        )
        every { repository.observeUnifiedInbox(listOf("account1", "account2"), MailCategory.PRIMARY) } returns flowOf(emptyList())
        every { repository.observeUnifiedInbox(listOf("account1", "account2"), MailCategory.PROMOTIONS) } returns flowOf(listOf(promo1, promo2))
        every { repository.observeUnifiedCategoryUnreadCounts(listOf("account1", "account2")) } returns flowOf(mapOf(MailCategory.PROMOTIONS to 2))

        viewModel.setUnifiedInbox(true)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.inboxUiState.collect() }
        runCurrent()

        assertEquals(
            PromotionsSummary(
                unreadCount = 2,
                totalCount = 2,
                latestSender = "Store A",
                latestSubject = "Flash sale",
                latestPreview = "Today only",
            ),
            viewModel.inboxUiState.value.promotionsSummary,
        )
    }

    @Test
    fun `refreshError is set on failure and cleared on success`() = runTest(testDispatcher) {
        coEvery { repository.synchronize("account1") } returns MailSyncResult.Failure(MailSyncError.Network)
        advanceUntilIdle()

        viewModel.refresh()
        advanceUntilIdle()
        assertEquals(MailSyncError.Network, viewModel.refreshError.value)

        coEvery { repository.synchronize("account1") } returns MailSyncResult.Success(1, false)
        viewModel.refresh()
        advanceUntilIdle()
        assertEquals(null, viewModel.refreshError.value)
    }

    @Test
    fun `readerUiState maps loading ready notFound and clears previous message on id switch`() = runTest(testDispatcher) {
        val msg1 = MailMessage("gmail:account1:1", "t1", "a@test.com", "First", "", "body1", false, 100L, false, false, emptyList())
        val msg2Flow = MutableStateFlow<MailMessage?>(null)
        val thread2Flow = MutableStateFlow<List<MailMessage>>(emptyList())
        val delayedMsg2 = kotlinx.coroutines.flow.flow<MailMessage?> {
            kotlinx.coroutines.delay(500)
            emit(null)
        }
        val delayedThread2 = kotlinx.coroutines.flow.flow<List<MailMessage>> {
            kotlinx.coroutines.delay(500)
            emit(emptyList())
        }

        every { repository.observeMessage("gmail:account1:1") } returns flowOf(msg1)
        every { repository.observeThread("gmail:account1:1") } returns flowOf(listOf(msg1))
        every { repository.observeMessage("gmail:account1:missing") } returns delayedMsg2
        every { repository.observeThread("gmail:account1:missing") } returns delayedThread2

        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.readerUiState.collect() }
        runCurrent()
        assertEquals(ReaderStatus.Loading, viewModel.readerUiState.value.status)

        viewModel.selectReaderMessage("gmail:account1:1")
        runCurrent()
        assertEquals(ReaderStatus.Ready, viewModel.readerUiState.value.status)
        assertEquals("gmail:account1:1", viewModel.readerUiState.value.selected?.messageId)

        // Switching to a new id must immediately reset to Loading without flashing msg1.
        viewModel.selectReaderMessage("gmail:account1:missing")
        runCurrent()
        assertEquals(ReaderStatus.Loading, viewModel.readerUiState.value.status)
        assertEquals(null, viewModel.readerUiState.value.selected)
        assertEquals(emptyList<MailMessage>(), viewModel.readerUiState.value.thread)

        advanceTimeBy(500)
        runCurrent()
        assertEquals(ReaderStatus.NotFound, viewModel.readerUiState.value.status)
    }

    @Test
    fun `markThreadUnread clears active reader selection and emits unread mutation without re-reading`() = runTest(testDispatcher) {
        val msg = MailMessage("gmail:account1:1", "t1", "a@test.com", "First", "", "body1", false, 100L, false, false, emptyList())
        every { repository.observeMessage(msg.messageId) } returns flowOf(msg)
        every { repository.observeThread(msg.messageId) } returns flowOf(listOf(msg))
        val submitted = mutableListOf<List<MailMutation>>()
        coEvery { repository.applyMutations(any()) } coAnswers { submitted.add(firstArg()) }

        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.readerUiState.collect() }
        viewModel.selectReaderMessage(msg.messageId)
        runCurrent()
        assertEquals(ReaderStatus.Ready, viewModel.readerUiState.value.status)

        viewModel.markThreadUnread(listOf(msg.messageId)).join()
        runCurrent()

        assertEquals(
            listOf(listOf(MailMutation.MarkRead("account1", msg.messageId, "account1:INBOX", false, "t1"))),
            submitted,
        )
        assertEquals(ReaderStatus.Loading, viewModel.readerUiState.value.status)
        assertEquals(null, viewModel.readerUiState.value.selected)
        coVerify(exactly = 0) { repository.applyMutation(match { it is MailMutation.MarkRead && it.read }) }
    }

}
