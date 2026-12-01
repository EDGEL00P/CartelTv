# External apps transplant reference

*Owner: repo maintainer · Last verified: 2026-11-30*

What five external IPTV apps do that CartelTV could use, which of their files holds it, and what CartelTV already has. Port behaviour into the CartelTV code that owns it. Copy code only where the licence allows, and keep its notices.

## Provenance and compliance

| App | Repository | License | Porting note |
|---|---|---|---|
| NuvioPlusIPTV | `https://github.com/homelessbrian/NuvioPlusIPTV` | GPL-3.0 | GPL-compatible with CartelTV; preserve notices and derived-work attribution when importing code |
| ultra-tv | `https://github.com/vantaflow/ultra-tv` | MIT | MIT-compatible; preserve copyright and permission notice when importing code |
| StreamVault-IPTV | `https://github.com/Davidona/StreamVault-IPTV` | StreamVault Source-Available License (Non-Commercial) | Not GPL-compatible and non-commercial; do not copy code into CartelTV without explicit written permission from the copyright holder |
| OwnTV | `https://github.com/ahXN00/OwnTV` | GPLv3 | GPL-compatible with CartelTV; preserve notices and derived-work attribution when importing code |
| OwnTV_Core | `https://github.com/ahXN00/OwnTV_Core` | GPLv3 | OwnTV's data, settings and sync module, published as a separate repo; same terms as OwnTV |
| OpenTV | `https://github.com/opentvproject/opentv` | GPL-3.0-or-later | GPL-compatible with CartelTV; preserve notices and derived-work attribution when importing code |

Do not remove third-party copyright or license notices from imported source files. For StreamVault, treat as behavior reference only unless permission is obtained.

## Summary

| App | Stack | Worth taking | CartelTV today |
|---|---|---|---|
| NuvioPlusIPTV | Native Kotlin and Compose for TV; one APK for Google TV, Android TV and Fire TV. The phone app is a separate repo (NuvioPlusIPTV-Mobile). | Pause and rewind live TV without catch-up; score delay across every score surface; league standings | Pause and rewind only through provider catch-up; a goal-alert delay and a spoiler shield; no standings |
| ultra-tv | Native Android app in `android-native/` (Kotlin), beside web, Electron, webOS and Tizen builds | Pause-live relay for MPEG-TS streams (MIT) | As above |
| StreamVault-IPTV | Kotlin, Compose, Room, Hilt, Media3; Android TV first | Behaviour reference only (licence) | — |
| OwnTV + OwnTV_Core | Kotlin, Compose for TV, libmpv and ExoPlayer; Android TV. The connection-limit code is in OwnTV_Core. | A check before each stream opens, so a full line gives a sentence instead of a failed tune | Shows the provider's allowed and active connections; nothing checks before opening a stream |
| OpenTV | Android TV, Fire TV, phone and tablet IPTV player | Series link | Done: `recording/SeriesRecordings.kt`. SMB recording, multiview, LAN sync and manual guide matching already exist. |

Existing CartelTV code named above:
- Catch-up playback: `XtreamClient.timeshiftUrl`, opened from `ui/live/LiveGuide.kt`.
- Goal-alert delay (0-120 s, notifications only): `SportsPreferences.goalAlertDelay`, used in `alert/LiveScoreMonitor.kt`. Spoiler shield: `PlayerPreferences.spoilerShield`, toggled in `ui/sports/ScoresScreen.kt`.
- Connections: `max_connections` and `active_cons` from the Xtream `user_info` (`data/xtream/XtreamClient.kt`), shown in `ui/settings/ProviderDialogs.kt` and `ui/live/ProviderBanner.kt`.
- SMB recording: `recording/SmbCaptureSink.kt`. Multiview: `MultiViewActivity.kt`, `ui/multiview/`. LAN sync: `data/sync/PeerSync.kt`. Manual guide match: `ui/live/GuideFix.kt`.

## Left to port

| Capability | Source file | Licence | Fits into |
|---|---|---|---|
| Pause and rewind live TV without catch-up | Nuvio `app/src/main/java/com/nuvio/tv/livetv/player/LiveTvTimeshift.kt` (TS and HLS), or ultra-tv `android-native/app/src/main/kotlin/com/ultratv/tv/nativeapp/data/timeshift/TimeshiftProxy.kt` (MPEG-TS only) | GPL-3.0 / MIT | The live player |
| Score delay on every score surface | Nuvio `app/src/main/java/com/nuvio/tv/livetv/sports/SportsScoreDelay.kt` | GPL-3.0 | `data/espn/` scoreboards, replacing the alert-only delay |
| League standings | Nuvio `app/src/main/java/com/nuvio/tv/livetv/sports/SportsStandings.kt` (ESPN tables, cached an hour) | GPL-3.0 | `data/espn/`, `ui/sports/` |
| Connection check before a stream opens | OwnTV_Core `core/src/main/java/tv/own/owntv/core/live/ConnectionBudget.kt`, `ConnectionLimits.kt` | GPLv3 | Live player, multiview, recording start |

