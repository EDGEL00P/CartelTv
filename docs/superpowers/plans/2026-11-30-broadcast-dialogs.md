# Broadcast Dialog Skin — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every dialog in the app (TvDialogs panes and the multiview ChannelPicker) wears a broadcast-style chrome: a header rule under a broadcast-face title with a tracked-caps eyebrow, and a bottom strip carrying contextual hints — the RedZone shot's lower-third rhythm — using existing theme tokens only.

**Architecture:** One new shared composable pair in `ui/components` (eyebrow + header rule, and a footer strip) used by `TvDialogHost` and `ChannelPicker`. TvDialogs' spec API, key handling, focus behaviour and body composables are untouched — this is a skin. The eyebrow is only drawn where a caller passes real context (screen name, tile count); no invented copy.

**Tech Stack:** Jetpack Compose (androidx.tv.material3), existing `ui/theme` tokens (`ThemeSpec`, `ThemeSemantics`, `floatingPane`, `ThemeSpec.Font.broadcast`, `ThemeSpec.Type.trackCaps`).

**Spec:** this file; design decided in conversation (2026-11-30). Both = apply app-wide, not player-only.

## Global Constraints

- Colour, type, radius, spacing, motion come from `ui/theme/`. No `Color(0x…)` in screens; no gradients.
- Tracked caps (`ThemeSpec.Type.trackCaps`) is allowed here — this is the eyebrow role — but nowhere else in the change.
- Sentence case everywhere except the eyebrow.
- No new fonts; only `ThemeSpec.Font.broadcast` (already used by the picker title).
- No commits, no stash/checkout/reset. No test files (the repo has none by user decision).
- Gradle only through `bash .agents/gradle opencode <args>`.

## Review Focus

- Invented copy: every new string on screen must be existing string resources or live data (counts, cancel labels). No filler eyebrows.
- The shared `TvDialogs` change must not alter key handling, `sel` behaviour, Back, or scrim dismissal.
- Footer strip must not push menu rows off small panes (`heightIn(max = 400.dp)` grids still fit).
- Picker grid (4 columns, logo cards) must keep its focus treatment unchanged.

## File Structure

- `app/src/main/java/com/carteltv/tv/ui/components/BroadcastPane.kt` — NEW: `BroadcastEyebrow`, `BroadcastHeader`, `BroadcastFooter` composables built on theme tokens.
- `app/src/main/java/com/carteltv/tv/ui/components/TvDialog.kt` — EDIT: `TvDialogHost` pane gets header (title through `BroadcastHeader`) and a `BroadcastFooter` (Back hint / cancel label). Bodies untouched.
- `app/src/main/java/com/carteltv/tv/ui/multiview/MultiViewScreen.kt` — EDIT: `ChannelPicker` pane gets the same header (eyebrow "LIVE · <n> CHANNELS" — real count from `lists.all.size`, string resource) and footer (letter-jump hint, existing string resource or a new one). No other changes in the file.

## Tasks

### Task 1 — BroadcastPane components

- [ ] Create `ui/components/BroadcastPane.kt`:
  - `BroadcastEyebrow(text: String?)` — tracked-caps label at `ThemeSpec.Type.micro`, `ThemeSemantics.textSecondary`, empty composable when text is null/blank.
  - `BroadcastHeader(title: String, eyebrow: String? = null)` — eyebrow + title (broadcast family, bold, `ThemeSpec.Type.title`, `textEmphatic`) + a hairline rule (`ThemeSemantics.hairline`, 1.dp) beneath, spaced with `ThemeSpec.Space`.
  - `BroadcastFooter(text: String?)` — a bottom strip above the pane's padded edge: hairline rule + one line of `ThemeSpec.Type.meta` in `textSecondary`; empty when text is null/blank.
- [ ] Compile check: `bash .agents/gradle opencode :app:compileDebugKotlin`.

### Task 2 — TvDialogHost skin

- [ ] In `TvDialogHost`, replace the plain title `Text` with `BroadcastHeader(spec.title)` (no eyebrow by default).
- [ ] Add `BroadcastFooter` after the body: text = `spec.cancelLabel` when set, else the existing "Back to cancel" style string already used (`R.string.common_back` is used as a cancel label by callers; reuse whatever string `TvDialogs` callers pass — do not invent). For `TvInfoSpec` no footer.
- [ ] Verify: no body/key-handling lines changed beyond the pane's Column contents.
- [ ] Compile check.

### Task 3 — ChannelPicker skin

- [ ] Add string resource(s): `multiview_pick_channel_count` ("%1$d channels") and `multiview_pick_jump_hint` ("Press a letter to jump to a channel") in `res/values/strings.xml` (and any locale files the repo maintains).
- [ ] In `ChannelPicker`, replace the title `Text` with `BroadcastHeader(title, eyebrow = "LIVE")` — eyebrow string exists for live context; verify or reuse an existing resource.
- [ ] Add `BroadcastFooter(jumpHint)` beneath the grid, inside the pane.
- [ ] Compile check.

### Task 4 — Device verification

- [ ] Build and install: `bash .agents/gradle opencode :app:installDebug` (or assembleDebug + adb install as the repo's flow requires; claim the device with `DEVICE`).
- [ ] On the Shield (192.168.8.242:5555), open multiview, screenshot: ChannelPicker; open a saved-layouts menu; save-name dialog; one non-player dialog (e.g. a Settings confirm) to confirm the app-wide skin reads correctly.
- [ ] Judge against the screenshots: eyebrow, header rule, footer strip visible; focus treatment unchanged; no clipped rows with 400.dp grid cap.

## Done means

- All three panes carry the skin, built only from theme tokens; behaviour and key handling identical; verified by screenshots on the device; handover note updated.
