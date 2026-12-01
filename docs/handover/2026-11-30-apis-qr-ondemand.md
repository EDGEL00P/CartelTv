# Handover: APIs, QR sign-in dialogs, On Demand (2026-11-30)

Mailbox name: `opencode`.

## Request (user's words)

"Finish wiring all Correct apis and fix QR codes dialogs to look more professional for sign ins and other
aspect use the web for infomation you need, and finish wiring in on demand so everything will work 100%"
Then, asked which APIs first: "Everything and it only shows tv provider list atm so something must be wrong".

## Working reading

1. On Demand shows only the TV-provider list; Stremio/Cinemeta rails are missing there. Find and fix.
2. Finish remaining add-on wiring: `AppLauncher.player` passes no stream text or `proxyHeaders` to the player
   (`nav/AppLauncher.kt:56`), so player badges and header forwarding are dead.
3. One shared, professional device-code dialog for every QR sign-in (Real-Debrid, Torbox, Trakt, AllDebrid,
   Simkl, sessions, companion, login phone panel, YouTube), adopted at all call sites.
4. Verify the On Demand path end to end on the device.

## State at start

- Much of the Stremio protocol work from the 2026-11-29 note is already in the tree (StremioClient,
  CatalogRows anime, BadgePacksPane). Uncommitted, from other sessions.
- VodBrowse freeze fix written 2026-11-29, never compiled or run.

## Steps

- [x] QR dialog component written (`ui/settings/DeviceCodeCard.kt`: `QrCard`, `DeviceCodeState`, `DeviceCodeBody`, `DeviceCodeCard`); adopted in DebridPairPanel (Real-Debrid + Torbox), TraktPairPanel, SettingsAccounts (Simkl + Stremio), CompanionOverlay, LoginScreen PhonePanel, YouTubeSignIn. New strings `settings_code_expires_in`, `settings_scan_or_enter`.
- [x] Player stream text/proxyHeaders wiring already exists (`StremioClient.Metum.details` -> `AddonHubScreen:469` -> `PlayerHostActivity`). Nothing to do.
- [x] Compile 1 passed (BUILD SUCCESSFUL). Then: removed the now-dead strings (`trakt_scan`, `settings_on_your_phone_open_the_link`, `settings_go_to`) and unused imports in TraktPairPanel, DebridPairPanel, YouTubeSignIn; dropped the duplicate companion hint caption. Second compile running.
- [x] On Demand cause fixed: `loadCatalogRows` throws when no add-on manifest answered (was silently empty -> provider-only page); `VodBrowse` shows `vod_addons_failed` transient when add-ons fail while provider shelves fill the page.
- [x] Refresh-ahead device codes (web-researched 2026 pattern): fresh code requested 60 s before expiry in `TraktPairing.awaitConfirmation` and `DebridPairPanel` (`REFRESH_AHEAD_MS`/`MAX_REFRESHES`); `DeviceCodeView.expiresAtMs` fixed at issue; Trakt expiry `remember(device)` in the panel.
- [x] Phone dashboard as sign-in surface (user direction): `companion/SigninRelay.kt` publishes pending/linked/failed; DeviceCodePanel and TraktPairing publish. `PhoneCompanionServer.stateJson` adds `signin`, `signinDone`, `typing` (label + live text); `lastPhoneSeenMs` + `phoneSeenRecently()`.
- [x] Real-time transport (web-researched): SSE — `companion/CompanionBus.kt` version counter bumped by PhoneTyping/SigninRelay; server `GET /api/events` streams `data: stateJson` on change with 15 s heartbeat, REQUEST_DEADLINE cap; page uses `EventSource`, falls back to 2 s polling without it. `/api/signin/dismiss` POST clears the relay. CompanionPage: sign-in card (Open and approve / Dismiss) under the header, live mirror card on the Type tab.
- [x] Typing mirror both ways: `PhoneTyping.text` updated from `HouseField` via `snapshotFlow` (password fields opt out via `mirrorText = false`); per-field QR pill suppressed while a phone is seen within 2 min (1 s tick), returns when the phone goes quiet.
- [x] SHIELD verified on the new release build (18:16 install): On demand shows add-on rails ("publicdomainmovies", "3d Movies", "Action") beside the provider rails, with rich hero details. Not provider-only. Device released when playback started (user driving).
- [x] Release build (`:app:assembleRelease`) passed with all of today's work; signed with the debug keystore and installed on the SHIELD.
- [ ] Emulator screenshots of `DeviceCodeCard` NOT taken: the emulator's adb kept flapping (device/offline/not-found), another session's arm64 `assembleDebug` twice overwrote the x86 APK, and the tree is mid-edit by other sessions (`HomeDeck.kt:339` broke `:app:compileDebugKotlin` at 18:5x — theirs, not this work). Rebuild x86 (`bash .agents/gradle <you> :app:assembleDebug -Pcarteltv.abi=x86`) when quiet, install `CartelTV-debug-x86.apk` on emulator-5554, open Settings > Accounts > Real-Debrid Link and screenshot the card.
