# Handover: debrid playback, Usenet, provider privacy, genre hide (2026-11-30)

## Request

In the user's words: check debrid and streaming so it is set up like professional debrid cache
streaming; search the web and fix; option to hide the provider list or not; remove hardcoded
genres if they are raw strings, keep them but hide them; priority is Torbox for movies, smooth
without buffering. Follow-up: "can we use usenet now" and pasted Torbox NNTP host/user/password.

## Working reading

- Torbox is the first debrid. Cached-only playback. Never start a download from the picker path.
- Usenet plays through Torbox's Usenet API (`/usenet/*`), not raw NNTP. The NNTP password the user
  pasted in chat was not written to any file.
- Provider names/hosts can be hidden behind a Settings toggle.
- Genre chips and guide genre lines can be hidden; the data stays.

## Web findings that drove the change

- api-docs.torbox.app: `requestdl?redirect=true` is the permalink Torbox tells clients to save
  instead of a CDN URL. CDN URLs go stale ("Invalid Presigned Token"). 307 keeps Range.
- `createtorrent` `add_only_if_cached` → `404 DOWNLOAD_NOT_CACHED` when not held.
- `checkcached` ~100 hashes per request. `mylist` cache is 600 s; `bypass_cache` sparingly.
- Usenet is the same shape with `usenet_id`; `createusenetdownload` takes an NZB link/file and
  `add_only_if_cached`.
- Real-Debrid `instantAvailability` is still disabled (error_code 37). Adding an uncached magnet
  starts a download; professional apps delete it if it does not finish at once.
- Reddit/2026: Android TV Torbox buffering is often CDN/presigned-token/decoder, not only buffer
  seconds. Permalinks + no HTTP cache on media + deeper VOD start are the app-side fixes.

## Done (keep this section current)

See git diff for the actual edits. Planned files:

- `TorboxClient.kt` — permalink builder, usenet list/add/requestdl, chunked checkcached.
- `StremioAddons.resolveTorrent` — Torbox permalink first, RD owned/instant only, delete unfinished RD.
- `DebridPreferences` / `ProviderPreferences` / `GeneralPreferences` — `hideProviderNames`, `hideGenres`.
- Settings, ProviderBanner, LiveGuide, Discover/VodBrowse/ShellChrome — honour those flags.
- `PlaybackBufferPolicy` / `HttpTransport.mediaClient` — deeper VOD start, 60 s media read.

## Not done / risks

- No NZB source addon is installed by default, so Usenet only plays what an addon or the cloud
  locker already has. Direct NNTP is not implemented on purpose.
- Device run and screenshot pass not done in this note yet.
