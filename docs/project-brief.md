# Project brief

*Status: current · Owner: repo maintainer · Last verified: 2026-12-01*

An orientation document for a reader (human or model) who has never seen this repository. It says
what CartelTV is, how the code is laid out, which files carry the important decisions, and in what
order to read them. It restates nothing that another page owns: `docs/playback.md`,
`docs/epg.md`, `docs/design/screen-grammar.md` and the ADRs remain the authority for their areas.

## What it is

CartelTV is an **Android TV launcher and streaming app**. It replaces the stock launcher (it
declares `android.intent.category.HOME`) and plays both live IPTV and on-demand video from
provider feeds, in one Compose for TV shell.

| Fact | Value |
|---|---|
| Package | `com.carteltv.tv` |
| Version | `0.8.2-blend` (`app/build.gradle.kts`); versionCode derived from the name (802), each per-ABI APK raised by its index (+1 to +4), universal APK unchanged |
| Platform | Android TV / leanback; `minSdk 30`, `targetSdk 36`, `compileSdk 37.1` |
| Language / UI | Kotlin 2.3.0, Jetpack Compose for TV (BOM 2026.11.01), AGP 9.4.0, JVM target 21 |
| Playback | Media3/ExoPlayer 1.11.1 plus local FFmpeg-audio and dav1d AV1 decoder AARs |
| Native | CMake + `third_party/libdovi` (Dolby Vision P7→P8.1 RPU rewrite) |
| Licence | GPL-3.0 (`LICENSE`), derived work attributed in `NOTICE` |
| Development target | NVIDIA SHIELD, Android 11 / API 30, `192.168.8.242:5555` |
| Size | about 480 Kotlin files in `:app`, plus 13 in `:core:*` |

## What it does, by surface

The dock (`ui/nav/ShellChrome.kt`, `nav/SectionNav.kt`) is the product's spine. Each section is one
`Route` rendered inside the shell Activity.

| Section (`AppSection`) | Screens | Where its data comes from |
|---|---|---|
| Home | `ui/home/HomeScreen.kt`, `HomeDeck.kt`, `HomeShelves.kt` | Watch Next rows and its own recents, saved library plus the Trakt watchlist, Trakt's episode calendar, holidays, weather, live sport, YouTube trending, then the catalogue shelves |
| Live TV | `LiveTvLaunch()` in `ui/live/LiveGuide.kt` | tunes straight to the last-watched live channel, full screen; with no provider it falls back to the guide page |
| VOD | `ProviderVodContent()` in `ui/catalog/VodBrowse.kt` | the line's own VOD and series, under a movie/series sub-nav |
| Guide | `GuideContent()` in `ui/live/LiveGuide.kt`, drawing `LiveHorizon.kt` (rail) or `LiveGrid.kt` (grid) | XMLTV guides, `EpgIndexDatabase` (SQLite + FTS4) |
| Sports | `ui/sports/ScoresScreen.kt`, `MatchCentre.kt`, `SportsBoard.kt` | ESPN scoreboards, channels found through the guide |
| Sports guide | `SportsGuideScreen()` in `ui/live/SportsGuide.kt` | `sports-guide.json` fixtures joined to channels |
| Weather | `ui/weather/WeatherScreen.kt`, `RadarView.kt`, `StormView.kt` | METAR observations (`aviationweather.gov`), NWS alerts, radar, satellite, lightning, tides, marine |
| Movies | `MoviesContent()` in `ui/catalog/VodBrowse.kt`, detail in `DetailScreens.kt` | add-on and debrid film catalogue, then streams |
| TV shows | `SeriesContent()` in the same file, detail in `DetailScreens.kt` | add-on and debrid shows, seasons, episodes |
| Library | `ui/catalog/LibraryScreen.kt` | saved library, Trakt watchlist |
| Discover | `ui/catalog/DiscoverScreen.kt` | TMDB/Stremio discovery rows and shelves |
| YouTube | `ui/youtube/*` | YouTube API with the viewer's own OAuth, custom Media3 data source |
| Music | `ui/youtube/YouTubeMusicScreen.kt` | YouTube Music browse |
| Recents | `ui/recents/RecentsOverlay.kt` | recently used apps, `UsageStatsManager` history |
| Search | `ui/search/SearchScreen.kt` | provider catalogue, online search sources, installed apps |
| Browser | `ui/browser/BrowserScreen.kt` | in-app `WebView` |
| Settings | `ui/settings/*` | preferences, accounts, playback, themes, about |

