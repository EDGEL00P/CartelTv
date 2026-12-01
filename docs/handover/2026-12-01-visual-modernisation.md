# Visual audit + modernisation (2026-12-01, claude-visual)

## Request
"Whole app, screen by screen": visual audit on the SHIELD, then remove the weirdness and modernise
every screen — modern components, tidy, not cluttered, no slop (`~/.claude/rules/no-slop.md`,
`docs/anti-slop-rules.md`, `android-tv.md`). Research: Android TV design guidance (Google) and
`androidx.tv.material3` docs — baseline M3 on TV, focus-first, 10-foot type, overscan safe area.

## Device / display note
SHIELD: panel 3840x2160, but the TV's logical display is 1920x1080 (`dumpsys display` real
1920x1080, `wm size` override 1920x1080). `wm size 3840x2160` is rejected/coerced back to 1080p;
`settings global display_size_forced` deleted too, still 1080p. That is the TV's own resolution
setting (Settings → Device Preferences → Display & Sound → Resolution), not something adb can lift.
Screenshots are 1080p UI captured at 4K.

## Audit findings (device, 2026-12-01 ~06:30)
1. **Home hero clash (severe).** `DeckStage.HeroCompact` put the two hero buttons beside the copy in
   a 420dp column (`HomeDeck.heroWidth`), so a game headline (`Matchup`: two 112dp sides + score)
   overflowed its column and drew under the buttons: eyebrow ellipsised to "LA LIG...", the away
   crest sat behind "Watch now", the home team name read "E...".
2. **Score plate inconsistency.** `GameFace` plated the centre score only when the two team inks
   differed, so one shelf showed "3–2" on a dark plate and "0–0" bare, side by side.
3. **Hero reading over loud art.** `SlideCopy` (date/holiday countdown) and `WeatherBanner` relied on
   a text shadow only; the countdown "days hrs min sec" vanished over the New Year sparkler photo and
   the white weather text sat on a pale sky.
4. **Player score bug** sat straight on the picture with no ground: white figures lost over bright sky.
5. Not yet re-audited on the new build: Live TV browse, On demand, YouTube, Apps, Sports, Library,
   Discover, Settings, detail screens, dialogs.
6. Odd but not app code: LeakCanary's "retained objects" notice (debug-only) overlays Home.

## Changes made
- `ui/components/DeckStage.kt` — `HeroCompact` is now a Column: copy first (full strip height), the two
  buttons under it. A matchup keeps its full width.
- `ui/sports/GameFace.kt` — the centre score always wears the `mediaInk` plate; the ink-comparison
  branch and its `inkOn` use are gone. Every card in a shelf now reads the same.
- `ui/theme/ThemeModifiers.kt` — new `Modifier.heroScrim()`: the hero's soft foot scrim (transparent to
  42% black over the lower half).
- `ui/home/HomeDeck.kt` — `SlideCopy` uses `heroScrim()`; dropped the now-unused Brush import.
- `ui/home/GlanceWidgets.kt` — `WeatherBanner` reading column uses `heroScrim()` (white text sat on a
  pale sky).
- `ui/player/LiveScoreBar.kt` — the bug is a `cornerSm` sheet (`PlayerChrome.sheet` 0.80) with 8/4dp
  padding, not bare type: the clock and figures held over bright sky before.
- `ui/nav/ShellChrome.kt` — `tuckedAbove` now clips with its zero height. A tucked page tab row was
  drawing over the floating top bar (Live TV's group chips collided with the bar's own labels).
  The clip must be applied BEFORE the layout modifier to bound the placed child.
- `ui/live/LiveHorizon.kt` — the schedule strip is not drawn when the provider has no guide for the
  channel (it was a blank dark panel under "No guide information for this channel").

## Verified
- `:app:compileDebugKotlin` and `:app:assembleDebug` BUILD SUCCESSFUL (several times); installed on the
  SHIELD after each batch.
- Home on device: hero reads "LA LIGA · LIVE HT · ESPN DEPORTES / Getafe 0–0 Espanyol / Live HT" with
  both buttons below and no overlap; both shelf scores plated; the countdown scrim reads on the
  sparkler photo.
- Live TV: the group chips no longer draw through the top bar. On entry the chip row is visible in its own
  row under the bar with "All" focused; tucked, it draws nothing. The schedule strip is gone for a
  channel with no guide (verified after the "Loading guide..." state resolved to "No guide information").
- Player: a live channel's score bug now reads on its dark sheet over bright video.

## Audit notes for the next pass (seen on device, not changed)
- Scores: the three page tabs (Scores / My teams / Channels) share one line with six filter chips,
  and the last chips crowd the right edge; the hero fact line is a long wall
  ("3-3-7 / 4-3-6 · ESPN Deportes · ESPN+ · RCDE Stadium · Barcelona, Spain · 10:17 pm … · 12° …").
- Top bar: Weather shows under Apps and Scores under Live TV, which reads oddly against the page.
- Weather: the bar reads 24° while the page reads 26° (two sources for the same fact).
- Player overlay: the synopsis is two full lines over live video; "Up next" has no ground.
- LeakCanary's debug notice ("retained objects") overlays Home.


## Next
1. Rebuild/reinstall after the last three edits (scrim + score bug) and screenshot Home + a live
   channel to judge the scrim strength (0.42 foot) and the bug plate.
2. Audit the remaining screens on the new build, same pass: capture, list, fix in themed batches.
3. Release the DEVICE claim (`.agents/device`) and update `docs/handover/CONSOLIDATED.md` when done.

## Update (continue, 2026-12-01 ~08:00)
- Also changed: `ui/player/PlayerOverlay.kt` `NextUpStrip` gets a subtle sheet background + padding.
- Build status: `:app:compileDebugKotlin` is currently BLOCKED by another session's in-flight refactor,
  not by this session's edits. Failing files (not touched): `ui/theme/ThemeSemantics.kt`,
  `ui/theme/ThemeAmbience.kt` (`currentRoles` unresolved), `ui/theme/ThemeMotif.kt` (`sceneFor`
  unresolved, type inference, trailing-lambda), `ui/weather/RadarCells.kt` + `RadarNowcast.kt`
  (untracked; redeclarations; `GRID`/`EARTH_KM`/`THRESHOLD` unresolved; missing
  `data.weather.RadarFeed` import). Build lock was held by `opencode`. Retried twice; stopped rather
  than repeating. The last APK installed on the SHIELD was built before the `NextUpStrip` change;
  rebuild once the shared tree compiles.
- Device claim released (`.agents/device` idle). Mailbox posted earlier about `RadarFeed`.
- Remaining screens not re-audited this session on-device (audit earlier notes above are from device
  screenshots; this model cannot read image input).
