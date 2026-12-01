# Premium techniques that cost nothing

*Status: research · Owner: repo maintainer · Last verified: 2026-12-01*

A triage of advanced UI and UX techniques and free-tier data sources that would raise this build, filtered
through what the box, the dependency set and this repo's own design rules actually permit. Most of what the
web presents as "premium" is either API-gated above the development SHIELD or banned by
`docs/design/screen-grammar.md`. Those are listed too, with the reason, so nobody plans around them twice.

This page is research, not a plan of record. Nothing here is implemented.

## How to read this

Four gates decide every row. A technique that fails one is out, however good it looks:

| Gate | Value here |
|---|---|
| **Device** | SHIELD `mdarcy`, Android 11 / **API 30** (`docs/primitive-feasibility.md`) |
| **SDK** | `minSdk 30`, `targetSdk 36`, `compileSdk 37.1` (`app/build.gradle.kts`) |
| **Libraries** | Compose BOM `2026.11.01` → ui / foundation / animation **1.13.0**, material3 1.5.0, tv-material 1.1.0; Media3 **1.11.1**; Coil **3.6.3** (`gradle/libs.versions.toml`) |
| **Policy** | matte stage (no blur behind content), one accent, one spring, 150/200/300 ms, radii 6/8/12/16, no new family, no sample data, `Color(0x…)` only in `ui/theme/` |

The API 30 device is the constraint people get wrong. Compose 1.13 ships progressive blur, mesh gradients and
polygon shapes; none of the blur paths run here, and the screen grammar would not allow them anyway.

Effort is S (a day's worth inside one file), M (a screen's worth), L (a subsystem).

## Accepted — UI (visual)

### 1. Automatic optical sizing on the two bundled masters — S

`ThemeSpec.Font.flex()` hardcodes `OPSZ_TEXT = 18` for the text master and `OPSZ_DISPLAY = 36` for the
display master, then builds one family each. So a 14 sp label and a 26 sp heading in the same master share a
single optical size, and neither follows the viewer's 80–140 % text scale.

Compose exposes the axis directly: `FontVariation.opticalSizing(textSize)` sets `opsz` from a font size, and
1.13 adds merge overloads to `FontVariation.Settings` so a base axis set can be overridden per role. CTV Sans
is a subset of a variable face that carries `opsz`, so the data is already in `res/font`.

Build three optical buckets instead of two — text ~18, subhead ~24, display ~36 — and select by
`ThemeSpec.Type` role, cached by `(bucket, weights)`. The result is the thing that actually reads as
"premium type": correct aperture and stroke contrast at every rung, at 100 % and at 140 %.

Risk: `FontFamily` construction is not free. Cache it; do not build a family inside a composable. Bucketing
rather than one family per size keeps the cache bounded to three.

### 2. `LineHeightStyle.Mode.PerLine` — S

New in Compose 1.13. Computes line height per line instead of per paragraph, so lines with taller glyphs or
mixed sizes no longer collide with their neighbours.

This build has three places with mixed sizes or the accessibility face on one line: the Shelf readout
(`FocusFacts` label + facts), the Board scorebug line in `ui/components/BoardReadout.kt`, and the Stage hero
at 130 % with a body-face synopsis. Apply `LineHeightStyle(…, mode = PerLine)` to those styles only — it costs
more layout work than fixed leading, so it is not a blanket default.

### 3. `VectorPainter` draw-cache sharing — S

Compose 1.13 shares rasterised draw caches across painters rendering the same static `ImageVector` at the same
size and configuration, on by default via `ComposeUiFlags.isVectorDrawCacheSharingEnabled`. It only pays off
if the vector is reused rather than rebuilt.

`ui/theme/PhosphorIcon.kt` is the single icon family. Audit it for vectors constructed per call; hoisting them
to stable top-level values turns every repeated glyph in a rail or a board into one rasterisation. Free, and
it is the kind of win that shows up as rail scroll smoothness rather than as a screenshot.

### 4. Window-based prefetching for rails — M

1.13 makes `LazyLayoutCacheWindow` stable and moves the cache-window configuration onto the lazy layout
composables instead of the state object; window-based prefetching replaces item-based prefetching in lists,
grids and staggered grids.

Every shelf in this app is a lazy rail of remote posters. Poster pop-in during a fast D-pad traverse is the
most visible cheapness in a TV UI. Setting an explicit cache window on the shelf and board layouts is a
config change with a real perceived-speed payoff, and it composes with the existing "request images at slot
size" rule.