`AppSection` in `nav/SectionNav.kt` is the dock's registry and lists exactly these seventeen. Routes
outside the dock — the title pages (`Route.Meta`, `Movie`, `Series`), `Route.Login` and the
`Route.Player` command — carry no rail. `ui/nav/NavHostLayer.kt` is the authority on which composable
each route opens. The bar's Apps folder is a panel rather than a section (`ui/apps/AppsSheet.kt`), and
the player is a separate Activity (`PlayerHostActivity`, `ui/player/*`).

Around them: recording (`recording/`), score and kickoff alerts (`alert/`), the phone companion
(`companion/`), the screensaver (`ui/screensaver/`), voice/assistant (`voice/`), the self-updater
(`update/ReleaseUpdater.kt`), the debloat Cleaner (`data/cleaner/`), and key remap
(`data/remap/KeyRemapService.kt`, an accessibility service).

## Architecture

One shell Activity (`MainActivity`), no fragments, no navigation library: `nav/Nav.kt` is a
`SnapshotStateList<Route>` with per-dock-section stacks and process-death restore, and
`ui/nav/NavHostLayer.kt` dispatches routes to composables. Everything else is a Compose route inside
that shell, except three dedicated Activities: `PlayerHostActivity` (playback and PiP),
`MultiViewActivity` (up to four tiles) and `SleepTimerActivity`. State is plain objects and Compose
state (`AppPreferences`, `Profiles`, repositories); there is no DI framework and no ViewModel layer
(no `ViewModel`, Hilt or navigation dependency is declared).

```
MainActivity (shell, keys, overlays)
  └─ ShellChrome (top bar: titles, clock, weather, profile, Apps folder)
  └─ NavHostLayer ── Route ──▶ one screen composable
        └─ data/*  (providers, EPG, catalogue, sports, weather, YouTube, debrid, trackers)
              └─ core:network (HTTP transport, retry, URL rules) + core:common (scope, coroutine, QR)
  PlayerHostActivity ──▶ ui/player/PlayerScreen.kt ──▶ buildCartelPlayer (Media3)
```

Data flow is pull-based: screens call repositories, which call clients over `OkHttpTransport`;
results land in Compose state or in on-disk caches (`CatalogDiskCache`, `ScoreboardSnapshotStore`,
`EpgIndexDatabase`, `TileCache`). Credentials go through `engine/stability/SecretVault.kt`
(Keystore AES-256-GCM, AAD-bound `enc2:` envelopes).

## Subsystems worth understanding first

### Playback (`engine/`, `ui/player/`)

Every video surface builds its player through `buildCartelPlayer`, so renderers, tracks and
buffering cannot drift apart. Above stock Media3: a lenient HLS lane with playlist repair, custom
TS flags (`DefaultTsPayloadReaderFactory`), Dolby Vision extractors and the native dovi bridge,
TrueHD/MAT bitstream packing, HDR10 SEI handling, live captions, chapters. There is no trick-play
thumbnail lane: `engine/trickplay/` exists but is empty. Failure handling is a bounded ladder: fail
fast inside the player (`LiveLoadErrorPolicy`), then reload, copy-switch and source-switch under a
30 s budget (`ChannelTuneRecoveryPolicy.BUDGET_MS`), with jittered backoff from
`StreamReconnectPolicy(jitter = 0.25)` in `core:network`. Read `docs/playback.md`, then ADR-0001 and
ADR-0002, then the files listed there.

### Guide (`data/xtream/Epg*.kt`, `GuideModel.kt`, `EventSlots.kt`)

The provider's guide first, then extras the viewer adds, up to six sources in all
(`EpgSync.MAX_SOURCES`, so five extras). A download streams into a staging table and only replaces
the covered channels when it completes; the guide is due every 6 hours, retried 30 minutes after a
failure, and a scheduled run yields the line to a playing stream. Matching applies viewer overrides
first, then five evidence tiers — id stem, callsign, exact name, alias, fuzzy — and refuses country,
channel-number and time-zone-feed mismatches rather than guessing. Separately,
`data/espn/GuideGameMatcher.kt` scores guide listings against one fixture (event id, title,
sub-title, description, then fuzzy) and returns an ambiguous verdict instead of a channel. Authority:
`docs/epg.md`, ADR-0003, ADR-0004.

