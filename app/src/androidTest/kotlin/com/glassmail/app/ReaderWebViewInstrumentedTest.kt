package com.glassmail.app

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class ReaderWebViewInstrumentedTest {

    @Test
    fun htmlMessageBody_shortAndTallEmailsSizeWithout420dpLockAndKeepJsDisabled() {
        val shortHtml = "<p>Hi team,</p><p>Looks good to me.</p>"
        val tallHtml = (1..50).joinToString("") {
            "<p>Paragraph $it: GlassMail reader layout verification with enough text to wrap across multiple lines inside the message card.</p>"
        }

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        item {
                            HtmlMessageBody(
                                html = shortHtml,
                                textColor = Color.BLACK,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        item {
                            HtmlMessageBody(
                                html = tallHtml,
                                textColor = Color.BLACK,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            val density = ApplicationProvider.getApplicationContext<Context>().resources.displayMetrics.density
            val minExpectedShortPx = (40f * density).toInt()
            val maxExpectedShortPx = (260f * density).toInt()
            val minExpectedTallPx = (700f * density).toInt()
            val locked420Px = (420f * density).toInt()

            var shortHeightPx = 0
            var tallHeightPx = 0
            var shortContentHeight = 0
            var tallContentHeight = 0
            var tallCanScrollVertically = true
            var webViewCount = 0
            var jsEnabled = true
            var blockNetworkLoads = false
            var loadsImagesAutomatically = false
            var allowFileAccess = true
            var allowContentAccess = true
            var domStorageEnabled = true

            waitUntil(
                timeoutMs = 15_000,
                diagnostic = {
                    "webViewCount=$webViewCount shortHeightPx=$shortHeightPx (contentHeight=$shortContentHeight) " +
                        "tallHeightPx=$tallHeightPx (contentHeight=$tallContentHeight) density=$density " +
                        "expectedShort=[$minExpectedShortPx..$maxExpectedShortPx] minTall=$minExpectedTallPx"
                },
            ) {
                var ready = false
                scenario.onActivity { activity ->
                    val webViews = findWebViews(activity.window.decorView)
                    webViewCount = webViews.size
                    if (webViews.size >= 2) {
                        shortHeightPx = webViews[0].height
                        tallHeightPx = webViews[1].height
                        shortContentHeight = webViews[0].contentHeight
                        tallContentHeight = webViews[1].contentHeight
                        tallCanScrollVertically = webViews[1].canScrollVertically(1)
                        val wv = webViews[1]
                        jsEnabled = wv.settings.javaScriptEnabled
                        blockNetworkLoads = wv.settings.blockNetworkLoads
                        loadsImagesAutomatically = wv.settings.loadsImagesAutomatically
                        allowFileAccess = wv.settings.allowFileAccess
                        allowContentAccess = wv.settings.allowContentAccess
                        domStorageEnabled = wv.settings.domStorageEnabled
                        ready = shortHeightPx in minExpectedShortPx..maxExpectedShortPx &&
                            tallHeightPx >= minExpectedTallPx &&
                            !tallCanScrollVertically
                    }
                }
                ready
            }

            assertTrue(
                "Expected short email height ($shortHeightPx px) to stay well below 420dp ($locked420Px px)",
                shortHeightPx in minExpectedShortPx..maxExpectedShortPx &&
                    shortHeightPx < locked420Px - (100f * density).toInt(),
            )
            assertTrue(
                "Expected tall email height ($tallHeightPx px) to exceed 700dp ($minExpectedTallPx px) and short height ($shortHeightPx px)",
                tallHeightPx >= minExpectedTallPx && tallHeightPx > shortHeightPx * 2,
            )
            assertFalse("Tall email WebView should not require internal vertical scrolling (no clipping)", tallCanScrollVertically)
            assertFalse("JS must stay disabled", jsEnabled)
            assertTrue("Network loads must stay blocked", blockNetworkLoads)
            assertTrue("Inline raster images must be enabled", loadsImagesAutomatically)
            assertFalse(allowFileAccess)
            assertFalse(allowContentAccess)
            assertFalse(domStorageEnabled)
        }
    }

    @Test
    fun htmlMessageBody_rendersInlineDataImageAndBlocksRemoteNetworkImage() {
        val serverSocket = ServerSocket(0)
        val remoteConnectionAttempted = AtomicBoolean(false)
        val acceptThread = Thread {
            runCatching {
                serverSocket.accept().use {
                    remoteConnectionAttempted.set(true)
                }
            }
        }.apply { isDaemon = true; start() }

        val bluePngBase64 = createSolidPngBase64(width = 240, height = 240, color = Color.BLUE)
        val inlineHtml = """<img src="data:image/png;base64,$bluePngBase64" alt="inline">"""
        val remoteHtml = """<img src="https://127.0.0.1:${serverSocket.localPort}/remote.png" alt="remote">"""

        try {
            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            item {
                                HtmlMessageBody(
                                    html = inlineHtml,
                                    textColor = Color.BLACK,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            item {
                                HtmlMessageBody(
                                    html = remoteHtml,
                                    textColor = Color.BLACK,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }

                val density = ApplicationProvider.getApplicationContext<Context>().resources.displayMetrics.density
                val minInlinePx = (220f * density).toInt()
                var inlineHeightPx = 0
                var remoteHeightPx = 0

                waitUntil(timeoutMs = 15_000) {
                    var ready = false
                    scenario.onActivity { activity ->
                        val webViews = findWebViews(activity.window.decorView)
                        if (webViews.size >= 2) {
                            inlineHeightPx = webViews[0].height
                            remoteHeightPx = webViews[1].height
                            ready = inlineHeightPx >= minInlinePx && remoteHeightPx > 0
                        }
                    }
                    ready
                }

                assertTrue(
                    "Expected inline 240dp data:image/png to size WebView >= 220dp ($minInlinePx px), got $inlineHeightPx px",
                    inlineHeightPx >= minInlinePx,
                )
                assertTrue(
                    "Expected blocked remote image WebView ($remoteHeightPx px) to stay smaller than inline image ($inlineHeightPx px)",
                    remoteHeightPx < inlineHeightPx,
                )

                var bluePixelCount = 0
                waitUntil(timeoutMs = 10_000) {
                    bluePixelCount = countBluePixelsInFirstWebView(scenario)
                    bluePixelCount > 0
                }
                assertTrue("Expected inline data:image/png blue pixels to be rendered, found $bluePixelCount", bluePixelCount > 0)
                assertFalse("Remote network image must never open a socket", remoteConnectionAttempted.get())
            }
        } finally {
            runCatching { serverSocket.close() }
            acceptThread.interrupt()
        }
    }

    @Test
    fun stripTrackingPixels_sanitizesSvgMetaAndUnsafeDataUrisWithoutCorruptingProse() {
        val raw = """
            <meta http-equiv="refresh" content="0;url=https://evil.example">
            <svg onload="alert(1)"><circle r="5"/></svg>
            <p>See metadata:report and odata:etag</p>
            <img src='data:image/png+xml,bad'>
            <a href=data:text/html,bad>bad</a>
            <div style="background:url(data:image/svg+xml,bad)">css</div>
            <img src="data:image/png;base64,AAAA" width="40" height="40">
        """.trimIndent()

        val (cleaned, trackerCount) = stripTrackingPixels(raw)
        assertEquals(0, trackerCount)
        assertTrue(cleaned.contains("See metadata:report and odata:etag"))
        assertFalse(cleaned.contains("<meta", ignoreCase = true))
        assertFalse(cleaned.contains("<svg", ignoreCase = true))
        assertFalse(cleaned.contains("data:image/png+xml", ignoreCase = true))
        assertFalse(cleaned.contains("data:text/html", ignoreCase = true))
        assertFalse(cleaned.contains("data:image/svg+xml", ignoreCase = true))
        assertTrue(cleaned.contains("data:image/png;base64,AAAA"))
    }

    @Test
    fun openMailLink_filtersSchemesStrictly() {
        val launched = mutableListOf<Intent>()
        val recordingContext = object : ContextWrapper(ApplicationProvider.getApplicationContext()) {
            override fun startActivity(intent: Intent) {
                launched.add(intent)
            }
        }

        assertFalse(openMailLink(recordingContext, Uri.parse("javascript:alert(1)")))
        assertFalse(openMailLink(recordingContext, Uri.parse("file:///etc/passwd")))
        assertFalse(openMailLink(recordingContext, Uri.parse("content://com.glassmail.app/secret")))
        assertFalse(openMailLink(recordingContext, Uri.parse("intent://scan/#Intent;end")))
        assertFalse(openMailLink(recordingContext, Uri.parse("data:text/html,<script>alert(1)</script>")))
        assertEquals(0, launched.size)

        assertTrue(openMailLink(recordingContext, Uri.parse("https://example.com/path")))
        assertTrue(openMailLink(recordingContext, Uri.parse("mailto:user@example.com")))
        assertTrue(openMailLink(recordingContext, Uri.parse("tel:+15550100")))
        assertEquals(3, launched.size)
    }

    private fun countBluePixelsInFirstWebView(scenario: ActivityScenario<ComponentActivity>): Int {
        var bitmap: Bitmap? = null
        var window: android.view.Window? = null
        val rect = Rect()
        scenario.onActivity { activity ->
            val wv = findWebViews(activity.window.decorView).firstOrNull() ?: return@onActivity
            if (wv.width <= 0 || wv.height <= 0) return@onActivity
            val loc = IntArray(2)
            wv.getLocationInWindow(loc)
            rect.set(loc[0], loc[1], loc[0] + wv.width, loc[1] + wv.height)
            bitmap = Bitmap.createBitmap(wv.width, wv.height, Bitmap.Config.ARGB_8888)
            window = activity.window
        }
        val targetBitmap = bitmap ?: return 0
        val targetWindow = window ?: return 0
        val latch = CountDownLatch(1)
        val resultCode = AtomicInteger(-1)
        PixelCopy.request(
            targetWindow,
            rect,
            targetBitmap,
            { code ->
                resultCode.set(code)
                latch.countDown()
            },
            Handler(Looper.getMainLooper()),
        )
        latch.await(5, TimeUnit.SECONDS)
        if (resultCode.get() != PixelCopy.SUCCESS) {
            targetBitmap.recycle()
            return 0
        }
        var blueCount = 0
        val stepX = (targetBitmap.width / 16).coerceAtLeast(1)
        val stepY = (targetBitmap.height / 16).coerceAtLeast(1)
        for (y in 0 until targetBitmap.height step stepY) {
            for (x in 0 until targetBitmap.width step stepX) {
                val pixel = targetBitmap.getPixel(x, y)
                if (Color.blue(pixel) > 200 && Color.red(pixel) < 50 && Color.green(pixel) < 50) {
                    blueCount++
                }
            }
        }
        targetBitmap.recycle()
        return blueCount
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

    private fun createSolidPngBase64(width: Int, height: Int, color: Int): String {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun findWebViews(view: View?): List<WebView> {
        if (view == null) return emptyList()
        if (view is WebView) return listOf(view)
        if (view !is ViewGroup) return emptyList()
        val result = mutableListOf<WebView>()
        for (i in 0 until view.childCount) {
            result += findWebViews(view.getChildAt(i))
        }
        return result
    }
}
