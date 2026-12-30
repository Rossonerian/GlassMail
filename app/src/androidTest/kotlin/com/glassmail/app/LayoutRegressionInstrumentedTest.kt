package com.glassmail.app

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.glassmail.domain.mail.MailAccount
import com.glassmail.domain.mail.MailMessage
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Walks the real app over the debug mailbox in light mode, with large text, and at tablet width.
 * It is skipped when any other account is connected, so it never touches or captures real mail.
 * Pass `-e shots true` to save screenshots to the app's cache folder.
 */
@RunWith(AndroidJUnit4::class)
class LayoutRegressionInstrumentedTest {
    private val graph = ApplicationProvider.getApplicationContext<GlassMailApplication>().graph
    private lateinit var savedAppearance: AppearanceSettings

    /** The density the app is laid out with, which the tablet test changes. */
    @Volatile private var appDensity = 1f

    @Before
    fun useDebugMailboxOnly() {
        savedAppearance = graph.appearancePreferences.read()
        val accounts = runBlocking { graph.mailRepository.observeAccounts().first() }
        assumeTrue("Only the debug mailbox may be connected", accounts.all { it.accountId == DEBUG_ACCOUNT_ID })
        runBlocking { graph.mailRepository.seedDebugMailbox(100) }
    }

    @After
    fun restoreAppearance() = graph.appearancePreferences.write(savedAppearance)

    @Test fun lightTheme() = walk("light", ThemeChoice.LIGHT)

    @Test fun darkThemeWithLargeText() = walk("large-text", ThemeChoice.DARK, fontScale = 2f)

    @Test
    fun tabletWidthShowsListAndMessageSideBySide() = launch(ThemeChoice.LIGHT, widthDp = 900) { scenario ->
        await(scenario, "empty detail pane") { it.text("Select a message") != null }
        click(scenario) { it.row() }
        await(scenario, "both panes") { it.row() != null && it.described("Archive") != null && it.text("Select a message") == null }
        shot("tablet-reader")
        listOf("Inbox", "Search", "Drafts", "Settings", "Compose email").forEach { assertTarget(scenario, it) }
    }

    @Test
    fun htmlMailIsQuotedAsTextInReplies() {
        val account = MailAccount(DEBUG_ACCOUNT_ID, "debug@glassmail.local", "IDLE")
        val message = MailMessage(
            "m", null, "Ada Lovelace <ada@example.com>", "Hi", "", "<style>p{color:red}</style><p>Hello <b>there</b></p>",
            html = true, sentAtEpochMillis = null, unread = false, starred = false, labels = emptyList(),
        )
        val reply = replyDraft(message, account, all = false)
        assertEquals(listOf("ada@example.com"), reply.to)
        assertTrue(reply.body, reply.body.endsWith("\nHello there"))
    }

    private fun walk(name: String, theme: ThemeChoice, fontScale: Float = 1f) = launch(theme, fontScale) { scenario ->
        await(scenario, "inbox rows") { it.row() != null }
        listOf("Filter mail", "Switch account", "Inbox", "Search", "Drafts", "Settings", "Compose email").forEach { assertTarget(scenario, it) }
        shot("$name-inbox")

        click(scenario) { it.described("Settings") }
        await(scenario, "settings") { it.text("Accounts") != null }
        shot("$name-settings")

        click(scenario) { it.described("Drafts") }
        await(scenario, "drafts") { it.text("No drafts") != null }

        click(scenario) { it.described("Inbox") }
        await(scenario, "inbox again") { it.row() != null }
        click(scenario) { it.row() }
        await(scenario, "reader") { it.described("Archive") != null && it.described("Back") != null }
        listOf("Back", "Archive", "Trash", "More").forEach { assertTarget(scenario, it) }
        shot("$name-reader")

        click(scenario) { it.described("Back") }
        click(scenario) { it.described("Compose email") }
        await(scenario, "compose") { it.text("Send") != null }
        assertTarget(scenario, "Attach")
        shot("$name-compose")
    }

    private fun launch(
        theme: ThemeChoice,
        fontScale: Float = 1f,
        widthDp: Int? = null,
        block: (ActivityScenario<ComponentActivity>) -> Unit,
    ) {
        graph.appearancePreferences.write(savedAppearance.copy(theme = theme, blockScreenshots = false, selectedAccountId = DEBUG_ACCOUNT_ID))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.enableEdgeToEdge()
                activity.setContent {
                    val screen = LocalDensity.current
                    val density = widthDp?.let { activity.window.decorView.width.takeIf { px -> px > 0 }?.div(it.toFloat()) }
                        ?: widthDp?.let { activity.resources.displayMetrics.widthPixels / it.toFloat() }
                        ?: screen.density
                    CompositionLocalProvider(LocalDensity provides Density(density, fontScale).also { appDensity = density }) { GlassMailApp(graph) }
                }
            }
            block(scenario)
        }
    }

    private fun assertTarget(scenario: ActivityScenario<ComponentActivity>, label: String) {
        val node = nodes(scenario).described(label)
        assertNotNull("Missing control: $label", node)
        val density = appDensity
        val bounds = node!!.touchBoundsInRoot
        assertTrue("$label is ${bounds.width / density} x ${bounds.height / density} dp", bounds.width / density >= 47.5f && bounds.height / density >= 47.5f)
    }

    private fun click(scenario: ActivityScenario<ComponentActivity>, pick: (List<SemanticsNode>) -> SemanticsNode?) {
        await(scenario, "control to click") { pick(it) != null }
        val node = pick(nodes(scenario))!!
        scenario.onActivity { assertNotNull(node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()) }
    }

    private fun await(scenario: ActivityScenario<ComponentActivity>, what: String, condition: (List<SemanticsNode>) -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition(nodes(scenario))) return
            SystemClock.sleep(100)
        }
        assertTrue("Timed out waiting for $what", condition(nodes(scenario)))
    }

    private fun nodes(scenario: ActivityScenario<ComponentActivity>): List<SemanticsNode> {
        var found = emptyList<SemanticsNode>()
        scenario.onActivity { activity ->
            found = roots(activity.window.decorView).flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
        }
        return found
    }

    private fun roots(view: View): List<ViewRootForTest> =
        listOfNotNull(view as? ViewRootForTest) +
            ((view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { roots(group.getChildAt(it)) } } ?: emptyList())

    private fun List<SemanticsNode>.text(value: String) =
        firstOrNull { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == value } == true }

    private fun List<SemanticsNode>.described(value: String) =
        firstOrNull { node -> node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == value || it.startsWith("$value, ") } == true }

    private fun List<SemanticsNode>.row() = firstOrNull { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.contains(", from ") } == true && node.boundsInRoot.top > 300f
    }

    private fun shot(name: String) {
        if (InstrumentationRegistry.getArguments().getString("shots") != "true") return
        SystemClock.sleep(900)
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        val folder = File(graph.context.cacheDir, "layout-shots").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val DEBUG_ACCOUNT_ID = "debug-fixture"
    }
}
