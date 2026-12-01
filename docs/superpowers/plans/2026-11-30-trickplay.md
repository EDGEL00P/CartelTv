# Universal Trick-Play Previews Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan
> task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.
>
> **This project has no test suite** (the user removed `app/src/test`; do not recreate it). Every task's
> verification is `:app:compileDebugKotlin` plus, where marked, emulator-5554 screenshots. Project rule:
> no commits — update `docs/handover/2026-11-30-trickplay.md` instead.

**Goal:** Scrub-bar frame previews in the main player for every non-YouTube stream, generated on the
SHIELD, in-process — no PC, no embedded server.

**Architecture:** A `FrameHarvester` grabs frames with `MediaMetadataRetriever` (seek + `getFrameAtTime`)
into 10×10 sprite sheets cached in the app cache dir; a `TrickPlayFrames` facade exposes the same
`frameAt`/`picture` shape as `data/youtube/YouTubeSeekFrames.kt`; `PlayerScrubber` renders the frame above
the track while focused. Deviation from the approved design (documented in conversation): MediaMetadataRetriever
instead of a second ExoPlayer — same on-device outcome, far less code, no GL readback; revisit only if MMR
fails on real formats.

**Tech Stack:** Kotlin, Compose, Media3 (context only), `android.media.MediaMetadataRetriever`, OkHttp is
already on the classpath but not needed for this.

**Spec:** `docs/handover/2026-11-30-trickplay.md` (design approved in conversation, 2026-11-30).

## Global Constraints

- Everything runs on the SHIELD / emulator. No PC component, no server process.
- Colours, radii, type, spacing from `ui/theme/` (`ThemeSpec`, `PlayerChrome`); no `Color(0x…)` in screens;
  no emoji; sentence case; `·` not used in headings or labels.
- `runCatching`/catch-all in suspend code must rethrow `CancellationException`.
- No placeholder art: when no frame exists yet, the scrubber shows its current look (clock chip only).
- Build via `bash .agents/gradle opencode-trickplay :app:compileDebugKotlin`; one shared build slot.
- Emulator is `emulator-5554`; never the SHIELD (`192.168.8.242:5555`).
- No commits, no `git stash/checkout --/clean/reset`.

## Review Focus

- A user scrubbing during playback: harvest work must never stall or interrupt the playing decoder; MMR
  runs on `Dispatchers.IO.limitedParallelism(1)` with a single in-flight request.
- Cancellation: leaving the player or switching streams mid-harvest must release the retriever and stop the
  loop (cooperative check per frame; `CancellationException` rethrown).
- Disk growth: sprites live in `context.cacheDir/trickplay/` and are pruned by an LRU byte budget (48 MiB).
- Wrong-media poisoning: a sheet is only ever read under its own stream key (URL hash + duration).
- Focus/D-pad: the preview must not change focus order, key handling, or scrubber size when present or absent.

## File Structure

- `app/src/main/java/com/carteltv/tv/engine/trickplay/SpriteSheet.kt` (new) — disk sprite: encode/decode a
  10×10 JPEG sheet, crop a frame, track which frame indices exist, prune by byte budget. Pure storage logic.
- `app/src/main/java/com/carteltv/tv/engine/trickplay/FrameHarvester.kt` (new) — MediaMetadataRetriever
  seek-and-grab loop, one frame per call, steered by a target position; sequential.
- `app/src/main/java/com/carteltv/tv/engine/trickplay/TrickPlayFrames.kt` (new) — facade: `frameAt(positionMs,
  durationMs)`, `suspend picture(frame)`, `release()`; mirrors `YouTubeSeekFrames`' LruCache + FailureBreaker
  shape but backed by sheets on disk.
- `app/src/main/java/com/carteltv/tv/ui/player/PlayerScreen.kt` (edit) — own a `TrickPlayFrames` for the
  current VOD media item (keyed by URL + duration), pass it down through `PlayerControlBar`.
- `app/src/main/java/com/carteltv/tv/ui/player/PlayerControlBar.kt` (edit) — `PlayerScrubber` takes an
  optional `frames` and shows the frame above the track while focused.

## Task 1 — SpriteSheet (disk sprite)

1. - [ ] Write `SpriteSheet.kt`: a class holding one 10×10 sheet (frame width/height fixed at capture time),
       path in `cacheDir/trickplay/<key>/<sheetIndex>.jpg`, plus a small sidecar JSON of present frame
       indices. API: `suspend fun read(index): Bitmap?`, `suspend fun write(index, bitmap)`, `fun frame(index):
       Bitmap?` (in-memory crop), `fun has(index): Boolean`; static `fun prune(dir, maxBytes)`.
       JPEG quality 80; decode with `inPreferredConfig = RGB_565` (same as `YouTubeSeekFrames.fetch`).