### 5. `computedStateOf` instead of `derivedStateOf` — S

1.13 adds a lighter alternative for derived values read from frequently changing state: no caching, less
overhead. Anything reading focus index, scroll offset or the clock should use it; keep `derivedStateOf` where
the computation is genuinely expensive. Small, but it is on the hot path of every focus event.

### 6. Faster, outline-correct `Modifier.border` — S

1.13 gives `Modifier.border` a faster implementation and consistent use of outline size when drawing borders.
The house focus ring is a 3 dp `border` and the spec tag is a `CutCornerShape`. Rebuilding against 1.13 is
free; just re-check that the ring still lands cleanly on cut corners at 140 % text.

### 7. Stable `FlexBox` for the fact and chip rows — S

`FlexBox` is stable in 1.13 and, per Google, supersedes `FlowRow`/`FlowColumn` in new code. The rows that wrap
today — hero facts, the guide's filter band, the sports chip row — are exactly its case, and at 140 % text
wrapping is where the layout currently gets tight.

## Accepted — UX (interaction)

### 8. Deterministic focus: `requestScrollToItem`, not `animateScrollToItem` — M · highest value

The known open defect in the brief is *"one focus-ring defect at launch/Back is still open"*. Focus is the
entire interface here, so this outranks every visual item below.

The pattern, from a shipped Compose-for-TV app's field notes and the TV navigation guidance:

- `LazyListState.requestScrollToItem(index)` places the item without an animation fight; `animateScrollToItem`
  is what loses the race with `bringIntoView` during an entrance.
- `FocusRequester` is owned by the state holder, created with `remember` and attached to a stable node,
  requested from an effect after layout — never created inside a changing list item and never requested
  during composition.
