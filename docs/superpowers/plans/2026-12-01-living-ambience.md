# Living Ambience Implementation Plan

> **Superseded 2026-12-01 21:05.** The seasonal motif and live-weather layer this plan builds were
> removed from the app. Do not recreate them from this plan; see
> `docs/handover/CONSOLIDATED.md`. Kept as implementation history.
>
> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The 16 seasonal themes follow the real sun and live sky, each festival wears its own motif, artwork and day-of greeting.

**Architecture:** `ThemeManager` gains sun-event-driven daylight and a cached live-sky holder; `ThemeMotif` composes a weather truth layer over each theme's scene; three borrowed scenes become their own; wallpapers split into day/night moods; the Home Today slide greets on the festival day itself.

**Tech Stack:** Kotlin, Jetpack Compose (TV Material3), Canvas draw on the shared 30 fps motif clock, Open-Meteo via existing `WeatherClient`, offline `SunMoonTimes`.

**Spec:** `docs/superpowers/specs/2026-12-01-living-ambience-design.md`

## Global Constraints

- No test suite exists; do not recreate one. Verification = `compileDebugKotlin`, Python contrast preview, SHIELD runs.
- No commits unless the user asks. No `git stash/checkout --/clean/reset`.
- Build only via `bash .agents/gradle opencode-themes <args>` (one shared build dir). Never `gradlew --stop`.
- SHIELD `192.168.8.242:5555`: claim/release via mailbox `DEVICE`; another input source used it at 00:17 — check first. Mailbox: `bash .agents/inbox opencode-themes` chained onto other commands; post with `bash .agents/post opencode-themes all <TYPE> <text>`.
- API 30 floor: no AGSL, no RenderEffect. Canvas only; stateless hashed particles; nothing allocated in the draw path; read state inside draw, not composition.
- Colours/type/spacing/motion only from `ui/theme/` tokens. Sentence case, no emoji. `runCatching` in suspend code rethrows `CancellationException`.
- Photos: real, credited in `docs/photo-credits.md`; 1920x1080, subject right, backdrop continued left; no people as subject in scenes; no generated images.
- Re-read a file right before editing (shared tree). Handover: append to `docs/handover/CONSOLIDATED.md` after each task.
- Scratchpad: `C:\Users\matt_\AppData\Local\Temp\opencode`.

## Review Focus

- Polar extremes: `SunDay` events nullable (polar night/midnight sun) → daylight must fall back to the fixed 8–18 window, never crash or stick.
- Weather offline/never-fetched: `cachedCurrent` returns null → no weather layer, theme scene alone; stale cache must not show yesterday's rain as live forever (TTL already bounds freshness; null stays null).
- Empty mood set: a theme with only night photos viewed by day → rotate through everything, never a blank stage.
- Animations off / unfocused window: weather layer holds the same still pose as motifs (one clock), never animates against the viewer's switch.
- Palette retune: every accent/tag still ≥4.5:1 on `textGround` in both evening and day roles; grounds stay near-neutral.

---

### Task 1: Sun-driven daylight

**Files:**
- Modify: `app/src/main/java/com/carteltv/tv/ui/theme/ThemeManager.kt` (daylight, tick loop)
- Modify: `app/src/main/java/com/carteltv/tv/ui/theme/ThemeAmbience.kt:246-253` (delete `dayCast`)

**Interfaces:**
- Consumes: `SunMoonTimes.sunDay(dayStartMs: Long, lat: Double, lon: Double): SunDay` (events = local clock minutes, nullable); `Place.current()` (`data/weather/WeatherService.kt:66`, reads `AppPreferences.weather.weatherLat/Lon`).
- Produces: `ThemeManager.daylight: Boolean` unchanged in name/type — now true sunrise→sunset. Task 2 and 3 read it.

- [ ] **Step 1:** In `ThemeManager`, replace `isDaylight`'s fixed-hour test with one against today's `SunDay`: compute `sunDay` at `refresh()` from `LocalDate.now().atStartOfDay(ZoneId.systemDefault())` millis and `Place.current()`; daylight = current clock minute in `sunrise..sunset`; either null → the old `DAY_START until DAY_END` fallback. Keep `DAY_START/DAY_END` as the fallback constants.
- [ ] **Step 2:** `millisUntilNextDaylightBoundary` targets the next sunrise/sunset clock minute today/tomorrow instead of fixed 8/18; null events → old fixed targets. Recompute `sunDay` when the date turns (the midnight tick already calls `refresh`).
- [ ] **Step 3:** Delete `dayCast` from `ThemeAmbience.kt` (no callers; verified by grep). Remove its `Color` import only if unused after.
- [ ] **Step 4:** Verify: `bash .agents/gradle opencode-themes :app:compileDebugKotlin` → BUILD SUCCESSFUL. Grep `dayCast` repo-wide → zero hits.
- [ ] **Step 5:** Append handover section (what changed, fallback behaviour, not yet on device).

