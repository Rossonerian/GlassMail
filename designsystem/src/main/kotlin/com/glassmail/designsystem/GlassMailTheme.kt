package com.glassmail.designsystem

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class AmbientPalette(val first: Color, val second: Color)

object GlassMailPalette {
    data class Ramp(private val colors: List<Color>) {
        operator fun get(shade: Int): Color {
            val index = when {
                shade <= 50 -> 0
                shade < 200 -> 1
                shade >= 950 -> 10
                else -> (shade / 100).coerceIn(2, 9)
            }
            return colors[index.coerceIn(0, colors.lastIndex)]
        }
    }

    private fun ramp(vararg hex: Long) = Ramp(hex.map { Color(it.toInt()) })

    val lightText = ramp(0xFFF7F8F9, 0xFFECEFF2, 0xFFD8DDE3, 0xFFB9C1CB, 0xFF98A2B0, 0xFF7C8796, 0xFF667080, 0xFF4D5663, 0xFF353D48, 0xFF1F252E, 0xFF12161C)
    val lightBackground = ramp(0xFFF6F7F8, 0xFFEDF0F2, 0xFFDDE2E7, 0xFFC6CED6, 0xFFA8B2BD, 0xFF8792A1, 0xFF6B7686, 0xFF525C6B, 0xFF3A4350, 0xFF232A35, 0xFF0D1015)
    val lightPrimary = ramp(0xFFF0F7F6, 0xFFDBEBE9, 0xFFB7D7D3, 0xFF5CBDB4, 0xFF479890, 0xFF2A837B, 0xFF17756D, 0xFF0E6B63, 0xFF0B564F, 0xFF083E39, 0xFF06211E)
    val lightSecondary = ramp(0xFFF2F5F7, 0xFFE0E7EC, 0xFFC2D0DA, 0xFF9FB4C2, 0xFF7D97A9, 0xFF617E91, 0xFF4E687A, 0xFF3E5363, 0xFF2E3F4C, 0xFF1F2B35, 0xFF121A21)
    val lightAccent = ramp(0xFFF2F5F7, 0xFFE0E7EC, 0xFFC2D0DA, 0xFF9FB4C2, 0xFF7D97A9, 0xFF617E91, 0xFF4E687A, 0xFF3E5363, 0xFF2E3F4C, 0xFF1F2B35, 0xFF121A21)

    val darkText = ramp(0xFF12161C, 0xFF1F252E, 0xFF353D48, 0xFF4D5663, 0xFF667080, 0xFF7C8796, 0xFF98A2B0, 0xFFB9C1CB, 0xFFD8DDE3, 0xFFECEFF2, 0xFFF7F8F9)
    val darkBackground = ramp(0xFF0D1015, 0xFF232A35, 0xFF3A4350, 0xFF525C6B, 0xFF6B7686, 0xFF8792A1, 0xFFA8B2BD, 0xFFC6CED6, 0xFFDDE2E7, 0xFFEDF0F2, 0xFFF6F7F8)
    val darkPrimary = ramp(0xFF06211E, 0xFF083E39, 0xFF0B564F, 0xFF0E6B63, 0xFF17756D, 0xFF2A837B, 0xFF479890, 0xFF5CBDB4, 0xFFB7D7D3, 0xFFDBEBE9, 0xFFF0F7F6)
    val darkSecondary = ramp(0xFF121A21, 0xFF1F2B35, 0xFF2E3F4C, 0xFF3E5363, 0xFF4E687A, 0xFF617E91, 0xFF7D97A9, 0xFF9FB4C2, 0xFFC2D0DA, 0xFFE0E7EC, 0xFFF2F5F7)
    val darkAccent = ramp(0xFF121A21, 0xFF1F2B35, 0xFF2E3F4C, 0xFF3E5363, 0xFF4E687A, 0xFF617E91, 0xFF7D97A9, 0xFF9FB4C2, 0xFFC2D0DA, 0xFFE0E7EC, 0xFFF2F5F7)

    val DarkBase get() = darkBackground[50]
    val DarkSurface get() = darkBackground[100]
    val DarkVariant get() = darkBackground[200]
    val LightBase get() = lightBackground[50]
    val LightSurface get() = lightBackground[100]
    val LightVariant get() = lightBackground[200]

