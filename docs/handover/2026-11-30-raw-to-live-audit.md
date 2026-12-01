# 2026-11-30 — "Raw to Live and Real" screen-by-screen audit

Request (user's words): "Fix all Raw aspects up to look more Live and Real" — scope confirmed as
"Everything": sweep every screen for sample/static data where live data belongs, missing
loading/empty/error/offline states, and UI that ignores `ui/theme/`. Approach approved: audit each
screen against `docs/anti-slop-rules.md` + `android-tv.md` "Finished means", fix causes in batches,
then build and verify on the SHIELD with keyevents + screenshots.

Constraints:
- SHIELD was claimed by another session at start (`widget-centre verification`); claim with
  `DEVICE` before device work.
- Build via `bash .agents/gradle opencode <args>`; one shared build dir.
- No commits; `app/src/test` does not exist (do not recreate).

## Findings (updated per screen)

- Home (`HomeDeck.kt` `scoreLine`): a live fight with no posted score rendered a fake "0–0".
  `ScoreboardModel` already documents fights keep no running score, but Home's card bypassed
  `side()`. Fixed in `scoreLine` by mirroring the model's `scored` rule: no posted score +
  fighting sport (or called-off game) → a bare dash instead of "0–0". `LeagueCatalog` import added.
- `YouTubeScreen.kt:298` placeholder title: withdrawn — momentary, honest localized label; the
  player replaces it with the real title once streams resolve.
- Checked and clean: Home state handling (`suspendRunCatching` rethrows cancellation,
  `catalogSettled`/`librarySettled`/`scoresSettled` loading gate, shelves omitted when empty),
  Live guide + Sports guide + Scores + Discover + Library + Search + Weather + Radar + YouTube +
  YouTube Music + AddonHub + Debrid downloads + Recents + MultiView all have PageLoading /
  PageError / EmptyState paths, all `Color(0x…)` sits in `ui/theme/`, no TODO/stub/sample-data
  markers, no hardcoded user-facing literals outside brand names.

## Done

- Audit of all screens complete (Home, Live TV, Sports, On demand, YouTube, Apps/AddonHub,
  Settings, playback, MultiView, Search, Browser, Weather, Library, Recents, Screensaver).
- Applied the one code fix above.

## Next

1. `:app:compileDebugKotlin` ran and FAILED — but on `SportsGuide.kt:132/135/368`, another
   session's in-flight edit, not my change. Mailed all via `.agents/post` so the editing session
   knows. My `HomeDeck.kt` `scoreLine` change is intact (another session reformatted it with
   braces around the `when` arms; logic unchanged).
2. Rebuild once the tree compiles again, then device pass when the SHIELD claim frees:
   Home → guide → scores flows with keyevents, screenshot, and the fight-card change if a fight
   is live.