- Persist identifiers (the focused item's key), not requester instances.
- Explicit `Modifier.focusProperties { enter/exit }` at region boundaries, so Down from a hero lands on the
  intended card instead of by centre-distance. Compose's geometric search is the wrong tool at almost every
  screen boundary.

The repo has one `BringIntoViewRequester` (`ui/settings/SettingsThemes.kt`).

**Landed 2026-12-01:** every identity restore now uses `requestScrollToItem` — `restoreKeyFocus`'s five callers
(`LiveGrid`, `LiveHorizon`, `SearchScreen`, `SportsBoard`, `YouTubeSearch`) and the rail wrap in
`RailBehavior.kt`. The explicit `focusProperties { enter/exit }` region edges are still to do: the shell already
wires the bar-to-content edge by hand (`ShellChrome` 332/370), so the remaining work is the interior boundaries
of the Stage and Board, which needs a device to judge.

### 9. Debug-only focus reachability HUD — S

`docs/primitive-feasibility.md` already records the verdict: the focus engine is feasible, Compose gives
requesters but not a policy, and *"the repo has no tests, so the reachability check must be debug-only"*. A
debug overlay that walks the focus graph from the initial focus and reports unreachable controls turns every
future screen change into a check instead of a guess.

**Landed 2026-12-01, first slice:** `ui/debug/FocusDiagnostics.kt` catches the failure class the brief
still lists as open — a content route, no modal, and no node holding focus for 40 frames — and records the
state that produced it (route, dock section, whether the shell still remembers a content target, modal count)
in one log line plus a debug-only badge. The ad-hoc `FocusAudit` tracing is now debug-gated. The full reachability
sweep is still to do; it needs a focus graph walk, not a watchdog.

### 10. Shared element transitions: card → detail — M · the one big visual win

`SharedTransitionLayout` + `Modifier.sharedBounds` are stable, need API 21+, and are used nowhere in this
repo (verified: no `SharedTransitionLayout`, `sharedElement` or `sharedBounds` in `:app`).

The transform that fits this product is the container transform: the focused poster's bounds become the Stage
hero's bounds, carrying the artwork into the title page. It is the same beat the screen grammar already asks
for — one content response per route change — so it *replaces* the entrance, it does not add to it.

Constraints to hold:

- `sharedBounds` for visually different content (poster plate → hero art); `sharedElement` only when the
  content is genuinely the same.
- No automatic `ContentScale` animation and no shape animation: both snap. Compose does not interpolate
  them, so do not design a morph that depends on it.
- No View interop — this rules it out for anything wrapping `AndroidView`, including `TvDialog` panes.
- Under `ThemeAccessibility.systemAnimationsRemoved` the transform must fall back to the instant path.
- Needs one `SharedTransitionLayout` above `ui/nav/NavHostLayer.kt`. It is a wrapper, not a navigation
  library, so it does not disturb the `SnapshotStateList<Route>` design.

### 11. OLED burn-in guard — M

Recorded as *Feasible, not implemented, no platform dependency*. A slow sub-pixel drift on the static chrome
(the bar's clock, the scorebug, the dock labels) and a dimming floor after long idle preserve a panel that
costs more than the TV. It reads as a premium setting because it is one, and it costs nothing but a
`graphicsLayer` translation on a long timer plus a preference.

It must respect the motion budget: it runs at idle only, stops on the first key, and is off under reduced
motion.

### 12. Caption appearance presets — S

Live captions already exist. TV ships no user-facing caption style in this app; `CaptionStyleCompat` and the
existing caption renderer make font scale, edge style and window an option row rather than new plumbing.

## Accepted — free data and features

### 13. SkipDB as the skip-segment source (outro, preview, offset-aware) — S

`data/chapters/IntroSkipDatabase.kt` reads `api.introdb.app/segments`, which returns `intro`, `recap` and
`outro`. `ChapterSkip` gets no "next time on" and no end-credits variant it can act on, and the request sends
no stream duration.

SkipDB (`api.skipdb.tv`) reads without a key at 120 req/min, is ODbL-licensed data, and adds:

- four segment types — `intro`, `recap`, `outro`, `preview`;
- an explicit "confirmed, this episode has none" sentinel, distinct from "not submitted";
- `?duration=` stream-aware matching that **shifts timestamps** when a copy has a different lead-in or logo —
  which is the normal case across IPTV lines;
- a 5 s floor and per-type ceilings, which the current `MIN_MS..MAX_MS` guard already approximates.

This is the single cheapest feature upgrade in this document: one URL builder and one parser, both already
isolated behind `SkipRef` and `ChapterSkip.Segment`.

### 14. TVmaze for episode alerts on add-on-only titles — M

The brief lists this as an open gap: *"new episode alerts for add-on-only titles (the scheduler scans Trakt's
calendar)"*. TVmaze is free and **keyless** (≥20 calls / 10 s per IP), and its data is CC BY-SA — attribution
required, redistribution of a derived database is not.

Use it only where Trakt has no entry: title search to resolve the TVmaze id, then the episode list for air
dates, cached on disk. Rate limiting is per IP and generous for this volume, but the search endpoint is the
one call that costs real budget, so cache the id mapping.

### 15. Trickplay scrub thumbnails via Media3 Inspector — L · biggest effort, biggest signal

`engine/trickplay/` exists and is empty. Media3 1.11.1 now exposes `androidx.media3.inspector.FrameExtractor`
(`media3-inspector`, `media3-inspector-frame`): an `AutoCloseable` frame extractor with HDR support, effects
and custom decoder selection, plus `getThumbnail()` for a representative frame.

That makes a storyboard — one sprite sheet plus a time→region table — generatable on device, with no server
and no paid transcoder, which is what a scrub preview needs. It is the most recognisably "premium" player
feature left on the table.

The risk is the decoder, not the API. `DecoderBudget` exists precisely because this box has few hardware
sessions; a frame sweep must never run during playback, must use its own extractor, must be capped in
resolution, and belongs in `WorkManager` per title with the sheet cached beside `CatalogDiskCache`. Treat
"extract on the SHIELD, on a 4K HEVC line" as the thing to prototype first, not the seek-bar drawing.

## Rejected, and why

The web calls most of these premium. Here they are gated twice — once by the box, once by the design system.

| Technique | Gate that kills it |
|---|---|
| Progressive blur (`Modifier.blur { … }`, `BlurRadiusSpec`) | **API 33**; renders unblurred on API 30. Also banned: the matte stage has no blur behind content. |
| Uniform `Modifier.blur`, `RenderEffect` | **API 31**. Same policy ban. |
| Backdrop blur (`RenderNode.setBackdropRenderEffect`) | **API 37.2**. |
| `DialogProperties.blurBehindRadius` / `backgroundBlurRadius` | API 31+, and panes are 100 % opaque by spec. |
| Glassmorphism / Haze-style libraries | Policy ban (decorative filler, unmotivated blur). The screen grammar retired exactly this. |
| Mesh gradients / `drawMesh` | **Android 14 (API 34)**, and "no colour-to-colour gradients" is a written rule. |
| `PolygonShape` / `MorphPolygonShape` | Runs on API 30 and is free, but every shape here comes from `ThemeSpec.Card` (6/8/12/16) and nothing is fully rounded. A morphing star is a mascot, not chrome. |
| tvOS-style parallax "lockup" on focused art | Banned: no parallax on card art. |
| Autoplaying hero trailers or previews | Banned in `screen-grammar.md`; also a battery and bandwidth cost with no payoff at 10 feet. |
| Predictive back system animations | Android 15+ for the system animation, and a TV remote has no back gesture. In-app `BackHandler` ordering is the real work. |
| `Modifier.interactionBarrier()` | Reverted from the public API surface in 1.13. Do not plan on it. |
| Monet / dynamic colour from the wallpaper | Build-enforced ban on `MaterialTheme.colorScheme`; a TV has no wallpaper to sample. |
| Poster-derived dominant colour as a stage tint | Breaks "one accent per screen" and "seasonal colour is ambience, not chrome". Team and league colours stay the only data colours. |
| Free third-party EPG grabbers (iptv-org, i.mjh.nz) | Six source slots already exist with evidence-tier matching and deliberate refusals. Adding scraped guides trades a licence question for a duplicate-channel question. Evaluate before adopting. |
| Audio loudness normalisation | ExoPlayer ships no public loudness normaliser; `media3-effect` handles video, `SonicAudioProcessor` handles speed and pitch. Not free, not claimed. |

## Recommended order

1. **Focus correctness** (#8, #9) — closes a known defect and is the highest-value item in the document.
2. **Typography** (#1, #2) — every screen, one file, immediate difference at 140 %.
3. **Rail prefetch and state cost** (#3, #4, #5) — perceived speed on the paths people traverse most.
4. **SkipDB and TVmaze** (#13, #14) — two documented gaps closed with free data.
5. **Shared element card → detail** (#10) — the one large visual transition the motion budget allows.
6. **Trickplay** (#15) — prototype the extractor on the SHIELD before designing the scrub bar.
7. **Burn-in guard and caption presets** (#11, #12) — comfort and accessibility polish.

## Sources

| Topic | Source |
|---|---|
| Compose 1.13 release (progressive blur, polygons, per-line height, vector cache, `computedStateOf`, FlexBox) | <https://developer.android.com/blog/posts/jetpack-compose-november-2026-release> |
| Compose UI release notes (API additions, `interactionBarrier` revert) | <https://developer.android.com/jetpack/androidx/releases/compose-ui> |
| Blur API level requirements (31 uniform, 33 progressive) | <https://developer.android.com/develop/ui/compose/graphics/blur/overview> |
| Mesh gradients and backdrop effects | <https://developer.android.com/events/dev-summit/talks/elevate-your-apps-with-the-latest-graphics-features-in-jetpack-compose-and-android.txt> |
| Shared element transitions and their limits | <https://developer.android.com/develop/ui/compose/animation/shared-elements> |
| Variable fonts and `FontVariation` axes | <https://developer.android.com/develop/ui/compose/text/fonts> |
| Android TV layout, cards and typography guidance | <https://developer.android.com/design/ui/tv/guides/styles/layouts> · <https://developer.android.com/design/ui/tv/guides/components/cards> · <https://developer.android.com/design/ui/tv/guides/styles/typography> |
| TV focus and navigation principles | <https://developer.android.com/training/tv/get-started/navigation> |
| TV UX practice at 10 feet | <https://www.smashingmagazine.com/2025/09/designing-tv-principles-patterns-practical-guidance/> |
| D-pad focus architecture, deterministic bring-into-view | <https://hrsjournal.tech/en/android-tv-engineering/android-tv-dpad-focus-architecture> · <https://github.com/iFan6oy/tv-focus-navigation-kit> |
| Media3 1.11 `FrameExtractor` in `media3-inspector` | <https://developer.android.com/jetpack/androidx/releases/media3> |
| SkipDB open API and segment model | <https://skipdb.tv/docs> |
| TheIntroDB API (current source in `IntroSkipDatabase`) | <https://theintrodb.org/docs> |
| TVmaze free API and rate limit | <https://www.tvmaze.com/api> |
| TMDB free-tier terms (non-commercial only) | <https://apileague.com/articles/best-movie-api> |
| TV app quality guidelines (PiP, media, resumed watching) | <https://developer.android.com/docs/quality-guidelines/tv-app-quality> |
| Coil 3 transitions between requests | <https://coil-kt.github.io/coil/changelog> |