    val Priority = AmbientPalette(Color(0xFF4E93A3), Color(0xFF33647E))
    val Updates = AmbientPalette(Color(0xFF7C9B72), Color(0xFF5A7A50))
    val Newsletters = AmbientPalette(Color(0xFF8A9B6E), Color(0xFF5F7048))
    val Personal = AmbientPalette(Color(0xFFC2A878), Color(0xFF96805A))
    val Work = AmbientPalette(Color(0xFF7D97A9), Color(0xFF4E687A))
    val Promotions = AmbientPalette(Color(0xFFC08A6E), Color(0xFF96654E))
    val Reminders = AmbientPalette(Color(0xFFA3A86E), Color(0xFF7A7E48))

    // Porcelain & Ink semantic tokens — single source of truth; interactive accents are AA on their canvas.
    val canvasLight = Color(0xFFF6F7F8)
    val canvasDark = Color(0xFF0D1015)
    val ambientGlowPrimaryLight = Color(0xFFDBEBE9)
    val ambientGlowPrimaryDark = Color(0xFF14332F)
    val ambientGlowSecondaryLight = Color(0xFFE0E7EC)
    val ambientGlowSecondaryDark = Color(0xFF1F2B35)
    val rowSurfaceUnreadLight = Color(0xFFFFFFFF)
    val rowSurfaceUnreadDark = Color(0xFF161C26)
    val rowSurfaceReadLight = Color(0xFFF0F2F4)
    val rowSurfaceReadDark = Color(0xFF0D1015)
    val rowDividerLight = Color(0xFFE3E7EB)
    val rowDividerDark = Color(0xFF222B36)
    val glassSurfaceFillLight = Color(0xFFF8F9FA)
    val glassSurfaceFillDark = Color(0xFF171D27)
    val glassSurfaceElevatedLight = Color(0xFFFFFFFF)
    val glassSurfaceElevatedDark = Color(0xFF1B222C)
    val glassSpecularTopRimLight = Color(0xFFFFFFFF)
    val glassSpecularTopRimDark = Color(0xFFE6ECF2)
    val glassRimTintLight = Color(0xFFB9C1CB)
    val glassRimTintDark = Color(0xFF98A2B0)
    val glassShadowLight = Color(0xFF1A2027)
    val glassShadowDark = Color(0xFF000000)
    val textPrimaryLight = Color(0xFF171A1F)
    val textPrimaryDark = Color(0xFFE9EDF2)
    val textSecondaryLight = Color(0xFF454C55)
    val textSecondaryDark = Color(0xFFB4BDC9)
    val textMutedLight = Color(0xFF5F6877)
    val textMutedDark = Color(0xFF8792A1)
    val interactivePrimaryLight = Color(0xFF0E6B63)
    val interactivePrimaryDark = Color(0xFF5CBDB4)
    val onInteractivePrimaryLight = Color(0xFFF3F8F7)
    val onInteractivePrimaryDark = Color(0xFF06211E)
    val interactiveAccentLight = Color(0xFF33647E)
    val interactiveAccentDark = Color(0xFF7FC9C2)
    val activeChipFillLight = Color(0xFFDBEBE9)
    val activeChipFillDark = Color(0xFF14332F)
    val activeChipTextLight = Color(0xFF0B3D39)
    val activeChipTextDark = Color(0xFFA7DCD5)
    val webViewReaderCardLight = Color(0xFFFFFFFF)
    val webViewReaderCardDark = Color(0xFFE9EDF2)

}

object GlassSpacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val base = 16.dp
    val lg = 20.dp
    val xl = 24.dp
    val xxl = 32.dp
    val xxxl = 48.dp
}

object GlassRadius {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val card = 20.dp
    val innerLens = 24.dp
    val dialog = 28.dp
    val dock = 32.dp
    val chip = 10.dp
    val pill = 999.dp
}

object GlassIconSize {
    val xs = 14.dp
    val sm = 18.dp
    val md = 22.dp
    val lg = 28.dp
    val xl = 48.dp
}

object GlassElevation {
    val level0 = 0.dp
    val level1 = 2.dp
    val level2 = 4.dp
    val level3 = 8.dp
    val level4 = 16.dp
}

object GlassMotion {
    const val Fast = 150
    const val Standard = 250
    const val Chroma = 450
    const val Morph = 320

