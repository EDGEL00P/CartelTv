# VesperTV transplant reference

*Owner: repo maintainer · Last verified: 2026-11-30*

Technical reference for porting VesperTV capabilities into CartelTV. This document describes observed behavior and
contracts from the VesperTV source repository (`NoXqc/VesperTV`, GPL-3.0, snapshot reviewed 2026-11-30) translated into
CartelTV terminology and Kotlin/Android TV target shapes. It is a porting reference, not copied source.

## Provenance and compliance

| Item | Value |
|---|---|
| Source repository | `https://github.com/NoXqc/VesperTV` |
| Source license | GPL-3.0 |
| Source snapshot reviewed | `main`, last push 2026-11-29, commit-era snapshot cloned for analysis |
| CartelTV license | GPL-3.0 |
| Required when importing code | Preserve applicable copyright and license notices; record derived work in `NOTICE`; keep GPL-3.0 compatibility for distributed builds |

Do not remove third-party copyright or license notices from imported source files.

## Source snapshot

| Field | Observed |
|---|---|
| App type | Flutter/Dart cross-platform media client |
| Platforms | Android TV, Fire TV, Android phone, Windows, Linux, macOS, Apple TV |
| Primary package areas | `lib/models`, `lib/services`, `lib/screens`, `lib/widgets`, `lib/utils`, `android/`, `assets/` |
| Playback stack | `media_kit`/mpv on desktop/iOS/Apple TV/Linux; vendored `video_player_android` hooks on Android; WebView/YouTube paths |
| Core domains | Live providers, EPG, catch-up, recording, VOD/catalog, add-ons, media servers, trackers, sports, profiles, backup/transfer, assistant |

## CartelTV target mapping

| VesperTV area | CartelTV module target | Notes |
|---|---|---|
| `lib/models/channel.dart`, playlist/profile models | `:core:model`, `:data:provider` | Normalize into provider/channel/source models |
| `lib/models/epg_program.dart`, guide matching | `:data:epg` | Keep EPG parsing/matching off main thread |
| `lib/models/vod_details.dart`, series/archive models | `:data:vod`, `:data:catalog` | Unify VOD, series, archive/catalog metadata |
| `lib/services/xtream_api_service.dart`, `m3u_parser.dart` | `:data:provider` | Xtream/M3U ingest and refresh |
| `lib/services/playback_service.dart`, stream resolver | `:engine:playback`, `:feature:player` | Port behavior to Media3, not Flutter player code |
| `lib/services/addon_service.dart`, `addon_import.dart`, archive/add-on services | `:data:addons`, `:feature:addons` | Stremio-style add-on manifests, catalog/stream/subtitle resources |
| `lib/services/media_server_api.dart`, Plex/Silo APIs | `:data:mediaserver` | Jellyfin/Emby/Plex/Silo behind one interface |
| `lib/services/tracker_sync.dart`, tracker API | `:data:trackers` | Trakt/Simkl auth, sync, scrobble |
| `lib/services/recording_service.dart` | `:data:recording`, `:feature:recording` | Scheduler, local files, playback |
| `lib/services/sports_service.dart` | `:data:sports`, `:feature:sports` | Event model, matching, alerts |
| Profiles/storage/backup | `:data:profile`, `:data:backup`, `:core:storage` | Per-profile state, secure credentials, export/import |
| Vesper AI | `:feature:assistant`, `:data:assistant` | Text/D-pad first, voice optional |

## Domain contracts

### Provider and channel

