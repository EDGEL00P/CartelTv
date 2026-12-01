# Living ambience: seasonal themes that follow the real sun and sky

Date: 2026-12-01. Status: **superseded 2026-12-01 21:05** — the seasonal motif and its
live-weather layer were removed from the app; this document is kept as design history, not a
current instruction. See `docs/handover/CONSOLIDATED.md`.
Mailbox name: opencode-themes. Handover: `docs/handover/CONSOLIDATED.md`.

## Intent

The 16 theme presets look competent but behave identically: one wallpaper each for most themes,
a hardcoded 08:00–18:00 daylight window, three themes wearing borrowed motifs. The user wants each
theme beautiful and genuinely personal to its festival or season — look and behaviour — with no
AI slop: real credited artwork, live data only, restraint over effects.

Research behind it: the "layers parameterized by truth" scene pattern (VP0 weather-scene guide,
Atmos weather app), Apple TV's Aerials/Snoopy craft (real footage, one idea per scene, restraint),
sun-tracking apps treating dawn/golden hour/dusk as design material, and the open-source
`cleanyourtv-ui` launcher (rotating credited photo collections per festival, day-mood wallpapers,
greetings that expire). The advanced move is available cheaply because the app already computes
sun events and holds live weather.

## Goals

1. Light follows the real sun: the day/evening stage presentation and the day/night wallpaper
   choice driven by `SunMoonTimes`, not fixed hours.
2. A weather truth layer: the ambience reacts to live conditions (rain, snow, fog, clear night)
   over the theme's own motif. No data → no weather layer, never fake weather.
3. Per-theme identity: Eid, Lunar New Year and Diwali get their own motifs; palettes retuned;
   4–6 credited scene photos per theme so the existing 30-min rotation has substance.
4. Festival greeting on the day itself, in the theme accent, gone tomorrow.

## Non-goals / anti-goals

- No icon skins, no nav changes, no focus-system changes.
- No generated images. Photos: Wikimedia Commons CC0/CC-BY, Unsplash or Pexels, per the existing
  convention in `docs/photo-credits.md`; every file credited there.
- No new settings toggles. The existing motif-animation switch and wallpaper order/shuffle govern
  the new layers too. No config-driven theme-pack machinery.
- No tint over the wallpaper photo: the viewer asked for it clean (see the knockout comment in
  `ThemeAmbience.kt`). The neutral knockout and stage veils stay as they are.
- No fake atmosphere: a weather effect appears only when the live feed says so. Christmas snow
  becomes truth-driven, not permanent.
- Would make it fail even if it "works": cartoon effects, synchronized pulsing, anything that
  fights the artwork or the focus state, contrast regressions, APK bloat without curated quality.

## Constraints

- SHIELD is API 30: no AGSL runtime shaders, no `RenderEffect`. Canvas draw only, on the existing
  shared 30 fps motif clock (`ThemeMotif.kt`), stateless hashed particles, nothing allocated in
  the draw path.
- `ThemeRoles` derives every ink and lifts accent/tag to 4.5:1 automatically; palette retunes keep
  the near-neutral tinted grounds (device-verified 2026-11-30) and the derivation untouched.
  No test suite exists and none may be recreated; contrast is checked with a Python copy of
  `ThemeRoles` in the session scratchpad, as the 2026-11-30 session did.
- One shared Gradle build dir: `bash .agents/gradle opencode-themes <args>`. Device claim/release
  via the mailbox `DEVICE` convention; another input source was using the SHIELD at 00:17 — check
  before driving.
- Assets: 1920x1080 JPEG, subject on the right, backdrop continued left (the blur/glass sits
  left). Budget roughly 200–400 KB per photo.

## Approaches considered

- **A — Craft pass (look only):** palette retune, own motifs for the three borrowed scenes, photo
  collections. Smallest risk; the TV behaves exactly as now. Rejected: user said "both".
- **B — Seasonal personality:** A plus light-aware wallpapers and festival greetings.
- **B+ — Living ambience (chosen):** B plus the weather truth layer and sun-event-driven light.
  The app already has `SunMoonTimes.sunDay(midnightMs, lat, lon)` (offline, ~1 min accuracy,
  returns dawn/sunrise/noon/goldenAm/goldenPm/sunset/dusk as local clock minutes, nullable at
  polar extremes) and `WeatherClient.cachedCurrent(lat, lon)` (Open-Meteo, keyless, 10-min TTL
  shared cache, stale-on-failure, null when never fetched). No new data sources.
- Config-driven theme packs (cleanyourtv-style `config.json`): rejected as speculative machinery.

## Design

### 1. Sun-driven light (`ThemeManager.kt`)