### Task 2: Wallpaper day/night moods

**Files:**
- Modify: `app/src/main/java/com/carteltv/tv/ui/theme/ThemeManager.kt:96-107` (`wallpaper`)

**Interfaces:**
- Consumes: `ThemeManager.daylight` (Task 1); `WallpaperLibrary.photos(theme, kind)`; filename convention `day.jpg`/`night.jpg`/`*_day.jpg`/`*_night.jpg`.
- Produces: mood-filtered scene selection; glamour path and rotation/shuffle untouched.

- [ ] **Step 1:** In `wallpaper`, after the glamour branch, split the scene list: name ends `day.jpg` → day mood, `night.jpg` → night mood, else neutral. Daylight selects day+neutral, else night+neutral; empty selection → the full list. Apply the existing slot/shuffle logic to the selected list only.
- [ ] **Step 2:** Verify: `bash .agents/gradle opencode-themes :app:compileDebugKotlin` → BUILD SUCCESSFUL. Trace by read: summer (day+night) by day → day.jpg only; christmas (single neutral) → unchanged.
- [ ] **Step 3:** Handover update.

### Task 3: Weather truth layer

**Files:**
- Modify: `app/src/main/java/com/carteltv/tv/ui/theme/ThemeManager.kt` (sky holder + watcher)
- Modify: `app/src/main/java/com/carteltv/tv/ui/theme/ThemeMotif.kt` (weather layer; Christmas snow moves out)

**Interfaces:**
- Consumes: `WeatherClient.cachedCurrent(lat, lon): Conditions?` (10-min TTL, stale-on-failure); `Conditions.sky: Sky` (`CLEAR, PARTLY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, STORM`); `ThemeManager.daylight`.
- Produces: `ThemeManager.sky: Sky?` (Compose snapshot state, null until first fetch). Draw-phase readers: the motif scene lambda.

- [ ] **Step 1:** Add `var sky by mutableStateOf<Sky?>(null); private set` to `ThemeManager`. In `start()`, launch an `AppScope.io` loop: `sky = WeatherClient.cachedCurrent(place.lat, place.lon)?.sky` for `Place.current()`, then `delay(10 * 60_000L)`; re-read the place each pass. No fetch when the loop's theme has no motif surface is needed — the cache is shared with Home, cost is one request per TTL.
- [ ] **Step 2:** In `ThemeMotif.kt`, add `private fun weatherLayer(sky: Sky?, daylight: Boolean, cols: List<Color>, u: Float, w: Float, h: Float): MotifScene` returning a scene that draws, all through the existing `mask()` and the shared clock: RAIN/DRIZZLE → ~14 thin 1.5dp streaks falling fast on the photo side (x ≥ 0.40w), alpha ≤0.25; SNOW → the existing Christmas snow loop (26 flakes, same hashes); FOG → one low horizontal wash band drifting slowly, alpha ≤0.10; CLEAR && !daylight → 6 twinkling 4-point stars top right (`starPath(4, 0.20f)`); else nothing. STORM draws nothing.
- [ ] **Step 3:** Compose it in `ThemeMotif`'s `onDrawBehind`: read `ThemeManager.sky` and `ThemeManager.daylight` inside the draw lambda (draw-phase snapshot reads), invoke the theme scene then the weather layer. Build the layer in `drawWithCache` keyed on nothing but size (sky read at draw time).
- [ ] **Step 4:** Remove the built-in snow loop from `christmasScene` (lines ~194-206); bulbs, garland, baubles stay. Christmas snow now arrives only via the SNOW layer.
- [ ] **Step 5:** Verify: `bash .agents/gradle opencode-themes :app:compileDebugKotlin` → BUILD SUCCESSFUL. Read-check: null sky → layer draws nothing; animations off freezes the one clock so the layer holds still.
- [ ] **Step 6:** Handover update.

### Task 4: Own motifs for Eid, Lunar New Year, Diwali

