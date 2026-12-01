# Theme & Layout Unification + Visual Elevation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Route every screen's colour and layout through `ui/theme/` tokens, then raise the visual bar to a modern, professional standard verified on the SHIELD.

**Architecture:** The theme system is three-tier (`ThemePrimitives` → `ThemeSemantics` → `ThemeSpec`) and already live/dynamic via `ThemeManager`. This work closes the remaining drift (hardcoded dp, one raw colour) and adds a craft pass layered through the existing tokens — no new ad-hoc styles.

**Tech Stack:** Kotlin, Jetpack Compose for TV (androidx.tv.material3), Compose graphics.

**Spec:** Conversation design (2026-11-30): (1) layout tokens unified, (2) colour sweep, (3) layout unification, (4) visual elevation pass — modern/professional, verified on device.

## Global Constraints

- No `Color(0x…)` outside `ui/theme/`. Team/league colours are data. Weather inks live in `WeatherInks`.
- Colour, type, radius, spacing, motion only from `ui/theme/` (`ThemeSemantics`, `ThemeSpec`). Radii: 6/8/12/16dp. Durations 150/200/300ms only.
- Gradients only in hero and scrim cases. No emoji in UI text. Sentence case.
- **No commits, stash, checkout, clean or reset.** One shared Gradle build dir: build via `bash .agents/gradle <agent> <args>`.
- **No tests exist** (`app/src/test` removed by user — do not recreate). Verification = Gradle compile + device screenshots.
- Device: `192.168.8.242:5555`, one driver at a time; claim via `.agents` DEVICE mechanism.
- Handover note in `docs/handover/CONSOLIDATED.md` (append dated section), updated before every long command.

## Review Focus

- Focus never lost after dialog close / row change; exactly one focused element per screen.
- Contrast in a living room (Standard picture mode): no low-contrast text over artwork without scrim.
- Theme switch repaints every changed screen live (no frozen values cached in remember).
- Focus lift never clips or pushes neighbours; art loaded at focused size.

## Task 1 — Handover note + drift sweep (colour + dp)

- [x] Append dated section to `docs/handover/CONSOLIDATED.md` describing this task, plan path, and status.
- [x] `LoginScreen.kt:640` `.background(Color.White)` → the QR/code panel takes a token. The white card now lives in `DeviceCodeCard.kt` (`QrCard`); it reads `ThemeSemantics.qrPaper` (`NeutralPrimitives.ink`). QR modules read `ThemeSemantics.onMediaInk`. True white is kept for phone-camera contrast; the literal moved into `ui/theme`, not away.
- [x] Sweep the ~20 hardcoded dp sites found by `rg "(horizontal|vertical|top|bottom|start|end) = [0-9]+\.dp"` across: `SettingsRows.kt` (4), `ShellChrome.kt` (3), `DeckStage.kt` (3), `WeatherScreen.kt` (2), `LiveGuide.kt`, `PlayerControlBar.kt`, `ScreenFrame.kt`, `PlayerOverlay.kt`, `PlayerScreen.kt`, `PlayerTiming.kt`, `SettingsGeneral.kt`, `MatchCentre.kt`, `WeatherTile.kt`, `AddonHubScreen.kt`. Each literal → nearest `ThemeSpec.Space`/`Safe`/`Card` token. If no token fits the value, evaluate: wrong value or missing token; prefer snapping to the ladder. Add a token to `ThemeSpec` only if a real repeated value has no rung.
- [x] Also sweep bare `padding(12.dp)`-style single-arg literals (6 files listed in audit).
- [x] Verify: `bash .agents/gradle <agent> :app:compileDebugKotlin` passes; `rg` confirms zero remaining numeric-dp padding literals under `ui/` (except `ui/theme/` itself).

## Task 2 — Visual elevation: hero + cards

- [ ] Read `HomeDeck.kt`, `DeckStage.kt`, hero composables, and the shared card composable before touching anything.
- [ ] Hero: atmosphere only in the sanctioned case — a smooth gradient from `ThemeAmbience`/`Glass` behind hero copy, scrim under text, display type with `trackHeadline`. No decorative glow.
- [ ] Cards: one standard art treatment — scrim shape, metadata line joined with `·`, badge/spec-tag placement via `ThemeSpec.Card.tagShape`, progress bar integrated. Metadata reads secondary (`textSecondary`, `meta` size).
- [ ] Shelf rhythm: one uniform card size and `Space.gutter` per row; header gap consistent; row titles at `Type.title`.
- [ ] Build + install on device, drive with `adb shell input keyevent`, screenshot each state, judge against "Finished means" in the android-tv rules. Iterate.
- [ ] Update handover note.

## Task 3 — Visual elevation: controls + motion + secondary screens

- [ ] Focus choreography: confirm every focusable uses `focusSurface`/`controlSurface`/`focusRing` — no hand-rolled handling; tune only within `ThemeSpec.Focus`/`Motion` values if something reads weak on device.
- [ ] Entrance/transition rhythm: rows and screens at `Motion.tweenSlow/`tweenMid`, presses at `tweenFast`; nothing bouncy; honours `ThemeAccessibility.systemAnimationsRemoved`.
- [ ] Settings, Weather, Apps, YouTube chrome: same card/control language, safe margins, no mixed radii in one view.
- [ ] Build + device screenshots, iterate; update handover note.

## Task 4 — Final verification + close

- [ ] Full `bash .agents/gradle <agent> :app:compileDebugKotlin` (or assembleDebug if device install needed) passes.
- [ ] Device walkthrough of every changed flow with screenshots; colour-blind check via the accessibility toggle state.
- [ ] `rg` gates re-run: no `Color(0x` outside `ui/theme/`, no raw `MaterialTheme.colorScheme` in screens, no numeric-dp paddings outside `ui/theme/`.
- [ ] Mark handover note complete: what was verified (device screenshots per screen), what was not.

## Amendment (2026-11-30, user direction)

The user broadened stream 4: the **whole build should feel upgraded — 2026 techniques, visuals and
standards** — while **still using the existing theme presets**, and modifying the presets themselves
only *within their own identity* where that suits them better (e.g. a theme's `Glass`, ambience,
palette balance refined per theme, not replaced by a generic style).

- Task 4a: per-theme refinement inside `SeasonalTheme`/`Glass`/`ThemeAmbience` — modern contrast
  curves, cleaner surface opacity steps, ambience depth per theme identity.
- Task 4b: screen-level modernization using existing tokens: hero treatment, card metadata
  discipline, control language consistency, motion rhythm.
- Ruling (user): no invented styles — every change routes through `ui/theme/`.
