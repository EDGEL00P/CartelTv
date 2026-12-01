# On Demand screen weirdness (2026-11-30, opencode)

## Request
"Fix all On demand screen Weirdness behaviours". User selected all four symptom classes:
visual glitches, wrong/stale content, slow loading/flashing, focus jumps/loses place. Asked to
reproduce on the SHIELD myself.

## Root causes found (static evidence, `app/src/main/java/com/carteltv/tv/ui/catalog/VodBrowse.kt`)
1. **Skeleton flash + full re-sort on every return.** `NavHostLayer.kt:42` composes only the current
   route, so Back from a movie/series detail or player destroys the On Demand composition. On return:
   `providerLoad` produceState restarts at `Loading` (line ~167), `railsState` restarts at `null`
   (line ~516), `groupCatalog` re-groups and re-sorts thousands of titles on `Dispatchers.Default`,
   and focus restore waits for rails. The data cache (`ProviderCatalogCache`) already serves rows
   from memory — the cost is purely recomposition.
2. **Top-bar genre row flashes empty on entry.** `LaunchedEffect(stremioType, genres)` at line 193
   publishes `CatalogNav.genres = emptyList()` while the provider is still `Loading`
   (`ShellChrome.kt:699` hides the row when empty). Same root cause as (1): seeding fixes it.
3. **Full rail rebuild churn.** Every source arrival (content rows, theme rows, SWR revalidate, a
   "more" press) re-runs `buildRails`; the `kept` shelf cache makes provider shelves cheap only while
   `titles` list identity holds — which it does within TTL, but the cache dies with the composition.
4. `suspendRunCatching` is cancellation-safe (checked `core/common/.../SuspendCatching.kt`). Sort
   change keeps card keys stable, so focus holds through sort — not a bug.

## Fix applied (this session)
`VodBrowse.kt`: new private `PageMemory` object — per catalog kind ("movie"/"series") it holds the
last `ProviderLoad.Loaded`, the last built rails and the `ProviderShelf` kept-map, guarded by the
`XtreamClient` identity. `CombinedGrid` seeds `providerLoad` and `railsState` from it and stores
results back after each successful group/build. Provider change (different account) invalidates.

## Device verification — PENDING
Another opencode session holds DEVICE ("reinstalling for theme-veil removal") and the BUILD lock
(2026-11-30 ~21:00). An automation (aut_22c1ccdf3001GxEF3eby2Ys4wh) pings this session every 3 min
until ~21:40 to claim and run the device pass. Steps when free:
1. `bash .agents/gradle opencode :app:compileDebugKotlin --console=plain`
2. Claim DEVICE, install, Home -> On Demand (Movies): screenshot idle; open a title, Back (check
   no skeleton flash + focus restored); genre filter pick; sort change; Back reset.
3. Judge per android-tv.md "Finished means".

## Not addressed (device pass decides)
Visual glitches may belong to the sibling session's in-flight theme-veil/banner work (their claim).
Compile blocked by the shared build lock at time of writing.
