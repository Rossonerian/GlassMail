@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.glassmail.app

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.glassmail.core.model.MailSyncResult
import com.glassmail.core.security.CredentialStore
import com.glassmail.designsystem.AmbientCanvas
import com.glassmail.designsystem.GlassMailPalette
import com.glassmail.designsystem.GlassMailTheme
import com.glassmail.designsystem.MorphingDock
import com.glassmail.designsystem.glass.BackdropProvider
import com.glassmail.designsystem.glass.GlassPreferences
import com.glassmail.designsystem.glass.GlassQuality
import com.glassmail.designsystem.glass.LocalBackdropSource
import com.glassmail.designsystem.glass.LocalGlassPreferences
import com.glassmail.designsystem.glass.rememberGlassBackdrop
import com.glassmail.domain.mail.AccountSyncSummary
import com.glassmail.domain.mail.DraftRepository
import com.glassmail.domain.mail.MailAccount
import com.glassmail.domain.mail.MailCategory
import com.glassmail.domain.mail.MailDraft
import com.glassmail.domain.mail.MailListItem
import com.glassmail.domain.mail.MailMessage
import com.glassmail.domain.mail.MailMutation
import com.glassmail.domain.mail.MailRepository
import com.glassmail.sync.AccountSyncScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class InboxRedesignInstrumentedTest {

    @Test
    fun inboxRedesign_rendersTimeGroupsDeliveryChipSenderBadgesAndPromotionsNavigation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "test_prefs_${System.nanoTime()}"
        val preferences = AppearancePreferences(
            object : ContextWrapper(context) {
                override fun getSharedPreferences(name: String?, mode: Int) =
                    context.getSharedPreferences(prefsName, mode)
            },
        ).apply {
            write(AppearanceSettings(selectedAccountId = "acc-1"))
        }

        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val eveningTs = today.atTime(19, 30).atZone(zone).toInstant().toEpochMilli()
        val afternoonTs = today.atTime(14, 15).atZone(zone).toInstant().toEpochMilli()
        val olderTs = today.minusDays(10).atTime(9, 45).atZone(zone).toInstant().toEpochMilli()

        val primaryMessages = listOf(
            MailListItem(
                messageId = "m-order",
                threadId = "t-order",
                sender = "ShopHub <shipping@shophub.example>",
                subject = "Your order #9021 has shipped",
                preview = "Expected by Tue, Jan 14 via express courier",
                sentAtEpochMillis = eveningTs,
                unread = true,
                starred = false,
                labels = listOf("Orders"),
                hasAttachment = false,
                category = MailCategory.PRIMARY,
            ),
            MailListItem(
                messageId = "m-security",
                threadId = "t-security",
                sender = "Google <no-reply@accounts.google.com>",
                subject = "Security alert for your account",
                preview = "New sign-in detected on Pixel 9a",
                sentAtEpochMillis = afternoonTs,
                unread = false,
                starred = true,
                labels = emptyList(),
                hasAttachment = true,
                category = MailCategory.PRIMARY,
            ),
            MailListItem(
                messageId = "m-photo",
                threadId = "t-photo",
                sender = "Google Photos <noreply@photos.google.com>",
                subject = "Shared 8 photos from Kyoto",
                preview = "Tap to view the new album",
                sentAtEpochMillis = olderTs,
                unread = false,
                starred = false,
                labels = emptyList(),
                hasAttachment = false,
                category = MailCategory.PRIMARY,
            ),
        )

        val promoMessages = listOf(
            MailListItem(
                messageId = "p-1",
                threadId = "tp-1",
                sender = "Acme Audio <deals@acme.example>",
                subject = "Weekend Flash Sale — 40% off",
                preview = "Limited time studio deals",
                sentAtEpochMillis = eveningTs,
                unread = true,
                starred = false,
                labels = emptyList(),
                hasAttachment = false,
                category = MailCategory.PROMOTIONS,
            ),
            MailListItem(
                messageId = "p-2",
                threadId = "tp-2",
                sender = "BookClub <news@bookclub.example>",
                subject = "December picks",
                preview = "Fresh releases inside",
                sentAtEpochMillis = afternoonTs,
                unread = true,
                starred = false,
                labels = emptyList(),
                hasAttachment = false,
                category = MailCategory.PROMOTIONS,
            ),
        )

        val fakeRepo = FakeInboxMailRepository(
            account = MailAccount("acc-1", "tester@glassmail.app", "READY"),
            messagesByCategory = mapOf(
                MailCategory.PRIMARY to primaryMessages,
                MailCategory.PROMOTIONS to promoMessages,
            ),
            unreadByCategory = mapOf(MailCategory.PROMOTIONS to 2, MailCategory.PRIMARY to 1),
        )

        val vm = AppViewModel(
            context = context,
            repository = fakeRepo,
            syncScheduler = AccountSyncScheduler(context),
            appearancePreferences = preferences,
            draftRepository = FakeDraftRepository(),
            credentialStore = FakeCredentialStore(),
        )

        var composeClicks = 0
        var openedMessageId: String? = null
        var selectedTab = -1
        val density = context.resources.displayMetrics.density

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    var dockTab by remember { mutableIntStateOf(0) }
                    var collapse by remember { mutableFloatStateOf(0f) }
                    var searchExpanded by remember { mutableStateOf(false) }
                    val listState = rememberLazyListState()
                    val searchListState = rememberLazyListState()

                    GlassMailTheme(dark = true, ambient = GlassMailPalette.Priority) {
                        CompositionLocalProvider(LocalGlassPreferences provides GlassPreferences()) {
                            AmbientCanvas(GlassMailPalette.Priority, dark = true) {
                                val backdrop = rememberGlassBackdrop()
                                CompositionLocalProvider(LocalBackdropSource provides backdrop) {
                                    Box(Modifier.fillMaxSize()) {
                                        BackdropProvider(backdrop = backdrop, modifier = Modifier.fillMaxSize()) {
                                            InboxScreen(
                                                vm = vm,
                                                account = MailAccount("acc-1", "tester@glassmail.app", "READY"),
                                                quality = GlassQuality.LIGHT,
                                                open = { openedMessageId = it },
                                                openPalette = {},
                                                onDockCollapseChanged = { collapse = it },
                                                listState = listState,
                                                searchListState = searchListState,
                                                searchExpanded = searchExpanded,
                                                onSearchExpandedChange = { searchExpanded = it },
                                            )
                                        }
                                        MorphingDock(
                                            selectedIndex = dockTab,
                                            quality = GlassQuality.LIGHT,
                                            onSelect = {
                                                dockTab = it
                                                selectedTab = it
                                            },
                                            onCompose = { composeClicks++ },
                                            collapseFraction = { collapse },
                                            backdropSource = backdrop,
                                            modifier = Modifier.align(Alignment.BottomCenter),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Wait for Promotions summary card + time-grouped Primary messages
            waitUntil(10_000, { "Waiting for Primary inbox redesign nodes" }) {
                val nodes = collectMergedNodes(scenario)
                hasText(nodes, "2 new") &&
                    hasText(nodes, "This evening") &&
                    hasText(nodes, "Afternoon") &&
                    hasText(nodes, "Older")
            }

            val nodes = collectMergedNodes(scenario)
            assertNotNull(findByText(nodes, "Acme Audio: Weekend Flash Sale — 40% off"))
            assertNotNull(findByText(nodes, "Tue"))
            assertNotNull(findByText(nodes, "14"))
            assertNotNull(findByContentDescription(nodes, "Has attachment"))
            assertNotNull(findByText(nodes, "S"))
            assertNotNull(findByText(nodes, "G"))
            assertNotNull(findByText(nodes, "GP"))

            // Verify MorphingDock + Compose FAB touch targets >= 48dp
            val inboxTab = findByContentDescription(nodes, "Inbox")
            val settingsTab = findByContentDescription(nodes, "Settings")
            val composeFab = findByContentDescription(nodes, "Compose email")
            assertNotNull(inboxTab)
            assertNotNull(settingsTab)
            assertNotNull(composeFab)
            assertEquals(true, inboxTab!!.config.getOrNull(SemanticsProperties.Selected))
            assertTrue("Inbox width < 48dp", inboxTab.boundsInRoot.width / density >= 47.5f)
            assertTrue("Inbox height < 48dp", inboxTab.boundsInRoot.height / density >= 47.5f)
            assertTrue("Settings width < 48dp", settingsTab!!.boundsInRoot.width / density >= 47.5f)
            assertTrue("Settings height < 48dp", settingsTab.boundsInRoot.height / density >= 47.5f)
            assertTrue("Compose FAB width < 48dp", composeFab!!.boundsInRoot.width / density >= 47.5f)
            assertTrue("Compose FAB height < 48dp", composeFab.boundsInRoot.height / density >= 47.5f)

            // Click Compose FAB & Settings tab
            clickNode(scenario, composeFab)
            clickNode(scenario, settingsTab)
            waitUntil(5_000) { composeClicks == 1 && selectedTab == 1 }

            // Click Stacked Promotions card -> switches to Promotions category
            val promoNode = findByText(collectMergedNodes(scenario), "2 new")!!
            clickNode(scenario, promoNode)
            waitUntil(8_000, { "Waiting for Promotions category messages" }) {
                val updated = collectMergedNodes(scenario)
                hasText(updated, "Weekend Flash Sale — 40% off") &&
                    findByText(updated, "2 new") == null
            }

            // Click Promotions row -> invokes open(messageId)
            val promoRow = findByText(collectMergedNodes(scenario), "Weekend Flash Sale — 40% off")!!
            clickNode(scenario, promoRow)
            waitUntil(5_000) { openedMessageId == "p-1" }
        }
    }

    @Test
    fun morphingDock_preservesTouchTargetsWhenCollapsed() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val density = context.resources.displayMetrics.density
        var composeClicks = 0
        var settingsClicks = 0

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    val collapse by remember { mutableFloatStateOf(1f) }
                    GlassMailTheme(dark = false, ambient = GlassMailPalette.Priority) {
                        CompositionLocalProvider(LocalGlassPreferences provides GlassPreferences()) {
                            val backdrop = rememberGlassBackdrop()
                            CompositionLocalProvider(LocalBackdropSource provides backdrop) {
                                Box(Modifier.fillMaxSize()) {
                                    MorphingDock(
                                        selectedIndex = 0,
                                        quality = GlassQuality.LIGHT,
                                        onSelect = { if (it == 1) settingsClicks++ },
                                        onCompose = { composeClicks++ },
                                        collapseFraction = { collapse },
                                        backdropSource = backdrop,
                                        modifier = Modifier.align(Alignment.BottomCenter),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            waitUntil(8_000) {
                val nodes = collectMergedNodes(scenario)
                val inbox = findByContentDescription(nodes, "Inbox")
                val settings = findByContentDescription(nodes, "Settings")
                val fab = findByContentDescription(nodes, "Compose email")
                inbox != null && settings != null && fab != null &&
                    fab.boundsInRoot.width / density in 47.5f..50.5f
            }

            val nodes = collectMergedNodes(scenario)
            val inbox = findByContentDescription(nodes, "Inbox")!!
            val settings = findByContentDescription(nodes, "Settings")!!
            val fab = findByContentDescription(nodes, "Compose email")!!

            assertTrue(inbox.boundsInRoot.width / density >= 47.5f)
            assertTrue(inbox.boundsInRoot.height / density >= 47.5f)
            assertTrue(settings.boundsInRoot.width / density >= 47.5f)
            assertTrue(settings.boundsInRoot.height / density >= 47.5f)
            assertTrue(fab.boundsInRoot.width / density >= 47.5f)
            assertTrue(fab.boundsInRoot.height / density >= 47.5f)
            // Collapsed pill and Compose FAB must not overlap
            assertTrue(settings.boundsInRoot.right <= fab.boundsInRoot.left + 1f)

            clickNode(scenario, settings)
            clickNode(scenario, fab)
            waitUntil(5_000) { settingsClicks == 1 && composeClicks == 1 }
            assertNull(findByText(collectMergedNodes(scenario), "Inbox"))
        }
    }

    private fun collectMergedNodes(scenario: ActivityScenario<ComponentActivity>): List<SemanticsNode> {
        var result = emptyList<SemanticsNode>()
        scenario.onActivity { activity ->
            val roots = findComposeRoots(activity.window.decorView)
            result = roots.flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
        }
        return result
    }

    private fun clickNode(scenario: ActivityScenario<ComponentActivity>, node: SemanticsNode) {
        scenario.onActivity {
            val action = node.config.getOrNull(SemanticsActions.OnClick)
            assertNotNull("Node missing OnClick action", action)
            action!!.action?.invoke()
        }
    }

    private fun hasText(nodes: List<SemanticsNode>, expected: String): Boolean =
        findByText(nodes, expected) != null

    private fun findByText(nodes: List<SemanticsNode>, expected: String): SemanticsNode? =
        nodes.firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == expected } == true
        }

    private fun findByContentDescription(nodes: List<SemanticsNode>, expected: String): SemanticsNode? =
        nodes.firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == expected } == true
        }

    private fun findComposeRoots(view: View?): List<ViewRootForTest> {
        if (view == null) return emptyList()
        val roots = mutableListOf<ViewRootForTest>()
        if (view is ViewRootForTest) roots += view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                roots += findComposeRoots(view.getChildAt(i))
            }
        }
        return roots
    }

    private fun waitUntil(timeoutMs: Long, diagnostic: () -> String = { "" }, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            if (condition()) return
            SystemClock.sleep(100)
        }
        assertTrue("Condition not met within ${timeoutMs}ms: ${diagnostic()}", condition())
    }
}

