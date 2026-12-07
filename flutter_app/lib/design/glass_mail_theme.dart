import 'package:flutter/material.dart';

abstract final class GlassMailPalette {
  static const lightBase = Color(0xFFF6F3EF);
  static const lightSurface = Color(0xFFEDE6DE);
  static const lightVariant = Color(0xFFDACEBE);
  static const lightInk = Color(0xFF110E09);
  static const lightMutedInk = Color(0xFF413525);
  static const darkBase = Color(0xFF100D09);
  static const darkSurface = Color(0xFF211A12);
  static const darkVariant = Color(0xFF413525);
  static const darkInk = Color(0xFFF6F3EE);
  static const darkMutedInk = Color(0xFFDCD0BC);
  static const primary = Color(0xFF856B47);
  static const darkPrimary = Color(0xFFA68659);
  static const secondary = Color(0xFF788448);
  static const darkSecondary = Color(0xFF96A45B);

  static const priority = Color(0xFFA68659);
  static const updates = Color(0xFF96A45B);
  static const newsletters = Color(0xFF8EA45B);
  static const personal = Color(0xFFA5B77B);
  static const work = Color(0xFFC0C99C);
  static const promotions = Color(0xFFB69D7C);
  static const reminders = Color(0xFFABB77B);

  // Botanical Liquid Glass semantic tokens (Section 3.2).
  // Derived from the Section 3.1 CSS ramp. --primary-500 fails WCAG AA on
  // light backgrounds; interactive accents map to --secondary/--accent.
  static const canvasLight = Color(0xFFF5F5F0);
  static const canvasDark = Color(0xFF10100A);
  static const ambientGlowPrimaryLight = Color(0xFFDEEDEA);
  static const ambientGlowPrimaryDark = Color(0xFF25413C);
  static const ambientGlowSecondaryLight = Color(0xFFDEDEE3);
  static const ambientGlowSecondaryDark = Color(0xFF24422E);
  static const rowSurfaceUnreadLight = Color(0xFFFFFFFF);
  static const rowSurfaceUnreadDark = Color(0xFF1F1F14);
  static const rowSurfaceReadLight = Color(0xFFEBEBE0);
  static const rowSurfaceReadDark = Color(0xFF10100A);
  static const rowDividerLight = Color(0xFFD6D6C2);
  static const rowDividerDark = Color(0xFF3F3F27);
  static const glassSurfaceFillLight = Color(0xFFF6F4EF);
  static const glassSurfaceFillDark = Color(0xFF1F1F14);
  static const glassSurfaceElevatedLight = Color(0xFFFFFFFF);
  static const glassSurfaceElevatedDark = Color(0xFF2B2B1D);
  static const glassSpecularTopRimLight = Color(0xFFFFFFFF);
  static const glassSpecularTopRimDark = Color(0xFFEDEADE);
  static const glassRimTintLight = Color(0xFFA4965B);
  static const glassRimTintDark = Color(0xFFB7AC7B);
  static const glassShadowLight = Color(0xFF211E12);
  static const glassShadowDark = Color(0xFF000000);
  static const textPrimaryLight = Color(0xFF100F09);
  static const textPrimaryDark = Color(0xFFF6F4EF);
  static const textSecondaryLight = Color(0xFF423B24);
  static const textSecondaryDark = Color(0xFFDBD4BD);
  static const textMutedLight = Color(0xFF635936);
  static const textMutedDark = Color(0xFFB7AA7B);
  static const interactivePrimaryLight = Color(0xFF366344);
  static const interactivePrimaryDark = Color(0xFF7BB78E);
  static const onInteractivePrimaryLight = Color(0xFFEFF6F1);
  static const onInteractivePrimaryDark = Color(0xFF09100B);
  static const interactiveAccentLight = Color(0xFF37625A);
  static const interactiveAccentDark = Color(0xFF7CB6AB);
  static const activeChipFillLight = Color(0xFFDEEDEA);
  static const activeChipFillDark = Color(0xFF25413C);
  static const activeChipTextLight = Color(0xFF12211E);
  static const activeChipTextDark = Color(0xFFDEEDEA);
  static const webViewReaderCardLight = Color(0xFFFFFFFF);
  static const webViewReaderCardDark = Color(0xFFEBEBE0);
}

ThemeData glassMailTheme(Brightness brightness) {
  final dark = brightness == Brightness.dark;
  final scheme = ColorScheme.fromSeed(
    seedColor: dark ? GlassMailPalette.darkPrimary : GlassMailPalette.primary,
    brightness: brightness,
    surface: dark ? GlassMailPalette.darkBase : GlassMailPalette.lightSurface,
    onSurface: dark ? GlassMailPalette.darkInk : GlassMailPalette.lightInk,
    primary: dark ? GlassMailPalette.darkPrimary : GlassMailPalette.primary,
    secondary: dark
        ? GlassMailPalette.darkSecondary
        : GlassMailPalette.secondary,
    outline: dark ? const Color(0xFF645235) : const Color(0xFFB69D7C),
    outlineVariant: dark ? const Color(0xFF413525) : const Color(0xFFDACEBE),
  );
  return ThemeData(
    useMaterial3: true,
    colorScheme: scheme,
    scaffoldBackgroundColor: dark
        ? GlassMailPalette.darkBase
        : GlassMailPalette.lightBase,
    appBarTheme: AppBarTheme(
      backgroundColor: Colors.transparent,
      foregroundColor: scheme.onSurface,
      elevation: 0,
    ),
    splashFactory: InkSparkle.splashFactory,
  );
}