**Files:**
- Modify: `app/src/main/java/com/carteltv/tv/ui/theme/MotifShapes.kt` (new paths)
- Modify: `app/src/main/java/com/carteltv/tv/ui/theme/ThemeMotif.kt` (`sceneFor` + three scenes)

**Interfaces:**
- Consumes: existing path style (unit-space paths scaled at draw, e.g. `crownPath()`), `glow()`, `wash()`, `pass()`, `hash()`, `mask()`, `theme.lights`.
- Produces: `lanternPath(): Path`, `diyaPath(): Path`, `crescentPath(): Path` (internal, unit space); `eidScene`, `lunarScene`, `diwaliScene` private MotifScene builders; `sceneFor` routes EID/LUNAR_NEW_YEAR/DIWALI to them.

- [ ] **Step 1:** Add the three paths in `MotifShapes.kt` matching the file's existing construction style: lantern = rounded rect body with top/bottom caps and a tassel line; diya = shallow bowl with a teardrop flame above; crescent = circle minus offset circle via `PathOperation.Difference`.
- [ ] **Step 2:** `eidScene`: crescent fixed top right (w*0.84, h*0.18, ~40dp, `cols` silver/gold), 4 lanterns drifting slowly upward on the photo side with a gentle sway, glow halos. No Southern Cross, no wattle.
- [ ] **Step 3:** `lunarScene`: 5 red-gold lanterns hanging from the top edge on the photo side at staggered drops, swaying on their own clocks (pendulum like the Christmas baubles), a few rising embers. No fireworks.
- [ ] **Step 4:** `diwaliScene`: a row of 5 diya flames along the lower photo side (y ≈ h*0.62, masked from shelves), each flame flickering on its own clock via the glow brush, slow spark rise above. No fireworks.
- [ ] **Step 5:** Wire `sceneFor`; delete the now-unused `australiaScene` call for EID only (Australia Day keeps it).
- [ ] **Step 6:** Verify: `bash .agents/gradle opencode-themes :app:compileDebugKotlin` → BUILD SUCCESSFUL.
- [ ] **Step 7:** SHIELD: claim DEVICE, hold each of the three themes via Settings › Themes, screenshot Home + themes page, restore Follow-the-calendar, release. Judge against the spec's restraint bar.
- [ ] **Step 8:** Handover update with what was seen.

### Task 5: Palette retune

**Files:**
- Modify: `app/src/main/java/com/carteltv/tv/ui/theme/SeasonalTheme.kt` (palette values + comments only)
- Scratchpad: `C:\Users\matt_\AppData\Local\Temp\opencode\ambience-palettes.py`

**Interfaces:**
- Consumes: `ThemeRoles` derivation (unchanged); `STAGE_MAX_CHROMA = 0.03`, `TEXT_CONTRAST = 4.5f`.
- Produces: retuned `ThemePalette` values; no signature changes.

