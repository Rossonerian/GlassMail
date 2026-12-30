package com.glassmail.designsystem.glass

import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import java.util.concurrent.atomic.AtomicLong

/** One shared recorded background and its live window position. */
class BackdropSource(
    val layer: GraphicsLayer? = null,
    providerOffsetInWindow: Offset = Offset.Zero,
) {
    private val offsetState = mutableStateOf(providerOffsetInWindow)
    private val recordedFrameCount = AtomicLong(0)

    val providerOffsetInWindow: Offset get() = offsetState.value

    /** Diagnostic count; reading it does not participate in Compose invalidation. */
    val recaptureCount: Long get() = recordedFrameCount.get()

    internal fun updateProviderOffset(offset: Offset) {
        if (offsetState.value != offset) offsetState.value = offset
    }

    internal fun recordFrame() {
        val count = recordedFrameCount.incrementAndGet()
        if (Log.isLoggable(BACKDROP_LOG_TAG, Log.DEBUG)) {
            Log.d(BACKDROP_LOG_TAG, "backdrop recorded frame=$count")
        }
    }
}

private const val BACKDROP_LOG_TAG = "GlassBackdrop"

val LocalBackdropSource = staticCompositionLocalOf { BackdropSource() }

/** Identifies the layer currently being recorded so only self-sampling is disabled. */
val LocalBackdropCaptureSource = staticCompositionLocalOf<BackdropSource?> { null }

/** Holds the active screen's [BackdropSource] for root-level overlays (dock, palette). */
class ActiveBackdropHost {
    var source: BackdropSource by mutableStateOf(BackdropSource())

    /** Open sheets; navigation chrome drawn above the screens hides while this is not zero. */
    var modalCount by mutableStateOf(0)
        internal set
}

/** Call from a sheet drawn inside a screen so the dock above that screen does not cover it. */
@Composable
fun HideNavigationWhileShown() {
    val host = LocalActiveBackdropHost.current ?: return
    DisposableEffect(host) {
        host.modalCount++
        onDispose { host.modalCount-- }
    }
}

val LocalActiveBackdropHost = staticCompositionLocalOf<ActiveBackdropHost?> { null }

/**
 * Allocates the per-screen capture. Pass the returned object to both [BackdropProvider]
 * and any glass layers drawn above it. The same GraphicsLayer is shared by every sampler.
 */
@Composable
fun rememberGlassBackdrop(): BackdropSource {
    val layer = rememberGraphicsLayer()
    return remember(layer) { BackdropSource(layer) }
}

/** Records only this provider's content. Glass samplers must be placed in a sibling layer. */
@Composable
fun BackdropProvider(
    backdrop: BackdropSource,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val layer = requireNotNull(backdrop.layer) { "BackdropProvider requires a GraphicsLayer" }
    Box(
        modifier = modifier
            .onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInWindow()
                backdrop.updateProviderOffset(Offset(bounds.left, bounds.top))
            }
            .drawWithContent {
                layer.record { this@drawWithContent.drawContent() }
                backdrop.recordFrame()
                drawLayer(layer)
            },
    ) {
        CompositionLocalProvider(
            LocalBackdropSource provides backdrop,
            LocalBackdropCaptureSource provides backdrop,
        ) {
            content()
        }
    }
}

/** Records [content] into a per-screen backdrop and renders [overlay] as a sibling above it. */
@Composable
fun GlassScaffold(
    active: Boolean,
    modifier: Modifier = Modifier,
    overlay: @Composable BoxScope.() -> Unit,
    content: @Composable () -> Unit,
) {
    val backdrop = rememberGlassBackdrop()
    val host = LocalActiveBackdropHost.current
    if (active && host != null) {
        SideEffect {
            if (host.source !== backdrop) {
                host.source = backdrop
            }
        }
    }
    Box(modifier = modifier.fillMaxSize()) {
        BackdropProvider(
            backdrop = backdrop,
            modifier = Modifier.fillMaxSize(),
            content = content,
        )
        CompositionLocalProvider(LocalBackdropSource provides backdrop) {
            overlay()
        }
    }
}

/** Compatibility wrapper for screens that do not need to pass the source to a sibling. */
@Composable
fun GlassProvider(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        content()
        return
    }
    val backdrop = rememberGlassBackdrop()
    BackdropProvider(backdrop = backdrop, modifier = modifier, content = content)
}
