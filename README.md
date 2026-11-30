# CartelTV

An Android TV app for live TV and on-demand streaming: Xtream / Stalker / M3U playlists for live
channels, Stremio-style add-ons with Real-Debrid and Torbox for movies and shows, a full EPG guide,
multi-view, and a custom launcher surface — built around a Media3 playback engine tuned for the
flaky-reality of IPTV providers. Developed against an NVIDIA Shield TV; GPL-3.0 (see `LICENSE`,
with derived work attributed in `NOTICE`).

- **Platform:** Android TV (leanback), Android 11+ (`minSdk 30`, `targetSdk 36`)
- **Engine:** Kotlin, Jetpack Compose for TV, Media3/ExoPlayer 1.11.1 with custom renderers and
  extractors (Dolby Vision, MAT passthrough, lenient HLS)

## Build

Dependency versions are locked (`gradle.lockfile`s, regenerate with
`./gradlew dependencies --write-locks`). Build-tools, NDK and CMake versions are pinned once in
`gradle/libs.versions.toml`. You need an Android SDK (`local.properties` pointing at it) with those
components installed. From the repo root:

```bash
./gradlew :app:assembleDebug          # debug APK
```

## Documentation

The docs live in [`docs/`](docs/README.md) and follow a few written conventions (sentence-case
headings, verified links, a dated index). Start points:

- [docs/README.md](docs/README.md) — the docs index
- [docs/playback.md](docs/playback.md) — how the playback engine is built to survive bad providers
- [docs/epg.md](docs/epg.md) — how the app gets and matches its guide data
- [docs/adr/](docs/adr/0001-media3-player-stack.md) — records of the significant design decisions

Update a doc in the same change as the code it describes.

## Feeds the app reads

| Feed | URL |
|---|---|
| EPG guides | `https://github.com/EDGEL00P/CartelTv/releases/download/epg-latest/epg_<CODE>.xml.gz` |
| Sports guide | `https://edgel00p.github.io/CartelTv/sports-guide.json` (generated every 6h by GitHub Actions from `scripts/generate-sports-guide.py`) |
| EPG index | same release, `manifest.json` |

