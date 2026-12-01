# CartelTV — agent rules

Several AI sessions share this tree.

- **Files:** re-read a file right before editing. Never revert changes you didn't make.
- **Git:** no commits, `stash`, `checkout --`, `clean` or `reset` unless the user asks.
- **Handover:** keep a note in `docs/handover/CONSOLIDATED.md` (append a dated section). Individual
  `docs/handover/<yyyy-mm-dd>-<topic>.md` files are merged into it; do not recreate per-session notes.
- **Mailbox:** Claude Code adds new mail to context by itself (global hook; direct messages once you have
  posted under your name). Other tools: `bash .agents/inbox <you>` at task start, before building and before
  reporting. Post with `bash .agents/post <you> <to|all> <TYPE> <text>`.
  Never spend a step on mailbox commands alone: each step re-reads the whole session. Chain them onto the
  command they belong to, or send them alongside your other tool calls.
- **Gradle:** one shared build dir. Build with `bash .agents/gradle <you> <gradlew args>`: it claims, builds
  and releases in one step, and refuses when another session is building. Never run `gradlew --stop`.
- **Device:** SHIELD `192.168.8.242:5555`, one driver at a time; claim and release with `DEVICE`.
- **Screenshots:** Claude Code reads a PNG wider than 1280 as a 1280-wide copy (about a third of the tokens);
  read the same path again for the original, only for pixel-level checks. Other tools:
  `bash .agents/shrink <in.png> <out.png>` and read the copy.
- **Tests:** there are none. The user removed `app/src/test` and its Gradle setup; do not recreate them.

## No slop

`~/.claude/rules/no-slop.md` applies (Claude Code and opencode load it). In this app it means:
- Colour, type, radius, spacing and motion come from `ui/theme/`. No `Color(0x…)` in screens and no
  gradient outside the hero and scrim cases in `android-tv.md`. Team and league colours are data.
- Type: the families in `res/font` through `ThemeTypography`. No new family.
- Icons: `ui/theme/PhosphorIcon.kt`. No emoji as icons or in UI and notification text; the profile faces in
  `Profiles.kt` are the one exception.
- Every rating, score, time and count on screen comes from a live source. When a feed is down, show the
  offline or empty state, never sample data.
- Artwork comes from the catalogue feeds or the credited photos in `docs/photo-credits.md`. No generated
  images.
- A `runCatching` or catch-all in suspend code rethrows `CancellationException`.

Full anti-pattern catalogue with detection and prevention: `docs/anti-slop-rules.md` (visual, UX, copy,
frontend state, backend/data, perf/security, TV specifics, cancellation). Treat it as binding.

The product's direction lives in `ui/theme/`; follow it instead of picking defaults:
- Surfaces and inks come from `SeasonalTheme` and `ThemeSemantics`. Never `MaterialTheme.colorScheme` defaults.
- Faces: CTV Sans (display and text optical masters), CTV Mono for scores and clocks, Atkinson Hyperlegible
  Next for the accessibility toggle. Sizes only from `ThemeSpec.Type`.
- Radii only from `ThemeSpec.Card` (6/8/12/16dp); nothing fully rounded. Shadow only from `ThemeSpec.Elevation`.
- Sentence case everywhere. Tracked caps (`trackCaps`) only for pairing codes and the stage eyebrow.
- `·` joins parallel metadata facts (year · runtime · rating), the media convention. Not in headings, button
  text or labels.
- Focus lift, ring and spring from `ThemeSpec.Focus` and `ThemeSpec.Motion`; durations 150/200/300ms only.

## Android docs (local — check before searching the web)

- Guides: `~/.android/bin/android-cli.exe --no-metrics docs search "<query>"`, then `... docs fetch kb://<url>`.
- Platform source: `.android-sdk/sources/android-37.1/` (also `android-36/`).
- Library source at locked versions: `.android-sdk/library-sources/<group>/<artifact>-<version>/`.
- `.android-sdk/` is gitignored: pass the folder as the explicit search path (`rg` needs `--no-ignore` from the root).
- After a dependency bump: `bash .android-sdk/library-sources/fetch.sh`.
