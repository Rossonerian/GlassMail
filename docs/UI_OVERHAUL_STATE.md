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

## FINAL RESULTS (2026-12-07)
- Branch main, HEAD e168f92 (ahead of origin/main by 15; PUSH BLOCKED by tool policy — user must run: git push origin main).
- Commits: 37579c3 feat(ui) Porcelain & Ink overhaul (37 files) + e168f92 fix(ui) KeyboardArrowRight.
- Observed verification: ./gradlew :app:assembleDebug BUILD SUCCESSFUL (APK 60,582,098 bytes); :app:testDebugUnitTest 51 tests, 0 failures, 0 errors, 0 skipped (7 suites).
- Build env required: JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home, ANDROID_HOME=/opt/homebrew/share/android-commandlinetools, -Porg.gradle.java.installations.paths=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home.
- Delivered: unified Porcelain & Ink tokens (10 ramps + 40 semantic tokens, AA-checked), Roboto typography, recipient chips (48dp remove, case-insensitive dedupe, flush on Send/Back), attachment type icons + sizes, palette no-results + auto-mirrored KeyboardArrowRight, reader empty state, inbox error banner (all bar states), AccountMarker 48dp, muted status/star/gradient hex, QA fixes (textMutedLight 5F6877).
- Deferred: recipient autocomplete (needs address-source API in VM/data layer), attachment thumbnails/progress, chip-logic extraction + unit tests, Ramp boundary tests, InsertDriveFile automirrored deprecation warning (ComposeScreen:376), device verification of all CODE_DONE items on Pixel 9a.
- Lessons: Go workers exhaust steps on read-heavy cards → zero-read verbatim cards authored by team-lead; local-worker reliable for 1-2 op cards, hallucinated one multi-op success and one append (overwrote file) → always disk-verify; AutoMirrored.Outlined.ChevronRight does not exist (use KeyboardArrowRight).
## ROUND 2 RESULTS (2026-12-08)
- Commit bc5ff8d on main (18 files): palette picker (PaletteChoice PORCELAIN/BOTANICAL/MIDNIGHT/WARMPAPER/DYNAMIC persisted; GlassPalettes.kt GlassPalette + LocalGlassPalette; Settings PaletteSection swatches; Material You dual-scheme dynamic()), token sweep 46 sites across GlassChrome/Reader/Compose/Settings/MailRow.
- Fixes: backdrop scroll-freeze (BackdropSource.setFrozen + provider reuse; wired Inbox+Reader isScrollInProgress), inbox list top padding animated state-driven (320/84/72dp), account-row explicit colors, IMAP modified UTF-7 label codec (java.util.Base64 — core:imap is JVM), snippet CSS-comment strip, message/participant plurals.
- Observed gate: assembleDebug BUILD SUCCESSFUL; tests 117/117 (app 51 + core:imap 66 via :core:imap:test — JVM module has no testDebugUnitTest).
- APK delivered: ~/Downloads/GlassMail-debug.apk (60,604,202 bytes). NOT pushed — user pushes.
- Perf baseline BEFORE freeze: 37.7% janky scroll frames, 50th 24ms/90th 42ms/99th 117ms, GPU 2-4ms (UI-thread bound). Post-fix re-measurement PENDING (device loop paused by user).
- Device evidence committed: device-shots/01-launch.png, 02-reader.png, 03-reader.png, gfxinfo-01.txt, ui-01.xml.
- Issue ledger closed in code: account-row contrast, collapsed dead space, UTF-7 labels, CSS preview leak, plurals, jank freeze. Withdrawn: category-count inconsistency (consistent show-if->0 rule).
- Deferred: recipient autocomplete, attachment thumbnails/progress, chip-logic unit tests, InsertDriveFile automirrored deprecation, device re-verification (jank delta + palette picker + fixes), local inference was DOWN (ECONNREFUSED) during round 2.
- Lessons added: core:imap is kotlin.jvm (use java.util.Base64, task :core:imap:test); lease cap counts subagent-held leases — route follow-ups to lease-holding sessions.
