# Handover: universal trick-play previews → release-group subtitle memory (2026-11-30)

Session: opencode, mailbox name `opencode-trickplay`. In progress.

## Request

User picked "universal trick-play previews" from an online research pass, then confirmed everything must run
on the SHIELD only. Later: "just do whatever you want to make this better".

## What was found

- Trick-play previews already exist: `engine/playback/SeekThumbnails.kt` (MediaMetadataRetriever, 10 s
  buckets, 320×180, memory-only 24-frame cache, FailureBreaker), wired at `PlayerScreen.kt:391-404`, shown in
  the seek HUD (`PlayerOverlay.kt:597-604`) and as chapter stills (`ChapterRow.kt:126`). Gated OFF by default
  (`seek_thumbs` preference, `PlaybackPreferences.kt:102`); toggle in Settings → Playback
  (`SettingsPlayback.kt:63-73`). Live/recordings/provider-hosted are excluded (`StreamLinkCheck.kt`).
- A draft `engine/trickplay/SpriteSheet.kt` was written before this discovery and was deleted unused; it was
  never compiled. The plan file `docs/superpowers/plans/2026-11-30-trickplay.md` is obsolete in its premise
  (the feature exists); kept as a record.

## Now building: per-release-group subtitle offset memory

`PlayerTiming` already persisted the subtitle offset per title (`titleSubtitleOffsetMs(refId)`), but two
different rips of the same title share that one value, and rips go out of sync differently. Change:

- `PlaybackPreferences.kt`: new `titleGroupSubtitleOffsetMs(ref, group)` /
  `setTitleGroupSubtitleOffsetMs(ref, group, ms)` stored as `"$ref/$group|suboffset"` in the existing
  title-memory map (LRU-capped like the rest).
- `PlayerTiming.kt`: new `streamUrl` param; `ReleaseQuality.group(filename)` (existing parser,
  `data/scrape/ReleaseQuality.kt:86`) gives the release key; the group's remembered offset wins over the
  title-wide one; `set()` persists both.
- `PlayerScreen.kt:304` passes `streamUrl`.

Ruling: no UI for the group memory — it does the right thing invisibly; a release without a group in its
name falls back to the title-wide value as today. Cost if wrong: a group key with an unwanted 0 can only be
fixed by setting the offset again for that group.

## Next step

Compile (`:app:compileDebugKotlin` via the shared gradle claim), then enable `seek_thumbs` on emulator-5554
and verify the existing trick-play previews on a VOD stream with D-pad scrubbing (screenshots). Then post
DONE.

## Not verified

Nothing compiled or run yet. Build slot was held by another session's release build during this work.