### Theme and screen grammar (`ui/theme/`)

Colour, type, radii, spacing, elevation, focus and motion are all tokens. `ui/theme/Theme.kt` is the
composition: `SeasonalTheme` holds the palettes, `ThemeManager` the active one, `ThemeSemantics` the
colour and surface roles, `ThemeSpec` the constants (radii, type ramp, faces, safe margins, spacing
ladder), `ThemeModifiers` the focus executables and surface modifiers, `ThemeTypography` the viewer's
text scale and face. `PhosphorIcon` is the only icon family the build rules accept. Structure is
specified in `docs/design/screen-grammar.md`: four archetypes (Stage, Shelf, Board, Page), one matte
floor, one focus readout, one motion budget. Only Phase 1 of it (shell, matte cut, Home) has landed;
every other Target column is a plan, not existing behaviour.

### Stability and self-protection (`engine/stability/`)

`CrashWatchdog` records startup crash loops; `SafeMode` then launches reduced (Home and Settings
only, no provider or vault reads). Also here: `PlaybackBufferPolicy` and `LiveBufferCushion`,
`LiveLoadErrorPolicy` and `ChannelTuneRecoveryPolicy` (the playback and tune ladders),
`TitleLoadErrorPolicy` and `TitleRecoveryPolicy`, `DecoderBudget`, `ConnectionBudget`,
`FrozenPictureWatch`, `ViewerPresenceGuard`, `HomeAuthority`, `NotificationListenerGuard`,
`BackgroundWorkScheduler`, `ExactAlarms`. `StreamReconnectPolicy` and `HttpRetryPolicy` live in
`core:network`.

### System integration

HOME role (`system/HomeRole.kt`), boot receiver, package-change receiver, dream/screensaver,
voice interaction services and assistant role, notification listener, key remap accessibility
service, Watch Next publishing (`data/watch/WatchNextPublisher.kt`), TIF channels
(`data/tif/HomeChannels.kt`), media session publishing, PiP player, SMB/Saf capture sinks for
recording, self-update with SHA-256 verification, and a loopback ADB client (`dadb`) for the
Cleaner. `docs/primitive-feasibility.md` records what this box can and cannot do.

## Build, rules and workflow

```bash
bash .agents/gradle <session> :app:assembleDebug   # shared build dir, claims and releases
./gradlew :app:assembleDebug                       # when no other session is building
./gradlew :app:installGranted                      # install + grant every permission (PowerShell script)
```

- Dependencies are locked per project (a `gradle.lockfile` in each module); versions live in
  `gradle/libs.versions.toml`.
- The build cache is deliberately off (`gradle.properties` explains why); configuration cache is on.
- `carteltv.source-rules` (`build-logic/src/main/kotlin/SourceRules.kt`) fails the build on colour
  literals outside the theme, `MaterialTheme.colorScheme`, font-size and radius literals, Toast and
  `AlertDialog(`, emoji, placeholder button strings, hardcoded dev hosts and secret literals.
- `verifyLocalLibs` / `verifyLocalDovi` fail when a local AAR or native lib drifts from its recorded
  checksum.
- There are no tests. `app/src/test` was removed deliberately; verification is compile + device.
- CI: `.github/workflows/android.yml` builds `:app:assembleRelease`; `sports-guide.yml` regenerates
  the sports feed every 6 hours from `scripts/generate-sports-guide.py`.
- Several AI sessions share the tree: read `AGENTS.md` first, use `.agents/gradle` and
  `.agents/inbox` / `.agents/post`, append to `docs/handover/CONSOLIDATED.md`.

## Files to read, in order

Start with the documents, because they are short and state the decisions:

1. `README.md` — what the app is, build command, feeds it reads.
2. `AGENTS.md` — binding working rules for this tree.
3. `docs/README.md` — the index; every doc carries a type and a verified date.
4. `docs/playback.md`, `docs/epg.md`, `docs/design/screen-grammar.md`, `docs/anti-slop-rules.md`.
5. `docs/adr/0001-media3-player-stack.md` and its three siblings — stack, failure ladder, guide
   publishing, guide model.
6. `docs/modules.md`, `docs/naming-conventions.md`, `docs/primitive-feasibility.md`,
   `docs/nuvio-on-demand-parity.md`.