- `daylight` becomes sunrise→sunset from `SunMoonTimes.sunDay` for the weather place
  (`Place.current()`, same source HomeScreen uses). Null events (polar night/midnight sun) fall
  back to the current fixed 8–18 window. The tick loop already wakes at daylight boundaries;
  recompute the boundary from the sun events instead of fixed hours.
- `dayCast(hour)` in `ThemeAmbience.kt` has no callers: delete it. The sun's effect is carried by
  the day roles and the wallpaper mood, not a tint over the clean photo.

### 2. Wallpaper moods (`ThemeManager.wallpaper`, `Wallpapers.kt`)

- Scene photos named `*_day.jpg` / `*_night.jpg` (or `day.jpg`/`night.jpg`, the existing
  convention) form two moods. Daylight selects the day set, night the night set; a theme with
  only one mood rotates through everything, exactly as today. Glamour photos are mood-agnostic.
- The 30-min slot rotation, shuffle/order settings and crossfade stay untouched.

### 3. Weather truth layer (`ThemeMotif.kt`, new `AmbienceSky` state)

- One holder fed from `WeatherClient.cachedCurrent` on a ~10-min cadence (the TTL), started in
  `ThemeManager.start` beside the wallpaper scan; exposed to the motif draw. Null → layer absent.
- Effects, all masked out of the hero copy and shelves like existing particles, all holding a
  still pose when animations are off:
  - RAIN/DRIZZLE: sparse thin streaks down the photo side, low alpha.
  - SNOW: slow white fall. Christmas's built-in snow becomes this layer (bulbs and garland stay).
  - FOG: one low, slow wash band on the photo side.
  - CLEAR at night: a few twinkling stars top-right.
  - Everything else (cloud, storm, thunder): nothing. Restraint is the design.
- The theme's own motif always draws; weather composes over it, never replaces it (except
  Christmas snow, which moves into the layer).

### 4. Per-theme identity

- New scenes in `ThemeMotif.kt`, new paths in `MotifShapes.kt`:
  - EID: crescent top-right, a few lanterns drifting slowly (replaces the Southern Cross scene).
  - LUNAR_NEW_YEAR: red-gold lanterns swaying on strings, rising embers (replaces fireworks).
  - DIWALI: a row of diya flames low on the photo side with slow spark rise (replaces fireworks).
  - New Year keeps fireworks (its own).
- Palette retune in `SeasonalTheme.kt`: keep grounds and derivation; adjust accent/secondary hue
  relationships where two colours read muddy (<~20° apart) or a neon lifts to an off-brand shade.
  Every change checked in the Python contrast preview before it lands.

### 5. Photo collections (assets + `docs/photo-credits.md`)

- 4–6 scene photos per theme, day/night pairs where the festival has a day and night face
  (Christmas markets by day, lights by night; fireworks only at night). Current season first:
  Christmas, New Year, Summer, Australia Day; then the rest in calendar order.
- Sourced from Wikimedia Commons (CC0/CC-BY, credit photographer + title) or Pexels/Unsplash per
  the existing tables. Cropped 16:9, 1920x1080, subject right. No people as subject in scenes.

### 6. Festival greeting (`ThemeScheduler.kt`, Home stage eyebrow, `strings.xml`)

- `ThemeScheduler` exposes whether today is the winning window's day. On that day the Home stage
  eyebrow reads the festival greeting ("Happy Diwali", "Merry Christmas") in the theme accent;
  any other day it stays as it is. Seasons (Summer, Winter, Evergreen) never greet.
- One string per greeting theme; sentence case; no emoji.

## Verification

- Per phase: `:app:compileDebugKotlin` green; palette changes through the Python preview (4.5:1).
- Visual phases: `assembleRelease`, sign, install on the SHIELD, drive with keyevents, screenshot
  Home + themes page for each changed theme in both day and evening presentations; check the
  weather layer against the live feed (or note it untested if conditions don't cooperate).
- Restore Follow-the-calendar and the prior theme settings; release the device; handover note.

## Left to the builder

- Exact holder/wiring shape for the weather state (CompositionLocal vs ThemeManager property).
- Greeting eyebrow placement details on `DeckStage`/`HomeDeck`.
- Photo selection and cropping judgement, within the conventions above.
- Phase order within the design (suggested: 1+2, 3, 4, 6, 5 last as the long sourcing tail).

## Calls I made (check while reading)

- Delete `dayCast` rather than wire it: no tint over the clean photo was a prior user decision.
- No new toggles; existing animation and wallpaper settings govern everything new.
- Storm/thunder get no effect — restraint over spectacle.
- Christmas snow becomes live-truth-only (no snow when the feed says clear).