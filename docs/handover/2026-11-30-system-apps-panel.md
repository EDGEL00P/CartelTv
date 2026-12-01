# System apps dropdown panel + hide system apps from rails

Status: DESIGN APPROVED (2026-11-30, opencode session)

## Request (user's words)
"get rid of system apps out screen and they can just be drop down selection? wouldn't
they be tidier?" — then: "and hide all system apps". Chosen options: dropdown panel;
hidden from ALL rails (not just Other apps). User knows YouTube/Play Store are system
on Shield and chose all rails anyway.

## Design
1. `LauncherApp` gains `val system: Boolean` (default false for callers that construct
   it elsewhere — check all constructors). `AppsRepository.load()` sets it from
   `ri.activityInfo.applicationInfo.flags and FLAG_SYSTEM`.
2. Nav bar: Apps title (`AppSection.APPS`) gets a panel, same contract as
   Movies/Shows (`ShellChrome.kt` `hasPanel`/`item.sections`, panel shown while the
   bar has focus, click on-page toggles).
3. New `AppsSystemPanel` (next to `SportsLeaguePanel` in `ShellChrome.kt`): `BarPanel`
   of `BarRow`s — icon + label per system launcher app, clutter-last sort
   (`AppsRepository.kt:86-88` ordering), click = `AppLauncher.openApp` + close.
4. Rails filter: in `AppsScreen.kt`, `shelfApps` excludes system apps EXCEPT any that
   are favourited (so a favourited YouTube still shows on Favourites — but NOT on
   most-used/recents/other). All apps overlay unchanged: lists everything.
5. Strings: `apps_system_panel` = "System apps".

## Not doing
- No rail filtering of All apps overlay; no new screen; no overlay reuse.

## Open risks
- `LauncherApp` constructors elsewhere (search before editing).
- CleanerOverlay has its own system computation (`DeviceCleaner.kt:151`) — leave it
  unless trivially unifiable.
- Panel behaviour when Apps page is open: mirror Sports (click toggles panel),
  do not invent new focus rules.

## Progress (2026-11-30, opencode)
- Task 1 done: `LauncherApp.system: Boolean = false` added (AppsRepository.kt:21-22); set in
  `collect()` from `activityInfo.applicationInfo.flags and FLAG_SYSTEM` (AppsRepository.kt:79-85).
  Only construction site verified.
- Task 2 done: `shelfApps` in AppsScreen.kt now filters `!it.system` — hides system apps from
  every rail (favourites derive from shelfApps map lookup, so a system app can't be favourited
  from the shelf; AppPreferences already-stored favourites of system packages silently drop
  out). All apps overlay reads InstalledAppsCache.apps directly — untouched. All apps card
  stays reachable: "other" rail always carries it, so it is never empty.
- Task 3 done: ShellChrome hasPanel gains `(id == APPS && InstalledAppsCache.apps.any { it.system })`;
  panel branch added; `AppsSystemPanel` written next to `SportsLeaguePanel` — BarPanel of BarRows,
  label only (BarRow's image slot is a URL string for league crests, not a bitmap; extending shared
  chrome for one caller rejected). Rows launch via `AppLauncher.openApp(ctx, pkg)` (PIN-locked apps
  get the shell's lock flow for free). No header string needed — panel pattern has no headers.
- Ruling: system apps cannot appear on Favourites even if previously favourited — user chose
  "all rails"; the favourites map lookup drops them silently.
- Compile `:app:compileReleaseKotlin` running in background at time of note.

## Device session (Task 4)
- Device claimed via `.agents/post` (SHIELD 192.168.8.242:5555, already connected).
- `assembleRelease` running in background (shell sh_22b8f1d75001ukB2BARieF7zx4).
- Verification checklist: (1) Apps screen rails show no system apps (YouTube/Play Store absent);
  (2) All apps card still on a rail; (3) bar focus on Apps title opens panel with system apps;
  (4) OK launches one, Back returns; (5) All apps overlay lists YouTube/Play Store; (6) on-page
  Apps title click toggles panel, Back closes it first.

## Next
- Task 4: build, install, device-verify per plan
  (docs/superpowers/plans/2026-11-30-system-apps-panel.md): rails clean, panel open/launch/Back,
  All apps overlay complete.
