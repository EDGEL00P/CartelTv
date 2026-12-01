# System apps dropdown panel + hide system apps from rails — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** System apps leave every Apps-screen rail and gain a dropdown panel under the bar's Apps title; the All apps overlay keeps listing everything.

**Architecture:** One new boolean on `LauncherApp` set at load; the rails filter reads it; a new `AppsSystemPanel` in `ShellChrome.kt` reuses `BarPanel`/`BarRow` exactly as `SportsLeaguePanel` does. No new repository, no new screen.

**Tech Stack:** Kotlin, Jetpack Compose (androidx.tv.material3 conventions in repo), no new dependencies.

**Spec:** `docs/handover/2026-11-30-system-apps-panel.md` (design approved by user 2026-11-30).

## Global Constraints

- **No tests exist and none may be created** — the user removed `app/src/test`; verification is compile + on-device (`AGENTS.md`).
- **No commits** unless the user asks (`AGENTS.md`): skip any commit step.
- No `Color(0x…)`, no new fonts/radii; only `ui/theme/` tokens (`no-slop.md`).
- Build only via `bash .agents/gradle opencode <args>`; never `gradlew --stop`.
- `runCatching`/catch-all in suspend code must rethrow `CancellationException`.
- Sentence case UI copy; no emoji.

## Review Focus

- Shield reality: `FLAG_SYSTEM` includes YouTube, YouTube Music, Play Store. After this change they appear ONLY in the dropdown panel and All apps overlay. Confirm the panel list and overlay are complete on device.
- Focus: the panel must not trap focus (Back closes panel per house contract) and the bar's other titles stay reachable.
- Empty state: if the device has zero system launcher apps, `hasPanel` is false and the bar behaves exactly as today.
- Recents rail: it filters `shelfApps`; after filtering, a system app the user just opened must not leave a dangling empty rail (rails already self-remove when `cards.isEmpty()`).
- `LauncherApp` copy semantics: it carries a PNG string for the icon; the panel must not decode on every recomposition.

## File Structure

- `app/src/main/java/com/carteltv/tv/data/apps/AppsRepository.kt` — `LauncherApp.system` field; set at construction in `load()`.
- `app/src/main/java/com/carteltv/tv/ui/apps/AppsScreen.kt` — filter `shelfApps`.
- `app/src/main/java/com/carteltv/tv/ui/nav/ShellChrome.kt` — `hasPanel` for APPS; panel branch; new `AppsSystemPanel` private composable.
- `app/src/main/res/values/strings.xml` — `apps_system_panel`.

## Task 1 — `LauncherApp.system` flag

- [ ] Step 1.1: In `AppsRepository.kt:17`, add `val system: Boolean = false` as the last property of `LauncherApp` (default keeps any other constructor calls compiling — verified: only construction site is `AppsRepository.kt:79`).
- [ ] Step 1.2: In `collect()` (`AppsRepository.kt:66`), compute `val system = ri.activityInfo.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0` and pass it at line 79: `LauncherApp(label, pkg, drawableToPng(icon), system)`.
- [ ] Step 1.3: Check: `rg -n "LauncherApp\(" app/src/main/java` shows only line 79 constructing with the new arg. Compile: `bash .agents/gradle opencode :app:compileReleaseKotlin`.
- [ ] Step 1.4: Update handover note `docs/handover/2026-11-30-system-apps-panel.md` (done step).

## Task 2 — Rails hide system apps

- [ ] Step 2.1: In `AppsScreen.kt:75-93` (`shelfApps` remember block), add to the filter chain: `.filter { !it.system }`. Favourites, recents rail, most-used and Other apps all derive from `shelfApps`, so one filter hides system apps from every rail. The All apps overlay reads `InstalledAppsCache.apps` directly (`AllAppsOverlay.kt`) and is untouched.
- [ ] Step 2.2: Check the consequences by reading, not guessing: `rest` (`AppsScreen.kt:117`) may now be empty — the rails list already filters `cards.isNotEmpty()` (`AppsScreen.kt:212`), so the Other apps rail disappears on its own. The `allApps` card is appended to `rest` (`AppsScreen.kt:204`); if `rest` is empty the All apps card vanishes too — append it to the favourites rail's list instead if that rail exists, or to the first non-empty rail, so the overlay stays reachable. Decide by reading the local code; the invariant is: **an Apps page must always offer the All apps card somewhere**.
- [ ] Step 2.3: Compile (command as in 1.3). Update handover note.

## Task 3 — Apps title drops a panel

- [ ] Step 3.1: In `ShellChrome.kt:358-361`, extend `hasPanel`: `|| (id == AppSection.APPS && InstalledAppsCache.apps.any { it.system })`. `InstalledAppsCache` is imported in this file already (verify; add the import if not).
- [ ] Step 3.2: Add the panel branch in the panel switch (`ShellChrome.kt:398-411`, after the YouTube branch):
  ```kotlin
  } else if (panel.id == AppSection.APPS) {
      AppsSystemPanel(modifier = panelModifier)
  }
  ```
  No navigation callback — picking a row launches the app.
- [ ] Step 3.3: Write `AppsSystemPanel` next to `SportsLeaguePanel` (`ShellChrome.kt:661+`), modelled on it:
  - Reads `InstalledAppsCache.apps.filter { it.system }` (cache order is already clutter-last from `AppsRepository.load()`; do not re-sort).
  - `BarPanel(modifier) { items(systemApps, key = { it.packageName }) { app -> BarRow(app.label, null, selected = false) { AppLauncher.openApp(context, app.packageName) {} } } }` — check `BarRow`'s actual signature first; `SportsLeaguePanel:676` passes a crest through a named param — use the same param for the app icon if it takes an image, else icon = null and label only.
  - A `System_apps` header row is NOT needed if the panel already has the house panel chrome; add the string only if a header row is required by the layout pattern.
  - Click closes nothing explicitly — launching leaves the panel behind the launched app; the app taking the foreground dismisses it. If `AppLauncher.openApp` requires a callback, pass one that hides the panel state (`open = null` is local to the bar; if unreachable, do nothing — the launched activity covers it).
- [ ] Step 3.4: Add `<string name="apps_system_panel">System apps</string>` to `strings.xml` only if step 3.3 uses it. Comment style: why-comments only.
- [ ] Step 3.5: Compile. Update handover note.

## Task 4 — Device verification (SHIELD 192.168.8.242:5555)

- [ ] Step 4.1: `bash .agents/gradle opencode assembleRelease`, install, launch (use `.agents/gradle` claim/release; one driver at a time with `DEVICE`).
- [ ] Step 4.2: `adb shell input keyevent` to the Apps screen; screenshot: no system apps on any rail (YouTube/Play Store absent), All apps card still reachable on the remaining rails.
- [ ] Step 4.3: Focus the bar, focus the Apps title: panel opens with system apps; D-pad down through it, OK launches one (e.g. Play Store), Back returns; screenshot panel open and closed.
- [ ] Step 4.4: All apps overlay (open it): YouTube, Play Store still listed. Screenshot.
- [ ] Step 4.5: Back on the Apps page, click the Apps bar title: panel toggles. Back closes the panel before leaving the page.
- [ ] Step 4.6: Append results to `docs/handover/2026-11-30-system-apps-panel.md`, mark complete, list what was and was not verified.

## Notes for the executor

- Re-read each file right before editing; sibling sessions share this tree (`AGENTS.md`).
- If `slot in item.sections` click logic makes the Apps title unable to navigate from another page (it must still navigate — panel opening is for focus/browsing and on-page toggle), mirror exactly what Sports does today and change nothing else.
- Do not "improve" adjacent copy or code; this plan only.