7. `docs/handover/CONSOLIDATED.md` — chronological engineering log; read the last 300 lines for
   present state and known regressions.

Then the code, entry points first:

| File | Why it matters |
|---|---|
| `app/src/main/java/com/carteltv/tv/CartelApp.kt` | application start-up order: crash watchdog, safe mode, prefs, theme, connectivity, provider session, profiles, Watch Next, updater |
| `app/src/main/java/com/carteltv/tv/MainActivity.kt` | the shell: back handling, keys, overlays, voice intents, deep links, profile gates |
| `app/src/main/java/com/carteltv/tv/nav/Nav.kt` | the whole route vocabulary, per-tab stacks, state restore |
| `app/src/main/java/com/carteltv/tv/nav/SectionNav.kt` | the dock registry (`AppSection`) and Home reset |
| `app/src/main/java/com/carteltv/tv/ui/nav/ShellChrome.kt` | top bar, focus ownership, the reference every screen's focus rules point at |
| `app/src/main/java/com/carteltv/tv/ui/nav/NavHostLayer.kt` | route → screen dispatch |
| `app/src/main/AndroidManifest.xml` | every component, permission and intent filter the app ships |
| `app/build.gradle.kts` | SDK levels, ABI splits, versioning, native build, local AAR verification, dependencies |
| `gradle/libs.versions.toml` | every pinned version |

## Core files by subsystem

### Entry and shell

| File | Role |
|---|---|
| `CartelApp.kt` | `Application`; ordered initialisation and the singleton image loader |
| `MainActivity.kt` | single shell Activity, key dispatch, Intent entry (`carteltv://say`, `carteltv://watch`, and a `goto` extra), gates |
| `PlayerHostActivity.kt` | full-screen player host, PiP support |
| `MultiViewActivity.kt` | two-to-four tile playback host |
| `nav/Nav.kt` | `Route` sealed interface, stack persistence, tab stacks |
| `nav/SectionNav.kt` | dock sections, app-folder tick, Home reset |
| `nav/AppLauncher.kt` | launches other apps, launch history |
| `ui/nav/ShellChrome.kt` | bar, titles, folder panel, focus memory |
| `ui/nav/NavHostLayer.kt` | screen dispatch, transition shell |
| `ui/nav/ScreenFrame.kt` | page scaffold, gutter, chip rows |
| `ui/nav/NowPlayingBar.kt`, `ui/nav/AppOverlays.kt` | now-playing chrome and system overlays |

### Data layer — top files

| File | Role |
|---|---|
| `data/preferences/AppPreferences.kt` | one SharedPreferences file, split into per-domain objects (provider, playback, home, library, ...) |
| `data/preferences/Profiles.kt` | profiles, kids limits, per-profile scoping |
| `data/provider/Provider.kt` | provider model (Xtream / M3U / Stalker) and health |
| `data/provider/ChannelRepository.kt` | channel list, groups, refresh-failed state |
| `data/provider/ProviderFailover.kt` | switching between saved providers |
| `data/xtream/XtreamClient.kt` | Xtream auth, live, VOD, series endpoints |
| `data/xtream/StalkerClient.kt`, `StalkerParser.kt` | Stalker portal |
| `data/xtream/M3uClient.kt`, `M3uParser.kt` | playlist sources |
| `data/xtream/EpgSync.kt`, `EpgMatcher.kt`, `EpgIndexDatabase.kt` | guide download, matching, SQLite store |
| `data/xtream/GuideModel.kt`, `EventSlots.kt` | pure guide maths for the grid |
| `data/xtream/LiveChannels.kt`, `ChannelDuplicates.kt`, `StreamCopyFailover.kt` | live list and copy switching |
| `data/discovery/MetaDetails.kt`, `TmdbTitles.kt`, `DiscoveryFeeds.kt` | normalized metadata, TMDB |
| `data/stremio/StremioClient.kt`, `AddonLibrary.kt`, `StreamOrdering.kt` | add-ons and stream ranking |
| `data/debrid/RealDebridClient.kt`, `TorboxClient.kt` | debrid resolution and cache checks |
| `data/espn/ScoreboardRepository.kt`, `EspnScoreboardClient.kt`, `GameChannelFinder.kt` | scores and channel lookup |
| `data/youtube/YouTubeApiClient.kt`, `YouTubeDataSource.kt`, `YouTubeRenderers.kt` | YouTube playback path |
| `data/weather/WeatherService.kt`, `RadarFeed.kt`, `StormWeather.kt` | weather and radar |
| `data/watch/WatchProgressRecorder.kt`, `WatchNextPublisher.kt` | resume points and Watch Next rows |
| `data/media/NowPlaying.kt`, `SessionMetadata.kt` | media session publication |
| `data/network/PrivateDnsController.kt` | Private DNS ad-blocking (NextDNS or AdGuard), pause/resume via `WRITE_SECURE_SETTINGS` |
| `data/sportsguide/SportsGuideFeedClient.kt` | the static `sports-guide.json` schedule feed |

