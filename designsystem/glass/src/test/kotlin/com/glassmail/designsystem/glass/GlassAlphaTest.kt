package com.glassmail.designsystem.glass

import org.junit.Assert.assertEquals
import org.junit.Test

class GlassAlphaTest {
    @Test
    fun reduceTransparencyForcesNearOpaque() {
        assertEquals(0.98f, resolveGlassAlpha(GlassQuality.FULL, samplingEnabled = true, reduceTransparency = true, materialOpacity = 0.40f), 0.0001f)
        assertEquals(0.99f, resolveGlassAlpha(GlassQuality.FULL, samplingEnabled = true, reduceTransparency = true, materialOpacity = 0.99f), 0.0001f)
    }

    @Test
    fun disabledSamplingUsesAtLeast094() {
        assertEquals(0.94f, resolveGlassAlpha(GlassQuality.FULL, samplingEnabled = false, reduceTransparency = false, materialOpacity = 0.50f), 0.0001f)
        assertEquals(0.96f, resolveGlassAlpha(GlassQuality.BALANCED, samplingEnabled = false, reduceTransparency = false, materialOpacity = 0.96f), 0.0001f)
    }

    @Test
    fun tierFloorsAreEnforcedAndNeverBelowMaterialOpacity() {
        assertEquals(0.90f, resolveGlassAlpha(GlassQuality.OFF, samplingEnabled = true, reduceTransparency = false, materialOpacity = 0.40f), 0.0001f)
        assertEquals(0.80f, resolveGlassAlpha(GlassQuality.LIGHT, samplingEnabled = true, reduceTransparency = false, materialOpacity = 0.40f), 0.0001f)
        assertEquals(0.62f, resolveGlassAlpha(GlassQuality.BALANCED, samplingEnabled = true, reduceTransparency = false, materialOpacity = 0.40f), 0.0001f)
        assertEquals(0.52f, resolveGlassAlpha(GlassQuality.FULL, samplingEnabled = true, reduceTransparency = false, materialOpacity = 0.40f), 0.0001f)
        assertEquals(0.85f, resolveGlassAlpha(GlassQuality.BALANCED, samplingEnabled = true, reduceTransparency = false, materialOpacity = 0.85f), 0.0001f)
    }
}