```kotlin
enum class ProviderMode { M3U, XTREAM, STALKER }

data class ProviderProfile(
    val id: String,
    val name: String,
    val mode: ProviderMode,
    val enabled: Boolean = true,
    val sortOrder: Int = 0,
    val liveSortOrder: Int? = null,
    val vodSortOrder: Int? = null,
    val seriesSortOrder: Int? = null,
    val syncInterval: Duration = 24.hours,
    val autoSync: Boolean = false,
    val liveHlsPreferred: Boolean = false,
    val createdAt: Instant,
    val expiresAt: Instant? = null,
    val maxConnections: Int? = null,
    val serverTimeOffsetMinutes: Int? = null,
    val m3uUrl: String? = null,
    val epgUrl: String? = null,
    val extraEpgUrls: List<String> = emptyList(),
    val playlistEpgUrls: List<String>? = null,
    val xtreamServer: String? = null,
    val xtreamUsername: String? = null,
    val xtreamPassword: SecretValue? = null,
    val backupServers: List<String> = emptyList(),
    val lastWorkingServer: String? = null,
)

enum class CatchupKind { XC, DEFAULT, APPEND, SHIFT, FLUSSONIC, FLUSSONIC_TS }

data class StreamDrm(
    val system: DrmSystem,
    val clearKeyKeys: Map<String, String> = emptyMap(),
    val licenseUrl: String? = null,
    val licenseHeaders: Map<String, String> = emptyMap(),
)

enum class DrmSystem { CLEARKEY, WIDEVINE, PLAYREADY }

data class MediaSubtitle(
    val url: String,
    val language: String = "und",
    val name: String? = null,
)

data class ChannelLink(
    val providerId: String,
    val rawId: String,
)

data class LiveChannel(
    val id: String,
    val rawId: String,
    val providerId: String,
    val sourceName: String,
    val nameOverride: String? = null,
    val group: String,
    val url: String,
    val sourceLogoUrl: String? = null,
    val logoOverride: String? = null,
    val subtitleUrl: String? = null,
    val subtitles: List<MediaSubtitle> = emptyList(),
    val requestHeaders: Map<String, String> = emptyMap(),
    val playlistHeaders: Map<String, String> = emptyMap(),
    val isFavorite: Boolean = false,
    val isHidden: Boolean = false,
    val epgIdOverride: String? = null,
    val epgKey: String? = null,
    val onDemand: Boolean = false,
    val catchupDays: Int = 0,
    val catchupKind: CatchupKind? = null,
    val catchupSource: String? = null,
    val streamId: String? = null,
    val tmdbId: String? = null,
    val imdbId: String? = null,
    val providerPosterUrl: String? = null,
    val providerBackdropUrl: String? = null,
    val drm: StreamDrm? = null,
) {
    val name: String get() = nameOverride ?: sourceName
    val logoUrl: String? get() = logoOverride ?: sourceLogoUrl
    val isLive: Boolean get() = !onDemand && isLiveRawId(rawId)
    val hasCatchup: Boolean get() = isLive && catchupDays > 0 && catchupKind != null
}
```

Porting notes:
- Keep provider-prefixed stable IDs. VesperTV uses `providerId::rawId` to avoid cross-provider collisions.
- Preserve `rawId` for provider-specific behavior (live/VOD/episode/catchup/recording/archive classification).
- Keep playlist-declared headers separate from app-added headers. Only playlist headers persist.
- DRM metadata must travel with the channel/source and be stripped before generic HTTP requests.

### EPG

```kotlin
data class EpgProgram(
    val channelId: String,
    val title: String,
    val description: String? = null,
    val start: Instant,
    val stop: Instant,
    val iconUrl: String? = null,
    val category: String? = null,
    val episode: String? = null,
    val catchupId: String? = null,
)

data class EpgSource(
    val id: String,
    val providerId: String?,
    val url: String,
    val kind: EpgSourceKind,
    val priority: Int,
    val enabled: Boolean = true,
)

enum class EpgSourceKind { PROVIDER, PLAYLIST_DECLARED, EXTRA_XMLTV }
```

Porting notes:
- VesperTV supports provider EPG, playlist-declared EPG URLs, and extra EPG URLs.
- Channel matching needs manual overrides, name normalization, and event-channel safeguards.
- Programme reminders and schedule actions are first-class UI actions.

### VOD and series

