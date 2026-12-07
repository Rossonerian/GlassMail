# UI Overhaul — Execution State (resume here)

## Locked spec (user-approved)
- Scope: Compose app (`app/` + `designsystem/`) only; `flutter_app/` untouched.
- Palette: Porcelain & Ink, one token source of truth (kill dual bronze-ramp vs green-semantic split).
  - Light: canvas #F6F7F8, surface #FFFFFF, surfaceVariant #EDF0F2, textPrimary #171A1F, textSecondary #454C55, textMuted #667080, outline #D3D9DF, divider #E3E7EB, interactive #0E6B63, onInteractive #F3F8F7, accentContainer #DBEBE9, onAccentContainer #0B3D39, error #B3261E, unreadRow #FFFFFF, readRow #F0F2F4, glassFill #F8F9FA, rim #FFFFFF, shadow #1A2027.
  - Dark: canvas #0D1015, surface #141922, surfaceVariant #1B222C, textPrimary #E9EDF2, textSecondary #B4BDC9, textMuted #8792A1, outline #313B49, divider #222B36, interactive #5CBDB4, onInteractive #06211E, accentContainer #14332F, onAccentContainer #A7DCD5, error #FFB4AB, unreadRow #161C26, readRow #0D1015, glassFill #171D27, rim #E6ECF2, shadow #000000.
  - Regenerate 11-step ramps in GlassMailTheme.kt from ink-neutral + teal hues; keep all existing property/API names so consumers compile unchanged. Gmail category ambient tints stay recognizable but muted/desaturated.
- Typography: FontFamily.Default (Roboto), weight-based hierarchy; Lobster/Trirong/Maitree retired from UI.
- Glass: AGSL chrome kept; reading/compose canvas 100% flat; accessibility fallback tier kept.
- Floors: AA everywhere, AAA reader body, 48dp touch targets, preserve all DEVICE_VERIFIED fix intents (UI_BUG_BACKLOG.md). Light+dark equally first-class.
- Endgame: refactor/restructure pass, then commit everything and PUSH (user explicitly authorized).

## Current state
- Branch: council/2026-11-25-glassmail-v1-audit, dirty WIP (~28 files). Wave 0 = commit WIP baseline then checkout main; BLOCKED on shell-write permissions (session restart pending).
- Card A (local-worker): replace GlassMailTypography block in designsystem/.../GlassMailTheme.kt with Roboto scale — dispatched, verify on resume.
- Card B (local-worker): hex swaps — GlassChrome.kt:263 (4E9B69→3E8E6E, CE9B4B→C2893B), :285 (09100B→06211E); MailRow.kt:341 (E5A93C→D9A441); SettingsScreen.kt:248-251 (38BDF8→7FC9C2, 818CF8→4E93A3, C084FC→33647E, F472B6→22405C) — dispatched, verify on resume.
- GlassLabScreen.kt swatches: debug-only, intentionally untouched.

## Remaining cards (in order)
1. Card C: palette unification in GlassMailTheme.kt (ramps + semantic tokens per spec above). After Card A. Go-authored exact values, local execution.
2. Touch targets: InboxScreen.kt chips height 34dp(:579)/26dp(:663)/24dp(:645) and 42dp(:699) → 48dp min hit areas (visual size may stay smaller via padding); MailRow.kt:470,474 avatar 42→48dp; GlassChrome.kt AccountMarker 36dp clickable → 48dp hit area.
3. States: CommandPalette no-results branch; Inbox error banner (only failed-mutation badge exists :486); Compose send spinner (status text only :145); Settings error surface; Reader empty-state UI (:115 fallback).
4. Backlog OPEN items: Compose recipient chips + autocomplete; attachment rows with thumbnails/progress.
5. Motion/a11y sweep: ≤250ms standard motion, reduce-motion/transparency paths, TalkBack semantics, RTL auto-mirroring.
6. Refactor/restructure: dead code, duplicate helpers, token consolidation.
7. QA: qa-reviewer diff review; observed ./gradlew :app:assembleDebug + :app:testDebugUnitTest (+ designsystem compile); update UI_BUG_BACKLOG.md / VISUAL_QA.md.
8. Git: commit all, push (authorized). Move work to main per user instruction.

## Recon facts (explore, verified)
- All R.font.* usage confined to GlassMailTheme.kt:254-315; no fontFamily/fontSize overrides in app screens.
- Theme invoked once: GlassMailApp.kt:176; appearance: AppearancePreferences → AppViewModel.appearance → dark at :149; ambient per route :155-157; AmbientCanvas :187.
- Ramp consumers: GlassMailTheme.kt:181-214,235; GlassChrome.kt:235; ReaderScreen.kt:148. Semantic-token consumers: ComposeScreen:120-121; MailRow:109-153; ReaderScreen:370,382; SettingsScreen:523; GlassChrome:129-133,166,265,273-276.
- File sizes: InboxScreen 1076, ReaderScreen 799, SettingsScreen 660, ComposeScreen 531, AccountSetupScreen 396, GlassMailApp 328, GlassMailChrome 213, CommandPalette 165, GlassChrome 557, GlassMailTheme 321.
- Public chrome composables: GlassMailTopBar (GlassChrome.kt:97), MorphingDock (:291).

## Rules
- AGENTS.md standing rule: Go models think/author cards/review; local-worker executes mechanical labor; escalate non-trivial to Go immediately. Max 2 leased cloud workers. Verification before Done: observed checks only.