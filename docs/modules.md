# Gradle modules

*Owner: repo maintainer · Last verified: 2026-11-29*

## Today

| Module | Holds | May depend on |
|---|---|---|
| `:app` | everything not listed below | any `:core:*` |
| `:core:common` | `AppScope`, coroutine helpers, QR encoder, provider-intent sanitizer | no module |
| `:core:network` | HTTP transport, HTTPS upgrade, URL and retry rules, connectivity | no module |
| `:baselineprofile` | baseline profile generator | `:app` |
| `build-logic` (included build) | `carteltv.android.library` convention plugin | n/a |

## Rules

- `:app` depends on core and feature modules; nothing depends on `:app`.
- A core module never depends on a feature module. Feature modules do not depend on each other.
- Library modules apply `carteltv.android.library`; SDK and JVM levels are not repeated per module.
- Use `implementation`; use `api` only when a type appears in the module's public signatures.
- A moved file keeps its package, so callers do not change. `internal` stops at the module edge.
- After adding a module or dependency: `./gradlew :<module>:dependencies --write-locks`.

## Next, in order

1. **`:core:security`** (or fold into `:core:common`): `SecretVault`, `BackgroundWorkScheduler`.
   Nearly all of the data-to-engine edges point at these two.
2. **`:core:data`**: preferences, provider, Xtream, ESPN and the other `data/` clients. Blocked by
   `CartelApp` references in several data files; pass `Context` or an interface in instead.
3. **`:core:media`**: `engine/`. Blocked by a few reads of `AppPreferences`, one `ui/` reference from
   `HlsPlaylistRepair`, and `R`/`BuildConfig` use.
4. **`PrivateDnsController`** stays in `:app` until it no longer reads preferences or names
   `DnsResumeReceiver`.
5. **`:core:ui`** (theme, shared components), then `:feature:*` (live, sports, catalog, player,
   settings). Needs navigation keys separated from `MainActivity` first.

Steps 2 and later move many files. Do them when no other session is editing the tree.

## References

- [Android: common modularization patterns](https://developer.android.com/topic/modularization/patterns)
- [Now in Android: modularization journey](https://github.com/android/nowinandroid/blob/main/docs/ModularizationLearningJourney.md)