```kotlin
data class VodDetails(
    val plot: String? = null,
    val posterUrl: String? = null,
    val backdropUrls: List<String> = emptyList(),
    val trailerUrls: List<String> = emptyList(),
    val genre: String? = null,
    val cast: String? = null,
    val director: String? = null,
    val releaseDate: String? = null,
    val duration: Duration? = null,
    val rating: String? = null,
)

data class SeriesDetails(
    val backdropUrls: List<String> = emptyList(),
    val trailerUrls: List<String> = emptyList(),
    val coverUrl: String? = null,
    val genre: String? = null,
    val cast: String? = null,
    val director: String? = null,
    val releaseDate: String? = null,
    val rating: String? = null,
    val episodeRunTime: Duration? = null,
    val seasonNames: Map<Int, String> = emptyMap(),
    val episodes: Map<String, EpisodeDetails> = emptyMap(),
)

data class EpisodeDetails(
    val season: Int,
    val episodeNumber: Int? = null,
    val title: String? = null,
    val plot: String? = null,
    val duration: Duration? = null,
    val airDate: String? = null,
    val rating: String? = null,
)
```

Porting notes:
- Keep provider art as fallback; prefer higher-quality TMDB/metadata art when available.
- Series detail needs per-episode metadata and season naming, not only episode playback URLs.

### Add-ons

```kotlin
enum class AddonResource { CATALOG, META, STREAM, SUBTITLES }

data class AddonManifest(
    val manifestUrl: String,
    val name: String,
    val description: String = "",
    val logoUrl: String? = null,
    val version: String? = null,
    val addonId: String? = null,
    val resources: Set<AddonResource> = emptySet(),
    val catalogs: List<AddonCatalog> = emptyList(),
    val streamOnly: Boolean = false,
    val listOnly: Boolean = false,
    val enabled: Boolean = true,
)

data class AddonCatalog(
    val type: String,
    val id: String,
    val name: String,
    val searchable: Boolean = false,
    val searchOnly: Boolean = false,
    val genres: List<String> = emptyList(),
    val years: List<String> = emptyList(),
    val extra: Map<String, String> = emptyMap(),
)

data class AddonStream(
    val url: String? = null,
    val youtubeId: String? = null,
    val name: String? = null,
    val title: String? = null,
    val fileName: String? = null,
    val videoHash: String? = null,
    val sizeBytes: Long? = null,
    val subtitles: List<MediaSubtitle> = emptyList(),
    val requestHeaders: Map<String, String> = emptyMap(),
    val bingeGroup: String? = null,
)
```

Porting notes:
- VesperTV uses Stremio-style manifest/catalog/meta/stream/subtitles contracts.
- Subtitle lookup resolves titles through IMDb/Cinemeta when needed; provider VOD/episodes and Media Hub titles with IMDb IDs are supported.
- Stream-only sources may rely on external catalog metadata while serving streams themselves.
- Add-on import classifies links as catalog/stream source, subtitle add-on, existing, unusable, or unreachable.

### Media servers

```kotlin
enum class MediaServerKind { JELLYFIN, EMBY, PLEX, SILO }

data class MediaServerAccount(
    val kind: MediaServerKind,
    val baseUrl: String,
    val userId: String,
    val token: SecretValue,
    val deviceId: String,
    val userName: String = "",
    val refreshToken: SecretValue? = null,
    val profileId: String? = null,
    val profileName: String? = null,
    val profileToken: SecretValue? = null,
)
```

Porting notes:
- Jellyfin/Emby share similar API shape but differ in auth/header details.
- Plex and Silo require separate adapters.
- Normalize server libraries/items into CartelTV browse/detail/play models.

### Trackers

```kotlin
enum class TrackerKind { TRAKT, SIMKL }

data class TrackerAccount(
    val kind: TrackerKind,
    val accessToken: SecretValue,
    val refreshToken: SecretValue? = null,
    val expiresAt: Instant? = null,
    val userName: String = "",
)

data class TrackerProgress(
    val mediaId: MediaIdentity,
    val position: Duration,
    val duration: Duration?,
    val watchedAt: Instant,
    val completed: Boolean,
)
```