2. - [ ] Compile: `bash .agents/gradle opencode-trickplay :app:compileDebugKotlin` — expect BUILD SUCCESSFUL.
3. - [ ] Update the handover note (Task 1 done, files touched).

## Task 2 — FrameHarvester (on-device grab)

1. - [ ] Write `FrameHarvester.kt`: constructor takes `(context, url: String, headers: Map<String, String>,
       sheet: SpriteSheet store factory)`. `suspend fun grab(atMs: Long): Bitmap?` — create a
       `MediaMetadataRetriever`, `setDataSource(url, headers)`, `getFrameAtTime(atMs * 1000,
       OPTION_CLOSEST_SYNC)`, scale to 160 px wide, release the retriever **in `finally`**, return the bitmap.
       Retriever per call (cheap, avoids leaking a native object across cancellation).
2. - [ ] Guard: `runCatching` must rethrow `CancellationException`; all failures log once via
       `android.util.Log.w` and return null (caller's FailureBreaker stops retrying).
3. - [ ] Compile — BUILD SUCCESSFUL.

## Task 3 — TrickPlayFrames (facade)

1. - [ ] Write `TrickPlayFrames.kt`: mirrors `YouTubeSeekFrames`: `frameAt(positionMs, durationMs)` →
       `(sheetIndex, column, row)` at 10 s/frame; `suspend picture(frame): Bitmap?` — in-memory crop when
       present, else `grab` + `write` then crop; one in-flight job (`limitedParallelism(1)`), `FailureBreaker`
       semantics identical to `YouTubeSeekFrames`; `release()` evicts the sheet LruCache (2 sheets kept).
2. - [ ] Sheet cache keyed `"$sheetIndex"`; in-memory crop path copied from `YouTubeSeekFrames.crop` with the
       same out-of-bounds guard.
3. - [ ] Compile — BUILD SUCCESSFUL.
4. - [ ] Update the handover note (engine complete).

## Task 4 — Player wiring

1. - [ ] In `PlayerScreen.kt`, locate where the current media item's url/headers/duration are held (the same
       state that feeds `PlayerControlBar`'s `position`/`duration`). Add a `remember(url, duration)` owned
       `TrickPlayFrames?`: null for live (duration ≤ 0) and for the YouTube path; `DisposableEffect` calls
       `release()`.
2. - [ ] Pass it through `PlayerControlBar(...)` → `PlayerScrubber(frames = ...)`. No other call sites exist
       (`PlayerScrubber(` appears only at line 244 and its definition 539 — verified 2026-11-30).
3. - [ ] Compile — BUILD SUCCESSFUL.

## Task 5 — Scrubber preview UI

1. - [ ] In `PlayerScrubber`: while `focused`, launch a coroutine on the current `target` (keyed on
       `target`) collecting `frames?.picture(frames.frameAt(target, duration))` into
       `remember { mutableStateOf<Bitmap?>(null) }`; a moved target supersedes the previous request.
2. - [ ] Render: when the bitmap is non-null, show it above the track at `atFraction(headFrac)` where the
       clock chip currently sits (replace the chip's left position with a Column: bitmap above, chip below, or
       bitmap left of the chip if width allows — keep inside the 52 dp box's top edge, ≤ 160×90 dp, radius
       `ThemeSpec.Card.cornerXs`, border `PlayerChrome.focusFill` hairline). The clock chip stays visible.
3. - [ ] Bitmap null → current look, byte-for-byte. No new strings, no icons.
4. - [ ] Compile — BUILD SUCCESSFUL. Update the handover note.

## Task 6 — Emulator verification

1. - [ ] Install on `emulator-5554`: `adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk`
       (built by the gradle wrapper; the release slot may be busy — use a debug build only).
2. - [ ] Play any VOD stream, focus the scrubber, step right several times with D-pad; screenshot:
       preview frame visible above the track, clock chip readable, nothing clipped (safe area holds).
3. - [ ] Step right rapidly (hold): confirm no ANR, playback continues, preview updates or simply stays on
       the old frame; `adb -s emulator-5554 logcat -d | findstr trickplay` shows no error spam.
4. - [ ] Confirm playback health: no `PlaybackStallGuard` trips caused by the harvest (watch logcat during
       scrubbing), audio never pauses.
5. - [ ] Live/YouTube regression: open a live channel and a YouTube video — scrubber looks exactly as before.
6. - [ ] Update the handover note with what was seen and what was not; post DONE as `opencode-trickplay`.