### Engine

| File | Role |
|---|---|
| `engine/playback/HlsPlaylistRepair.kt` | lenient HLS lane, TS detection, playlist fixes |
| `engine/playback/DrmPolicy.kt`, `DeviceVideoCapabilities.kt`, `RefreshRateSync.kt` | DRM, capabilities, display mode |
| `engine/playback/LivePause.kt`, `LiveRetryDataSource.kt`, `LiveWindow.kt` | live time-shift and retry data source |
| `engine/stability/PlaybackBufferPolicy.kt`, `LiveBufferCushion.kt` | buffer sizes, target offset, catch-up |
| `engine/stability/LiveLoadErrorPolicy.kt`, `ChannelTuneRecoveryPolicy.kt` | fail-fast policy and the recovery ladder |
| `engine/stability/CrashWatchdog.kt`, `SafeMode.kt` | crash-loop detection and reduced launch |
| `engine/stability/SecretVault.kt` | Keystore envelope for every credential |
| `engine/dolbyvision/*`, `engine/audio/*`, `engine/hdr/*` | DV RPU handling, MAT packing, HDR10 SEI |
| `engine/captions/*`, `engine/chapters/*` | live/rendered subtitles, chapter reading and skipping |

### UI

| File | Role |
|---|---|
| `ui/player/PlayerScreen.kt` | the player surface (largest screen file) |
| `ui/player/CartelPlayerBuilder.kt` | the one player recipe every surface uses |
| `ui/player/PlayerOverlay.kt`, `PlayerControlBar.kt`, `PlayerTrackPicker.kt` | controls, tracks, timing |
| `ui/components/DeckStage.kt` | the hero + rails stage used by Home, the catalog surfaces, Sports and YouTube |
| `ui/components/Cards.kt`, `TvDialog.kt`, `PageStateViews.kt`, `TvFocus.kt` | shared card, dialog, state and focus primitives |
| `ui/theme/SeasonalTheme.kt`, `ThemeSemantics.kt`, `ThemeSpec.kt`, `ThemeTypography.kt` | design tokens |
| `ui/theme/ThemeAmbience.kt`, `Wallpapers.kt` | theme wallpapers and backdrops |
| `ui/theme/PhosphorIcon.kt` | the only icon set |
| `ui/home/HomeScreen.kt`, `HomeDeck.kt`, `GlanceWidgets.kt` | Home composition and slides |
| `ui/live/LiveHorizon.kt`, `LiveGrid.kt`, `LiveGuide.kt` | live timeline, grid and guide |
| `ui/catalog/MetaDetailScreen.kt`, `DetailScreens.kt`, `VodBrowse.kt`, `LibraryScreen.kt`, `DiscoverScreen.kt` | on-demand surfaces |
| `ui/sports/ScoresScreen.kt`, `MatchCentre.kt`, `SportsBoard.kt`, `TeamColors.kt` | sports surfaces |
| `ui/settings/SettingsScreen.kt`, `SettingsPlayback.kt`, `SettingsAccounts.kt`, `AddonHubScreen.kt` | settings |
| `ui/youtube/YouTubeScreen.kt`, `YouTubePlayerView.kt`, `YouTubeBrowse.kt` | YouTube surfaces |
| `ui/weather/WeatherScreen.kt`, `RadarView.kt`, `StormView.kt` | weather canvas surfaces |

### Build, tooling and CI