Porting notes:
- Trakt/Simkl tokens can expire; refresh before expiry window.
- Scrobble and sync must be idempotent and tolerate offline/retry.

### Sports

```kotlin
enum class SportsKind { TEAM, GOLF, RACING, FIGHT, TENNIS }

data class SportsLeague(
    val id: String,
    val providerPath: String,
    val externalId: String? = null,
    val name: String,
    val shortName: String,
    val logoUrl: String? = null,
    val kind: SportsKind = SportsKind.TEAM,
    val soccer: Boolean = false,
    val homeFirst: Boolean = false,
    val region: String? = null,
    val hasStandings: Boolean = true,
    val seriesPhrases: List<String> = emptyList(),
    val homeTags: List<String> = emptyList(),
)
```

Porting notes:
- Sports is a large domain in VesperTV: leagues, schedules, standings, live lists, team follows, alerts, channel matching.
- Event sports (golf/racing/fight/tennis) do not map cleanly to two-team scorecards.
- Channel matching uses league/team/event phrases and country/home-tag ranking.

### Profiles and backup

```kotlin
data class ViewerProfile(
    val id: String,
    val name: String,
    val colorIndex: Int,
    val isRestricted: Boolean,
    val isLocked: Boolean = false,
    val photoVersion: Int = 0,
    val createdAt: Instant,
)

data class BackupBundle(
    val schemaVersion: Int,
    val createdAt: Instant,
    val profiles: List<ViewerProfile>,
    val providers: List<ProviderProfile>,
    val settings: Map<String, String>,
    val secretsIncluded: Boolean,
)
```

Porting notes:
- VesperTV has viewer profiles distinct from provider playlists/profiles.
- Restricted profiles use allowlist behavior for group visibility.
- Backup/transfer/import flows must treat secrets explicitly.

## Service contracts

### Provider ingest

```kotlin
interface XtreamClient {
    suspend fun authenticate(profile: ProviderProfile): XtreamSession
    suspend fun fetchLiveCategories(session: XtreamSession): List<ProviderCategory>
    suspend fun fetchLiveStreams(session: XtreamSession, categoryId: String?): List<LiveChannel>
    suspend fun fetchVodCategories(session: XtreamSession): List<ProviderCategory>
    suspend fun fetchSeriesCategories(session: XtreamSession): List<ProviderCategory>
    suspend fun fetchVodDetails(session: XtreamSession, vodId: String): VodDetails?
    suspend fun fetchSeriesDetails(session: XtreamSession, seriesId: String): SeriesDetails?
    suspend fun fetchEpg(session: XtreamSession): InputStream?
}

interface M3uParser {
    suspend fun parse(source: M3uSource): ParsedPlaylist
}
```

### Playback

```kotlin
interface PlaybackCoordinator {
    val state: StateFlow<PlaybackState>
    suspend fun play(channel: LiveChannel, resume: ResumePoint? = null)
    suspend fun playCatchup(channel: LiveChannel, start: Instant)
    suspend fun switchAlternateSource(source: PlayableSource)
    suspend fun stop()
}

data class PlayableSource(
    val id: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val drm: StreamDrm? = null,
    val subtitles: List<MediaSubtitle> = emptyList(),
    val qualityLabel: String? = null,
)
```

Porting notes:
- CartelTV target is Media3/ExoPlayer. Port source selection, failover, catch-up, and subtitle behavior; do not port Flutter player widgets.
- Alternate sources, stream info, reload, audio/subtitle sync, buffer/multiview controls belong in player feature state.

### Add-ons

