# Home widget: full-width banner + live card preview Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The homepage widget becomes a full-TV-width, tint-free photo banner under the nav with a copy row beneath it (focused card left, date/countdown/weather right), auto-adjusting to the card being browsed.

**Architecture:** Clean-photo plumbing in the theme/hero files (an overlay-free ambience style, a foot-shade flag on the holiday backdrop, a split weather slide), a `DeckStage` parameter that reserves a copy strip and renders a compact hero in it, and a `HomeDeck` overlay that draws the banner plus the widget copy and consumes `LocalDeckSelection` for the browsing art.

**Tech Stack:** Kotlin / Jetpack Compose, coil3, androidx.tv.material3 Carousel.

**Spec:** `docs/superpowers/specs/2026-11-30-home-widget-fullwidth-design.md`

## Global Constraints

Same project rules as before: no test source sets (verification = compile + SHIELD screenshots), no commits/stash/checkout/clean, build via `bash .agents/gradle opencode ...`, mailbox chained never alone, re-read files before editing, tokens from `ui/theme/` only.

**Layout budget (the plan's arithmetic, verified on device):** band height = `DeckBannerHeight` (≈190dp). Copy strip ≈ 100dp (compact hero + widget copy must both fit unclipped). First rail must render unclipped: shelf = NameHeight 40 + card + caption 48 ≈ 238dp, so `rowsTop ≤ ~302dp` (rowsTop = `RowsTop` + growth). Whatever is left of the band after the copy strip is the banner — expected ≈ 120-140dp. **Priority order when the device disagrees: (1) copy strip never clips, (2) first rail never clips, (3) banner takes the remainder; last resort = title drops to one AutoSize line in the strip.** The single knob is the `heroCopyRow` constant.

## Exact changes

### Task 1: Clean photos (remove every dark overlay from the banner)

**Files:**
- Modify: `app/src/main/java/com/carteltv/tv/ui/theme/ThemeAmbience.kt` (AmbienceStyle enum + draw logic)
- Modify: `app/src/main/java/com/carteltv/tv/ui/hero/HolidayArt.kt:68` (HolidayBackdrop)
- Modify: `app/src/main/java/com/carteltv/tv/ui/home/GlanceWidgets.kt:103` (WeatherWidget)

- [ ] **Step 1: Mailbox + re-read the three files**

- [ ] **Step 2: `AmbienceStyle.PHOTO`**

New enum value: the photo alone — `Wallpaper(photo)` only; no blurred copy, no Canvas knockout/overlay/veils, no motif, no stage background behind it. Documented as "the banner: the photograph exactly as authored".

- [ ] **Step 3: `HolidayBackdrop(kind, footShade: Boolean = true)`**

When `footShade = false`, the vertical black gradient (lines 80-88) is not drawn — the photo alone. Default keeps every other caller unchanged.

- [ ] **Step 4: `WeatherWidget` split**

Extract the reading (place, local time, temperature, condition text) into `WeatherReading(w)` (the existing Column content, minus the on-photo layout). The banner part draws `SkyScene` + glyph with **no** `mediaInk` background, no `edgeFade`, no dawn/dusk gradient, no scrim gradients — the sky as authored. The reading composable is reused in Task 3's copy row.

- [ ] **Step 5: Compile** — `bash .agents/gradle opencode :app:compileReleaseKotlin`, expected BUILD SUCCESSFUL.

### Task 2: DeckStage copy strip + compact hero

**Files:**
- Modify: `app/src/main/java/com/carteltv/tv/ui/components/DeckStage.kt` (DeckStage signature ~line 206, band box ~line 379, Hero ~line 602)

**Interfaces:**
- Produces: `DeckStage(..., heroCopyRow: Dp = 0.dp)` — when > 0: `rowsTop = RowsTop + heroCopyRow + topInset`, the deck's hero copy renders in the band's bottom strip of that height as a compact hero, and the hero copy Box gains `padding(bottom = heroCopyRow)`. Default 0 = every other page identical.
- Produces: compact hero layout — `Row(verticalAlignment = CenterVertically)`: `Column(weight 1f)` { title `AutoSizeText(maxLines = 2, minScale = 0.7f)` + `subtitle`/progress line }, then the existing `DeckButton` pair (same focus modifiers `primary`/`secondary`). The description/synopsis lines do **not** render in the strip. No description = no loading grow.

- [ ] **Step 1: Mailbox + re-read DeckStage.kt**
- [ ] **Step 2: Apply the parameter, rowsTop arithmetic, strip padding, compact Hero variant**
- [ ] **Step 3: Compile** — expected BUILD SUCCESSFUL; other pages untouched (default 0).

### Task 3: HomeDeck banner + copy row + selection

**Files:**
- Modify: `app/src/main/java/com/carteltv/tv/ui/home/HomeDeck.kt` (widgets overlay lines ~227-286, slides 306-457)

**Interfaces:**
- Consumes: Task 1's `AmbienceStyle.PHOTO`, `HolidayBackdrop(footShade = false)`, `WeatherReading`; Task 2's `heroCopyRow` on the Home `DeckStage(...)` call; existing `LocalDeckSelection`, `heroState.activeItemIndex`.

- [ ] **Step 1: Mailbox + re-read**
- [ ] **Step 2: Banner**

Overlay's banner box: `fillMaxWidth()`, no start/end inset (full bleed), no corner radius, `height(DeckBannerHeight - CopyRow)` where `CopyRow = 100.dp` (the knob; adjust per the priority order). Content: if `LocalDeckSelection.current != null` → focused card art full-bleed (`AsyncImage(card.backdrop ?: card.art)`, `ContentScale.Crop`, crossfade; `card.loadBackdrop` via `produceState`); else → the existing Carousel, slides now tint-free (`AmbienceStyle.PHOTO`, `HolidayBackdrop(footShade = false)`, clean weather banner), `SlideCopy` gone from the slides.

- [ ] **Step 3: Copy row**

At the band's bottom, `height(CopyRow)`, full width: right column (width ≈ 0.30f) holds the active slide's copy by `heroState.activeItemIndex` — Today: weekday + `d MMMM`; Holiday: date + the four `ClockUnit`s (existing composables, no shadows needed off-photo); Weather: `WeatherReading`; the `IndicatorRow` below it without the scrim chip. Left side is DeckStage's compact hero (Task 2) — the two never overlap: hero takes `heroWidth`-ish from the left, widget column anchors end.

- [ ] **Step 4: Home passes `heroCopyRow`** to `DeckStage(...)` = `CopyRow - 74.dp` adjustment computed from the real `DeckBannerTop`/band constants so shelves stay unclipped — compute from the constants at implementation (the knob), not from this document's estimate.

- [ ] **Step 5: Compile + diff read** — `git diff` (note: file also carries previous sessions' uncommitted work; read the edited regions), compile BUILD SUCCESSFUL.

### Task 4: Device verify + handover

- [ ] **Step 1: Claim device (wait if a fresh claim stands), assembleDebug, install, restart, screenshot** — idle home.
- [ ] **Step 2: Judge against the priority order:** copy strip unclipped (title 2 lines, caption, button; countdown full "days hrs min sec"), first rail unclipped (names + captions), banner clean (no tint — compare against `theme_christmas.png`'s dark card), browsing art follows focus (DPAD along Continue watching: banner swaps to the focused card's art, copy row follows), widget focus ring, OK/Back paths, weather slide in both surfaces.
- [ ] **Step 3: Knob pass** — adjust `CopyRow`/`heroCopyRow` once from what the device shows; recompile, reinstall, recapture. Fallback (only if the strip cannot fit): title → one AutoSize line in the strip.
- [ ] **Step 4: Sports page unchanged** — one screenshot of Sports (DeckStage default path).
- [ ] **Step 5: Handover + mailbox DONE + release device.**

## Review Focus

1. **Warm glamour photo** — with all tints off, the banner may read bright-warm; that is the photo as authored (the recolour design's rule), not a regression to brown chrome. Judge the chrome, not the photo.
2. **Selection churn** — art swaps per focused card; Coil crossfade must not flash the bare stage (placeholder stays until success, as `Wallpaper` does).
3. **Other deck pages** — the `heroCopyRow = 0.dp` default must leave Sports/Live TV pixel-identical; Task 4 step 4 pins it.
4. **`runCatching` in suspend code** — `loadBackdrop`/`loadDescription` paths rethrow `CancellationException` (house rule); copy the existing `runCatchingCancellable` pattern.