private class FakeInboxMailRepository(
    account: MailAccount,
    messagesByCategory: Map<String, List<MailListItem>>,
    unreadByCategory: Map<String, Int>,
) : MailRepository {
    private val accountsFlow = MutableStateFlow(listOf(account))
    private val inboxFlows = messagesByCategory.mapValues { MutableStateFlow(it.value) }
    private val unreadFlow = MutableStateFlow(unreadByCategory)

    override fun observeAccounts(): Flow<List<MailAccount>> = accountsFlow
    override fun observeAccount(accountId: String): Flow<AccountSyncSummary?> = flowOf(null)
    override fun observeInbox(accountId: String): Flow<List<MailListItem>> =
        inboxFlows[MailCategory.PRIMARY] ?: flowOf(emptyList())

    override fun observeInbox(accountId: String, category: String): Flow<List<MailListItem>> =
        inboxFlows[category] ?: flowOf(emptyList())

    override fun observeCategoryUnreadCounts(accountId: String): Flow<Map<String, Int>> = unreadFlow
    override fun search(accountId: String, query: String): Flow<List<MailListItem>> =
        observeInbox(accountId).map { list ->
            list.filter {
                it.subject.contains(query, ignoreCase = true) ||
                    it.sender.contains(query, ignoreCase = true)
            }
        }

    override fun observeMessage(messageId: String): Flow<MailMessage?> = flowOf(null)
    override fun observeThread(messageId: String): Flow<List<MailMessage>> = flowOf(emptyList())
    override suspend fun createAccount(accountId: String, email: String, syncState: String) = Unit
    override suspend fun removeAccount(accountId: String) = Unit
    override suspend fun synchronize(accountId: String): MailSyncResult = MailSyncResult.Success(0, false)
    override suspend fun applyMutation(mutation: MailMutation) = Unit
    override suspend fun seedDebugMailbox(count: Int) = Unit
    override suspend fun clearDebugMailbox() = Unit
    override suspend fun loadMessageBody(messageId: String): Result<MailMessage> =
        Result.failure(UnsupportedOperationException())
}

private class FakeDraftRepository : DraftRepository {
    override fun observeDrafts(accountId: String): Flow<List<MailDraft>> = flowOf(emptyList())
    override fun observeDraft(draftId: String): Flow<MailDraft?> = flowOf(null)
    override suspend fun saveDraft(draft: MailDraft) = Unit
    override suspend fun deleteDraft(draftId: String) = Unit
}

private class FakeCredentialStore : CredentialStore {
    override suspend fun store(accountId: String, credential: CharArray) = Unit
    override suspend fun <T> withCredential(accountId: String, block: suspend (CharArray) -> T): T? = null
    override suspend fun delete(accountId: String) = Unit
}