```kotlin
interface AddonClient {
    suspend fun fetchManifest(url: String): AddonManifest
    suspend fun fetchCatalog(manifest: AddonManifest, catalog: AddonCatalog, query: CatalogQuery): List<CatalogItem>
    suspend fun fetchMeta(manifest: AddonManifest, type: String, id: String): CatalogMeta?
    suspend fun fetchStreams(manifest: AddonManifest, type: String, id: String): List<AddonStream>
    suspend fun fetchSubtitles(manifest: AddonManifest, type: String, id: String): List<MediaSubtitle>
}
```

### Trackers and media servers

```kotlin
interface WatchTrackerClient {
    val kind: TrackerKind
    suspend fun authenticate(deviceCode: DeviceCodeFlow): TrackerAccount
    suspend fun refresh(account: TrackerAccount): TrackerAccount
    suspend fun scrobble(account: TrackerAccount, progress: TrackerProgress)
    suspend fun sync(account: TrackerAccount): TrackerSyncResult
}

interface MediaServerClient {
    val kind: MediaServerKind
    suspend fun signIn(request: MediaServerSignIn): MediaServerAccount
    suspend fun libraries(account: MediaServerAccount): List<ServerLibrary>
    suspend fun items(account: MediaServerAccount, libraryId: String, page: Page): List<ServerItem>
    suspend fun playback(account: MediaServerAccount, itemId: String): PlayableSource
}
```

## Screen inventory

| VesperTV screen area | CartelTV destination | Priority |
|---|---|---|
| `tv_home_screen.dart`, `home_screen.dart` | `:feature:home` launcher/home deck | P1 |
| `player_screen.dart`, `desktop_player_screen.dart`, `multiview_screen.dart` | `:feature:player`, `:feature:multiview` | P1 |
| `archive_live_tv_screen.dart`, live group/catalog screens | `:feature:live`, `:feature:guide` | P1 |
| `movie_detail_screen.dart`, `series_detail_screen.dart` | `:feature:detail` | P1 |
| Add-on/settings screens | `:feature:settings`, `:feature:addons` | P1 |
| Sports screens | `:feature:sports` | P2 |
| Recordings | `:feature:recording` | P2 |
| Profiles/startup/backup/transfer | `:feature:profile`, `:feature:backup` | P2 |
| Vesper AI screens | `:feature:assistant` | P3 |
| Desktop/mobile-specific screens | separate form factors after TV parity | P3 |

## Data and background work

| Concern | CartelTV implementation |
|---|---|
| Structured state | Room for providers, channels, EPG mappings, reminders, recordings, profiles, tracker/server metadata |
| Settings | DataStore per app/profile where appropriate |
| Secrets | Android Keystore-backed encrypted storage |
| Refresh/sync | WorkManager for EPG refresh, provider sync, tracker sync, reminders, recording jobs |
| Alerts | Notification channels only where platform-appropriate; TV overlays for in-app reminders |
| Images | Coil/Glide equivalent already used in project conventions; size artwork to slot |

## Port order

1. Provider ingest, EPG mapping, catch-up, reminders.
2. Player parity: alternate sources, stream info, subtitles/audio, failover, multiview.
3. VOD/series detail parity: metadata, trailers, resume, source picking.
4. Add-ons, debrid, subtitle providers.
5. Profiles, backup/transfer/import.
6. Sports, recordings, alerts.
7. Media servers and trackers.
8. Assistant and non-TV surfaces.

## Risks

| Risk | Impact | Mitigation |
|---|---|---|
| Flutter-to-Compose port treated as copy | Broken TV UX and architecture drift | Port behavior/contracts, rebuild UI with Compose TV and CartelTV theme |
| GPL attribution removed | License violation | Preserve notices, update `NOTICE`, keep provenance |
| Media3 DRM/playback gaps | Live/add-on streams fail | Validate per stream type; keep Media3 customizations isolated |
| Large sports/add-on scope | Delivery stalls | Port by vertical slice behind feature flags |
| Secret handling | Credential leakage | Encrypted storage, no logs, no backup of raw secrets unless explicitly designed |