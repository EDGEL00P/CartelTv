# Seasonal theme recolour Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the 16 seasonal presets' brown/muddy card grounds and wallpaper overlays with near-neutral dark grounds (hue whisper), keeping vivid sourced accents — so screens stop reading brown.

**Architecture:** Single-file change in `app/src/main/java/com/carteltv/tv/ui/theme/SeasonalTheme.kt`: each `ThemePalette`'s `surface` and `backgroundOverlay` move to computed near-neutral values; one accent (ANZAC gold) takes a sourced gold. All consumers (`ThemeRoles`, `ThemeAmbience`) read these fields, so nothing else changes.

**Tech Stack:** Kotlin / Jetpack Compose (androidx.tv.material3), Gradle via the shared build script.

**Spec:** `docs/superpowers/specs/2026-11-30-seasonal-theme-recolour-design.md`

## Global Constraints

- This project has **no test source sets** (the user removed `app/src/test`; do not recreate them). Verification = compile + device screenshots.
- **No commits**, `stash`, `checkout --`, `clean` or `reset` unless the user asks (project AGENTS.md).
- Build only through `bash .agents/gradle opencode <gradlew args>`; never `gradlew --stop`.
- Check the mailbox at task start, before building and before reporting: `bash .agents/inbox opencode`; post with `bash .agents/post opencode ...` — never as its own step, chained onto other commands.
- Colour values live only in `ui/theme/`; this edit is in the theme file itself, which is where the design places them. No `Color(0x…)` introduced anywhere else.
- Daylight variants derive from the same palettes (`STAGE_LIGHTNESS_DAY`); no separate day palettes.
- Glass (`panelOpacity`, `blur`) unchanged everywhere, including `EVERGREEN`'s override.

## Computed ground values (verified: Oklab lightness 0.22 / chroma 0.012 for surfaces, 0.13 / 0.008 for overlays, hue preserved from each theme's current surface; round-trip checked)

| preset | surface old → new (0xCC…) | overlay old → new (0x94…) |
|---|---|---|
| christmas | `0xCC7C000F` → `0xCC201918` | `0x942E0002` → `0x940A0606` |
| new_year | `0xCC2522A6` → `0xCC191A20` | `0x9409004A` → `0x9406070A` |
| australia_day | `0xCC014726` → `0xCC161C18` | `0x94001A0A` → `0x94050806` |
| valentines | `0xCC780045` → `0xCC1F181B` | `0x942C0016` → `0x940A0607` |
| easter | `0xCC3D3174` → `0xCC1A1A20` | `0x94160040` → `0x9407070A` |
| anzac_day | `0xCC3E3E1A` → `0xCC1B1B15` | `0x94151500` → `0x94070805` |
| kings_birthday | `0xCC630088` → `0xCC1C191F` | `0x94220032` → `0x94080709` |
| halloween | `0xCC672900` → `0xCC1F1916` | `0x94260A00` → `0x940A0705` |
| melbourne_cup | `0xCC174500` → `0xCC181C17` | `0x94041A00` → `0x94060805` |
| labour_day | `0xCC1E3552` → `0xCC171B20` | `0x9401132E` → `0x9406070A` |
| summer | `0xCC004349` → `0xCC141C1D` | `0x9400181B` → `0x94050809` |
| winter | `0xCC003F67` → `0xCC161B20` | `0x94001528` → `0x9405080A` |
| lunar_new_year | `0xCC7A1004` → `0xCC201917` | `0x94200702` → `0x940A0606` |
| diwali | `0xCC2B1A4E` → `0xCC1B1A20` | `0x94130A26` → `0x9407070A` |
| eid | `0xCC06382A` → `0xCC151C1A` | `0x94001B12` → `0x94050807` |
| evergreen | `0xCC12443A` → `0xCC151C1A` | `0x94001914` → `0x94050807` |

Accent edit: ANZAC_DAY `accent = 0xFFD6B25E` → `0xFFD4AF37` (sourced gold, see spec).

## Review Focus

Five things no test exercises (there are no tests) that are most likely to bite:

1. **Warm glamour photo under Christmas** — the brown came from warm photos bleeding through panels; verify the home screen with glamour photos on reads neutral, not brown. Pinned by Task 2 step 4.
2. **Daylight stage** — `dayRoles` re-derives every ink from the same palette; verify the day screenshot doesn't wash out or reintroduce tint. Pinned by Task 2 step 5.
3. **EVERGREEN special glass** — its `Glass(0.86f, 44.dp)` override must survive the edit unchanged. Pinned by Task 1 step 3 (diff check).
4. **ANZAC gold legibility** — `ThemeRoles.readableOn` lifts any accent below 4.5:1 by construction; verify visually that gold section labels read. Pinned by Task 2 step 4.
5. **Overlay too dark** — overlay L 0.13 at 58% alpha; if screenshots read flat (wallpaper invisible), the acceptable knob is the overlay's lightness, not the alpha. Judged in Task 2 step 6.

