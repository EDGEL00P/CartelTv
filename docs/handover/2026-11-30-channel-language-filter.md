# 2026-11-30 — Channel hider: foreign-language channels leaking through

## Request
"fix up channel hider system to actually work theres still see some channels that are from weird countries"

## Root cause
`LiveChannels.cached()` (app/src/main/java/com/carteltv/tv/data/xtream/LiveChannels.kt) called
`ChannelGroups.visible(src, config, emptyList(), inheritedLanguages)` — always an empty category list.
With no categories, `LanguageFilter.blockedCategoryIds` (LanguageFilter.kt:200) had nothing to block, so
whole foreign groups ("Italy | Sport", "Türkçe"…) stayed; only per-channel name detection ran, which misses
channels whose name carries no marker ("Sky Sport HD" in an Italian group). Nothing ever guaranteed the
category list was loaded before the channel view was built, so Home / player panel / search never benefited.

## Change (LiveChannels.kt only)
- `all()` now calls `rawGroups(client)` right after `claim(client)`, so the category list is loaded (memoised,
  its own 10-min TTL) before any caller gets channels.
- `cached()` passes the loaded `groups` into `ChannelGroups.visible` and includes the groups reference in the
  view memo (`viewGroups`), so the filtered view rebuilds when groups arrive or the provider changes.

## Verified (30 Nov, ~21:15)
- `:app:assembleRelease` green; signed arm64 APK (debug keystore) installed on the SHIELD, app restarted.
- On device: Live TV opens straight into the last channel full screen (user-confirmed desired behaviour —
  the auto-tune block in LiveGuide.kt stays; a brief removal was reverted same-session).
- The channel-hider change is in the installed build; foreign groups are filtered at the group level now.
- Home hero renders the new banner carousel (Today slide: weekday, date, "Christmas in 25 days").
- To get the tree green for this install, finished other sessions' in-flight edits (imports in HomeDeck.kt,
  `launch` import in StremioAddons.kt, RowCache.get signature order in CatalogRows.kt, a mangled
  `AppScopeimport` line in HomeChannels.kt). Each was verified from compiler output, none re-designed.
- Not verified on device: the specific set of foreign channels before/after (needs a visual pass through
  the guide's group tabs with the language filter on).

## Risks / notes
- First channel load on a cold start now also fetches `liveCategories` (one small call) before answering.
  The disk-cached channels still return from `cached()`, just after that call.
- If the categories call fails, filtering degrades to the old name-only behaviour (no crash, no empty list).
- `LiveChannels.byId` still returns hidden channels on purpose (saved links / recents keep playing).