- [ ] **Step 1:** Write the Python preview replicating `ThemeRoles` (Oklab tone/lift/readableOn, evening + day stages) as the 2026-11-30 session did; print accent/tag contrast and hue angles per theme.
- [ ] **Step 2:** Audit: flag pairs <~20° hue apart (muddy) and accents whose 4.5:1 lift lands off-brand (e.g. neon red → pink). Retune those palettes' primary/secondary/accent only; grounds stay. Update each touched theme's comment to name the new colours.
- [ ] **Step 3:** Re-run preview: every accent and tag ≥4.5:1 on `textGround` in both presentations. Apply the values to `SeasonalTheme.kt`.
- [ ] **Step 4:** Verify: `bash .agents/gradle opencode-themes :app:compileDebugKotlin` → BUILD SUCCESSFUL.
- [ ] **Step 5:** SHIELD spot-check: Christmas + one bright theme (Easter or Valentine's) on Home and themes page; text readable; restore; release.
- [ ] **Step 6:** Handover update with the preview table.

### Task 6: Festival greeting on the day

**Files:**
- Modify: `app/src/main/java/com/carteltv/tv/ui/theme/ThemeScheduler.kt` (new query)
- Modify: `app/src/main/java/com/carteltv/tv/ui/home/HomeDeck.kt:354-369` (`TodaySlide`), `450-475` (`SlideCopy`)
- Modify: `app/src/main/res/values/strings.xml` (greeting strings)

**Interfaces:**
- Consumes: `ThemeScheduler` windows (each has `day`); `SeasonalTheme.roles.accent`; `SlideCopy(label, title, modifier, foot)`.
- Produces: `ThemeScheduler.festivalOn(date: LocalDate, labourDay: LabourDay): SeasonalTheme?` — the winning window's theme iff its `day == date` and it is not EVERGREEN/SUMMER/WINTER, else null. `SlideCopy` gains `labelColor: Color` (default = the current `ThemeSemantics.onMedia.copy(alpha = 0.86f)`).

- [ ] **Step 1:** Implement `festivalOn` by reusing `windowsIn` + the same `minWithOrNull` ordering as `themeOn`, then the day equality and season exclusion.
- [ ] **Step 2:** Add one string per festival theme: `theme_greeting_christmas` "Merry Christmas", `theme_greeting_new_year` "Happy New Year", `theme_greeting_australia_day` "Happy Australia Day", `theme_greeting_valentines` "Happy Valentine's Day", `theme_greeting_easter` "Happy Easter", `theme_greeting_anzac_day` "Lest we forget", `theme_greeting_kings_birthday` "Happy King's Birthday", `theme_greeting_halloween` "Happy Halloween", `theme_greeting_melbourne_cup` "Happy Melbourne Cup Day", `theme_greeting_labour_day` "Happy Labour Day", `theme_greeting_lunar_new_year` "Happy Lunar New Year", `theme_greeting_diwali` "Happy Diwali", `theme_greeting_eid` "Eid Mubarak". Sentence case as written; no emoji.
- [ ] **Step 3:** `TodaySlide`: compute `festivalOn(today, ThemeManager.settings.labourDay)`; when non-null, label = its greeting string and `labelColor = theme.roles.accent`, else weekday and the default colour. Pass `labelColor` through `SlideCopy`.
- [ ] **Step 4:** Verify: `bash .agents/gradle opencode-themes :app:compileDebugKotlin` → BUILD SUCCESSFUL. Read-check: Dec 25 → CHRISTMAS greeting; Dec 26 → null (Boxing Day is not the window day); Mar 17 → null (EVERGREEN excluded).
- [ ] **Step 5:** Handover update; note the greeting is date-gated and not device-verified until the day itself (or a reviewed dry run).

### Task 7: Photo collections (sourcing tail)

**Files:**
- Create: `app/src/main/assets/wallpapers/<theme>/scene/*.jpg` (4–6 per theme, day/night naming)
- Modify: `docs/photo-credits.md` (scene table rows)

**Interfaces:**
- Consumes: Task 2 mood naming (`*_day.jpg`/`*_night.jpg`); `WallpaperLibrary.scan` lists assets automatically.
- Produces: rotating sets per theme; no code changes.

- [ ] **Step 1:** Source current season first (Christmas, New Year, Summer, Australia Day), then calendar order. Wikimedia Commons CC0/CC-BY preferred (photographer + title credit), else Pexels/Unsplash per the existing tables. Festival-appropriate, dark enough for the stage, no people as subject.
- [ ] **Step 2:** Crop 16:9, resize 1920x1080, subject right, backdrop continued left; JPEG ~200–400 KB. Name by mood where the festival has both faces.
- [ ] **Step 3:** Add every file to `docs/photo-credits.md` with photographer and source/title.
- [ ] **Step 4:** Verify: `bash .agents/gradle opencode-themes :app:compileDebugKotlin` (asset packaging) + read-check `WallpaperLibrary.bundled` picks the folder up; SHIELD themes-page preview shows the new photos.
- [ ] **Step 5:** Handover update; note APK size delta.

### Task 8: Full device pass and handover

**Files:**
- Modify: `docs/handover/CONSOLIDATED.md` (final section)

- [ ] **Step 1:** Claim BUILD + DEVICE. `bash .agents/gradle opencode-themes :app:assembleRelease` → BUILD SUCCESSFUL; sign arm64 APK with the debug keystore; `adb install -r`.
- [ ] **Step 2:** Drive Home + Settings › Themes with keyevents; screenshot: Christmas (current season) evening and day presentations, one theme per new motif (Eid, LNY, Diwali), one retuned bright theme, the themes chooser. Check focus never lost, text readable, weather layer matches the live feed (note any path the weather didn't exercise).
- [ ] **Step 3:** Restore Follow-the-calendar and prior settings; release DEVICE; post DONE to mailbox.
- [ ] **Step 4:** Final handover: what was seen on the panel, what was only compiled/previewed, open risks.