---

### Task 1: Recolour the palettes in SeasonalTheme.kt

**Files:**
- Modify: `app/src/main/java/com/carteltv/tv/ui/theme/SeasonalTheme.kt` (lines 50–302: the 16 enum entries; line 135: ANZAC accent)

**Interfaces:**
- Consumes: nothing new.
- Produces: `ThemePalette` values consumed unchanged by `ThemeRoles`/`ThemeAmbience` — no signature changes anywhere.

- [ ] **Step 1: Check the mailbox, then re-read the file**

`bash .agents/inbox opencode` chained onto `rg -n "0xCC7C000F|0xCC3E3E1A" app/src/main/java/com/carteltv/tv/ui/theme/SeasonalTheme.kt` to confirm the current state matches the table above.

- [ ] **Step 2: Apply the ground values**

Re-read the file immediately before editing (another session may share the tree). Replace each preset's `surface = Color(…)` and `backgroundOverlay = Color(…)` with the new values from the table. Every `textSecondary`, `onSurface`, `primary`, `secondary` and `lights` value is untouched, as is every `Glass` argument.

- [ ] **Step 3: ANZAC accent + comments**

- ANZAC_DAY: `accent = Color(0xFFD6B25E)` → `Color(0xFFD4AF37)`.
- Each entry's leading comment names a coloured ground ("Cranberry ground", "Olive ground", …). The grounds are neutral now, so rewrite the first sentence to name the neutral ground, its whisper hue, and that the colour lives in the accents that follow — the colours the comment describes next are unchanged. Pattern, with two full examples:
  - `// Neutral ground with a warm-red whisper; the colour is the neon red, green and gold; the string is the four-colour set: red, green, blue, gold.` (christmas — keeps its second sentence)
  - `// Neutral ground with a sage whisper; the colour is the poppy red, rosemary and medal gold.` (anzac_day)
  - EVERGREEN's two paragraphs: keep the glass-opacity explanation (still true), replace only the "everyday spruce ground" sentence — the theme name story stays.
- `hal_bonfire_night`-style wallpapers and `lights` lists are out of scope; do not touch them.

- [ ] **Step 4: Compile**

Run: `bash .agents/gradle opencode :app:compileReleaseKotlin`
Expected: BUILD SUCCESSFUL (pre-existing warnings only). If another session holds the build claim, the script waits/exits 75 — re-run later, don't force it.

- [ ] **Step 5: Verify the edit is complete and nothing else moved**

Run: `git diff --stat app/src/main/java/com/carteltv/tv/ui/theme/SeasonalTheme.kt` (only this file), and `rg -c "0xCC[0-9A-F]{6}"` count matches 16. `git diff` shows no `Glass`, `textSecondary`, `lights` or accent changes except ANZAC's gold.

### Task 2: Verify on the device and hand over

**Files:**
- Modify: `docs/handover/CONSOLIDATED.md` (append dated section)

**Interfaces:**
- Consumes: Task 1's compiled app.
- Produces: screenshot evidence and a completed handover note.

- [ ] **Step 1: Claim the device**

Chain `bash .agents/inbox opencode` with `bash .agents/post opencode all DEVICE "opencode: theme recolour screenshots"`. If `device` shows another session holding it, wait for release or verify on the `carteltv` AVD if the SHIELD stays held.

- [ ] **Step 2: Install and capture Christmas (active by calendar)**

`adb -s 192.168.8.242:5555 install -r` the release APK, launch, navigate Home, `adb exec-out screencap -p > theme_christmas.png`. Read it (shrink first with `bash .agents/shrink`).

- [ ] **Step 3: Preview the other presets**

Settings → theme preview for ANZAC_DAY, HALLOWEEN, LABOUR_DAY, EID; screenshot each (`theme_anzac.png`, `theme_halloween.png`, `theme_labour.png`, `theme_eid.png`). Leave the calendar theme active afterwards (preview is transient).

- [ ] **Step 4: Judge against "Finished means"**

Grounds read neutral dark with no brown wash under the warm photos; accents carry the colour; ANZAC gold labels legible; focus still distinct. Compare against the `wow*.png` baselines.

- [ ] **Step 5: Daylight spot-check**

Screenshot one day-stage state (device clock or the daylight path) — hue must stay neutral when the stage lightens.

- [ ] **Step 6: Fix or report**

If a screen still reads brown or flat, the knob is the overlay lightness (L 0.13) or per-theme whisper strength (C 0.012) — recompute with the same script approach, re-apply, rebuild, recapture. Do not touch Glass or alphas.

- [ ] **Step 7: Handover + mailbox**

Append a dated section to `docs/handover/CONSOLIDATED.md`: request in the user's words, what changed per file, exact verification done and not done, open risks. Post `bash .agents/post opencode all DONE "theme recolour: <one line>"`. No commit unless the user asks.