    val SpringSubtle = androidx.compose.animation.core.spring<Float>(
        stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
        dampingRatio = 0.88f,
    )
    val SpringBouncy = androidx.compose.animation.core.spring<Float>(
        stiffness = androidx.compose.animation.core.Spring.StiffnessMedium,
        dampingRatio = 0.75f,
    )
    val SpringDock = androidx.compose.animation.core.spring<androidx.compose.ui.unit.Dp>(
        stiffness = androidx.compose.animation.core.Spring.StiffnessMedium,
        dampingRatio = 0.82f,
    )
}

@Composable
fun GlassMailTheme(
    dark: Boolean = isSystemInDarkTheme(),
    ambient: AmbientPalette = GlassMailPalette.Priority,
    palette: GlassPalette = GlassPalettes.PorcelainInk,
    content: @Composable () -> Unit,
) {
    val scheme = if (dark) darkColorScheme(
        primary = palette.interactivePrimaryDark,
        onPrimary = palette.onInteractivePrimaryDark,
        primaryContainer = palette.activeChipFillDark,
        onPrimaryContainer = palette.activeChipTextDark,
        secondary = palette.interactiveAccentDark,
        onSecondary = palette.onInteractivePrimaryDark,
        secondaryContainer = palette.activeChipFillDark,
        onSecondaryContainer = palette.activeChipTextDark,
        background = palette.canvasDark,
        onBackground = palette.textPrimaryDark,
        surface = palette.canvasDark,
        onSurface = palette.textPrimaryDark,
        surfaceVariant = palette.glassSurfaceElevatedDark,
        onSurfaceVariant = palette.textSecondaryDark,
        outline = palette.rowDividerDark,
        outlineVariant = palette.rowDividerDark,
        error = Color(0xFFFFB4AB),
    ) else lightColorScheme(
        primary = palette.interactivePrimaryLight,
        onPrimary = palette.onInteractivePrimaryLight,
        primaryContainer = palette.activeChipFillLight,
        onPrimaryContainer = palette.activeChipTextLight,
        secondary = palette.interactiveAccentLight,
        onSecondary = palette.onInteractivePrimaryLight,
        secondaryContainer = palette.activeChipFillLight,
        onSecondaryContainer = palette.activeChipTextLight,
        background = palette.canvasLight,
        onBackground = palette.textPrimaryLight,
        surface = palette.canvasLight,
        onSurface = palette.textPrimaryLight,
        surfaceVariant = palette.glassSurfaceElevatedLight,
        onSurfaceVariant = palette.textSecondaryLight,
        outline = palette.rowDividerLight,
        outlineVariant = palette.rowDividerLight,
        error = Color(0xFFB3261E),
    )
    MaterialTheme(colorScheme = scheme, typography = GlassMailTypography) {
        CompositionLocalProvider(LocalGlassPalette provides palette) {
            content()
        }
    }
}

@Composable
fun AmbientCanvas(
    ambient: AmbientPalette,
    dark: Boolean,
    palette: GlassPalette = GlassPalettes.PorcelainInk,
    content: @Composable () -> Unit,
) {
    val first by androidx.compose.animation.animateColorAsState(
        ambient.first.copy(alpha = if (dark) .12f else .08f),
        tween(GlassMotion.Chroma),
        label = "ambientFirst",
    )
    val second by androidx.compose.animation.animateColorAsState(
        ambient.second.copy(alpha = if (dark) .09f else .06f),
        tween(GlassMotion.Chroma),
        label = "ambientSecond",
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(if (dark) palette.canvasDark else palette.canvasLight)
            .background(
                Brush.radialGradient(
                    listOf(first, Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(1200f, -120f),
                    radius = 900f,
                ),
            )
            .background(
                Brush.radialGradient(
                    listOf(second, Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(-160f, 1700f),
                    radius = 1000f,
                ),
            ),
    ) { content() }
}

private val GlassMailTypography = androidx.compose.material3.Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.Default, fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
    displayMedium = TextStyle(fontFamily = FontFamily.Default, fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.25).sp),
    displaySmall = TextStyle(fontFamily = FontFamily.Default, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    headlineLarge = TextStyle(fontFamily = FontFamily.Default, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    headlineMedium = TextStyle(fontFamily = FontFamily.Default, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontFamily = FontFamily.Default, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontFamily = FontFamily.Default, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontFamily = FontFamily.Default, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontFamily = FontFamily.Default, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontFamily = FontFamily.Default, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.1.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.Default, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.15.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.Default, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.2.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.Default, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.Default, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.Default, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
)