## NuvioPlusIPTV

Observed capabilities (README and source):
- Live TV guide with TiviMate-style layout, catch-up, recordings, provider movies/series.
- Multiview up to four channels/games; layout presets (1, 2 side, 2 stacked, 3 variants, 4 variants); sound follows selected pane; hold OK for full-screen pane.
- Sports hub finds games on user's own channels/add-ons; live/upcoming/finished views; sport filters; follow teams/leagues.
- Score delay (30s to 5m) to align scores/clocks/results/alerts with stream delay.
- Spoiler-free/score controls and scoring alerts; final score alerts.
- Finished games show replays first with source labels; official highlights/condensed games (ESPN/NHL/MLB/YouTube) and sports add-on replays.
- Calendar for shows, movies, games.
- Home screen rows: favorites, playlist group, custom groups, games on now, movie/series category, recently added.
- Built-in VPN for playback; Stalker/Ministra portals; account-based setup sync.

Evidence:
- `livetv/player/LiveTvTimeshift.kt`: on pause, records the channel to the app cache over the same provider connection playback used, and plays on from the recording. TS streams are cut into short pieces with a local playlist; HLS segments are saved as they appear and dropped past the time limit. Everything is deleted on going live, changing channel or leaving Live TV.
- `livetv/sports/SportsScoreDelay.kt`: every change to a game (score, clock, period, final, possession, race order) is kept with its arrival time, and the app shows the version from the delay ago. Channels, times and notes are always the newest.
- `livetv/sports/SportsStandings.kt`: ESPN tables for the leagues ESPN covers, including F1, NASCAR and IndyCar driver standings; TheSportsDB for the rest. Fetched when a table is opened, kept for an hour.
- `livetv/sports/SportsModels.kt`: `SportsSettings` includes `hideScores`, `scoreDelaySeconds` (default 30), `scoreOnInfoBar`, `pinnedScores`, `goalPopups`, `scoringAlerts`, `onlyOnMyChannels`, `networkChannels`, `eventChannels`, `blocked`, `teamChannels`, `leagueChannels`, `preferredGroups`, `channelRegion`, `leagueNetworkChannels`, `autoCheckChannels`, `checkChannelsDuringPlayback`. `SportsEvent` carries `state`, `status`, `sides`, `broadcasts`, `situation`, `guideHits`, `standings`, `sessions`, `about`, `progress`. `ChannelMatch` carries `score`, `how`, `program`, `quality`, `catchup`, `sure`.

## ultra-tv

Observed capabilities (README):
- Optional Sport section: live matches, upcoming matches, sports programmes from guide, standings by league.
- Match sheet, full standings (form, zones), "My leagues" ordering/hide, no-spoiler mode.
- Reminders, recordings, team badges.
- Scores, fixtures, standings and match sheet from football-data.org, API-Football, Jolpica (F1) and TheSportsDB, some proxied through a Cloudflare worker (`cloudflare-config/`).
- Today's football from ESPN, called from the device, for live matches outside followed leagues.
- Xtream/M3U/Stalker sources, Room catalog.

Evidence:
- `android-native/.../data/timeshift/TimeshiftProxy.kt` (comments in French): a local relay holds the single provider connection, copies the live stream into a circular file buffer and serves the player from any position on 127.0.0.1, behind a random token in the path. Pause, ±30 s and back to live become positions in the buffer, for Media3 and LibVLC alike. MPEG-TS streams only; the upstream URL is never logged.

## StreamVault-IPTV

Behaviour reference only. Observed capabilities (README):
- Provider support: Xtream Codes, Stalker Portal, Jellyfin, M3U/local files; combined M3U profiles; quick Stalker setup; QR pairing.
- Full EPG grid, transparent full-guide overlay over live playback, program search, XMLTV guide support, manual EPG match overrides, source-priority controls.
- Provider archive/catch-up when source exposes replay streams.
- Live rewind/timeshift playback with up to 30 minutes buffer, even when provider catch-up is unavailable.
- Global search across live TV, movies, series; favorites/continue watching/playback history.
- Stremio-compatible add-ons.

Evidence: `player/.../timeshift/LiveTimeshiftModels.kt` has `TimeshiftConfig(enabled=false, depthMinutes=30, backendPreference=AUTOMATIC)`, `depthMs` clamped 15-60 min, memory backend effective depth capped at 5 min, backends `NONE/DISK/MEMORY`, status `PREPARING/LIVE/PAUSED_BEHIND_LIVE/PLAYING_BEHIND_LIVE/BUFFERING/FAILED`. `TimeshiftDiskManager.kt` enforces a 2 GB default budget, cleans stale dirs, evicts LRU until below 80% of budget and never touches the active session dir.