| File | Role |
|---|---|
| `settings.gradle.kts`, `build.gradle.kts` | module set, plugin management, dependency locking |
| `gradle/libs.versions.toml` | pinned versions for every dependency and tool |
| `build-logic/src/main/kotlin/SourceRules.kt` | the build-enforced anti-slop gate |
| `build-logic/src/main/kotlin/AndroidLibraryConventionPlugin.kt` | shared library config |
| `app/libs/LIBS-README.md`, `app/libs/checksums.sha256` | local decoder AARs and their integrity |
| `third_party/libdovi/` | native Dolby Vision library and its checksums |
| `scripts/install-granted.ps1` | install and grant all permissions on the SHIELD |
| `scripts/generate-sports-guide.py` | builds the sports feed |
| `scripts/bootstrap-shield.ps1`, `fw-verify.sh`, `cartel-audit.sh`, `merge_handover.py` | device setup, verification, audit, handover merge |
| `.github/workflows/android.yml`, `sports-guide.yml` | release build; 6-hourly sports feed |
| `baselineprofile/src/main/kotlin/com/carteltv/tv/baselineprofile/Journeys.kt`, `StartupBenchmark.kt`, `BaselineProfileGenerator.kt` | baseline profile journeys, generator and startup macrobenchmark |
| `.agents/gradle`, `.agents/inbox`, `.agents/post`, `.agents/shrink` | multi-session coordination |

### Documents

| File | Role |
|---|---|
| `docs/playback.md` | player recipe, formats, failure ladder, DV/MAT |
| `docs/troubleshooting-playback.md` | ordered checks for a misbehaving channel |
| `docs/epg.md` | guide sources, sync, matching, sports fixtures |
| `docs/design/screen-grammar.md` | archetypes, matte stage, focus readout, motion budget |
| `docs/anti-slop-rules.md` | binding anti-pattern catalogue with detection rules |
| `docs/modules.md` | module contents, dependency rules, next refactors |
| `docs/naming-conventions.md` | naming standard with sources |
| `docs/primitive-feasibility.md` | what launcher primitives work on this SHIELD |
| `docs/nuvio-on-demand-parity.md` | on-demand capability matrix and open gaps |
| `docs/handover/CONSOLIDATED.md` | dated engineering log (read the tail) |
| `docs/photo-credits.md` | credited photography; the only non-feed artwork allowed |
| `docs/adr/0001-media3-player-stack.md` (and 0002–0004) | the four accepted architecture decisions |
| `docs/vespertv-transplant-reference.md`, `external-apps-transplant-reference.md`, `docs/transplant/` | external app snapshots mapped to this codebase |

## Current state and open work

Verified in code and in the handover log, as of 2026-12-01:

- The app runs as HOME on the development SHIELD; launch focus, bar traversal and player-exit focus
  restoration were measured on device. One focus-ring defect at launch/Back is still open.
- The theme motif layer has been removed, and its live-weather overlay went with it; the weather
  widgets still fetch their own conditions. Idle cost had already been cut from ~45 % to ~5 % of one
  core by parking the clock and removing a duplicate layer; removing the still layer came later and
  was not re-measured. The hero carousel has since moved from 8 s to 30 s per slide
  (`HomeDeck.SLIDE_MS`); treat those percentages as the last recorded measurement, not a current one.
- The screen-grammar migration has landed its Phase 1 (bar without a glass panel, matte floor with
  no blurred wallpaper, opaque modals, Home's facts line); the shared focus readout and the Board and
  Page targets are still to come.
- Guide listings are scored against fixtures through evidence tiers; an ambiguous fixture yields no
  channel on purpose, and only confirmed matches reach the UI — the confidence label itself is not
  shown to the viewer.
- `READ_TV_LISTINGS` is dangerous on this build and the app never requests it at runtime, so Watch
  Next rows need a grant that a plain sideload does not get.
- Modularisation stopped after `:core:common` and `:core:network`; `modules.md` lists the order for
  the rest.
- On-demand gaps: MDBList and Simkl rows (Trakt's watchlist already reaches Home and Library), new
  episode alerts for add-on-only titles (the scheduler scans Trakt's calendar), profile cloning and
  per-profile Trakt linking.

## Things a new reader should not do

- Do not add a colour literal, font size, radius or new font family outside `ui/theme/`; the build
  fails on it.
- Do not use `Toast`, `AlertDialog(`, `MaterialTheme.colorScheme`, emoji as icons, or sample data.
- Do not recreate `app/src/test` or add a test source set.
- Do not run `gradlew --stop`, edit the shared build dir outside `.agents/gradle`, or `git stash`,
  `reset`, `clean` or `checkout --` this tree.
- Do not treat `docs/design/screen-grammar.md` target columns as implemented behaviour.