## OwnTV and OwnTV_Core

Observed capabilities (README):
- Dual engines: libmpv for compatibility, ExoPlayer for instant Live TV; auto fallback and per-channel override.
- Xtream, M3U URL/local file, Stalker/Ministra portal.
- Measures provider connection limit at first sync; warns before refusing stream.
- "Re-test" in playlist Info measures limit; "Ignore connection limit" lets multiview/recordings try more than reported.
- Per-playlist behavior: prefer HLS, live TV player per playlist.
- Error log export; stream-info overlay; multiple playlists with labels; category rename/hide/reorder/combine.
- Downloads/recordings behavior, profiles, TMDB metadata, subtitles/OpenSubtitles.

The OwnTV repo builds against OwnTV_Core as a pinned library (`libs.owntv.core`), or against its source when `owntv.corePath` is set. `tv.own.owntv.core.*` imports in OwnTV resolve there, not in the OwnTV clone.

Evidence:
- OwnTV `features/live/LiveViewModel.kt`: a recording start asks `recordings.canRecordOn(channel.sourceId)` and shows a `StreamGrant.Refused` as a sentence instead of a failed recording. `features/multiview/MultiviewState.kt` keeps a refusal per pane.
- OwnTV_Core `core/live/ConnectionBudget.kt`: `connectionBudget(source, open, reserveOneForWatching)` returns `StreamGrant.Allowed` or `Refused` with a reason (single connection taken, all in use, last one kept for watching). Pure arithmetic over the stored limit; an unknown limit allows everything; the provider's HTTP 458 stays the backstop. A recording outranks a picture for a contested connection.
- OwnTV_Core `core/live/ConnectionLimits.kt`: trusts the limit an Xtream panel publishes and measures only Stalker and M3U sources, which rarely publish one. Measures at most once per playlist, when added or on Re-test, and only when nothing is playing.

## OpenTV

Observed capabilities (README):
- Live TV from Xtream and M3U/M3U8; XMLTV EPG persists across restarts and refreshes incrementally.
- Recording/DVR to box, USB drive, or NAS over SMB; schedule from guide; series link; in-app playback with seeking.
- Catch-up/archive where provider offers it; programme reminders.
- Movies/series with resume, per-profile watch history, external subtitles, next-episode playback.
- Free sync between own devices (favorites, watch history, NAS recordings) over wifi/Tailscale; no vendor server.
- Category hide/reorder for Live TV/Movies/Shows; D-pad first.
- NAS playback reuses single SMB connection during watch; watch-while-recording keeps buffer behind live edge.

Evidence: `recording/SmbClient.kt` has SMB write/read handles, append support, locator `smb://host/share/path`, folder creation, 30 s timeout and 35 s socket timeout, and a 15 s keepalive probe on the cached read connection to avoid reconnecting on seek. `recording/RecordingEngine.kt` records now or schedules a programme, keeps series-link rules, de-dups on padded start, tries an alternate provider on a clash, pads start and end, rearms alarms and retries. `data/work/SyncWorker.kt` refreshes catalogue and EPG every 6 h with exponential backoff and rescans series rules. Pairing and manager servers for local device flows are under `pairing/`.

CartelTV's series link keeps the rules and the padded-start de-dup; a clashing airing is skipped and tried again on the next pass instead of moving to another provider.

## Implementation notes

- CartelTV is one app module (`:app`, plus `:core:common`, `:core:network`, `:baselineprofile`). Storage is SharedPreferences, DataStore and plain SQLite (`EpgIndexDatabase`); background work is WorkManager. No Hilt, no Room.
- Port into the package that owns the behaviour (`recording/`, `alert/`, `data/espn/`, `ui/sports/`, the live player) rather than a new layer.
- Copied or translated code keeps its notice and gets a `NOTICE` entry. The licence check comes before the import.
- Every ported screen needs focus handling, loading, empty, error and offline states, and live data.

## Source snapshots

Shallow clones (`--depth 1`) under `%TEMP%\opencode\`. A temp cleanup can delete them; re-clone from the repository column above.

| App | Folder | Cloned |
|---|---|---|
| NuvioPlusIPTV | `nuvioplusiptv-src` | 2026-11-30 |
| ultra-tv | `ultra-tv-src` | 2026-11-30 |
| StreamVault-IPTV | `streamvault-src` | 2026-11-30 |
| OwnTV | `owntv-src` | 2026-11-30 |
| OwnTV_Core | `owntv-core-src` | 2026-11-30 (last commit 2026-11-28) |
| OpenTV | `opentv-src` | 2026-11-30 |
