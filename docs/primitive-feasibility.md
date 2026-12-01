# Hard launcher primitives: what works on this app and this box

*Owner: repo maintainer · Last verified: 2026-12-01*

A catalogue of launcher primitives, from device owner to a phone remote, circulates as if each were a switch to
flip. This page checks each one against what this app can actually do on the development SHIELD, and records the
ones already in the tree. It is a status document: every verdict names the evidence, and "on this build" means
the SHIELD named below.

Method: read-only `adb` probes on the SHIELD on 2026-12-01; the public API source at
`.android-sdk/sources/android-37.1/`; the vendor documentation cited inline. No code changed, and nothing was
installed, disabled or reset for this review. Other boxes can differ, and vendor-specific reports are marked
unverified rather than repeated as fact.

Device: NVIDIA SHIELD (`mdarcy`), Android 11 / API 30, build `RQ1A.210105.003`, `user` build,
`ro.boot.verifiedbootstate=green`, bootloader locked, no root. One user, one Google account.

How to read the state column: **Shipped** means the code is in the tree and its platform prerequisites are
present; the evidence says whether the flow was exercised. **Feasible** means not built, but app-side work with
no privileged dependency. **Conditional** names the OS version, user grant or OEM behaviour it needs. **Blocked**
means not possible on this hardware or build. **Unverified** means a vendor claim this review cannot inspect.

## Verdicts at a glance

| Primitive | State | What decides it |
|---|---|---|
| Device-owner launcher | Blocked | `android.software.device_admin=false`; `dpm set-device-owner` also needs every account and extra user removed |
| Magisk / priv-app mode | Blocked | Locked, verified boot; `/system` is read-only. A different build, not an app mode |
| Self-update | Shipped | `ReleaseUpdater` + `REQUEST_INSTALL_PACKAGES`; app-op `allow`; install screen not run |
| Wireless ADB bootstrap | Blocked | The pairing code is system-owned; an app cannot read it to build the QR |
| Ambient mode | Shipped | `CartelScreensaver` is the shipped `DreamService`; the probe record names the pre-rename `CartelDream`; `dumpsys dreams` works; observed |
| OLED burn-in guard | Feasible | App-side; not implemented; no platform dependency |
| Video backdrop | Feasible | In-app surface only; `live_wallpaper=false` blocks the wallpaper route |
| PiP home | Conditional | Blocked on this API 30 box; on a qualified Android 14 TV, `makeLaunchIntoPip` (API 33) starts another app's PiP activity |
| Accessibility overlay launcher | Conditional | Needs an enabled service; focus is taken by remove/re-add; video planes can draw above |
| Watch Next | Shipped | Publisher and reader exist; gap: `READ_TV_LISTINGS` is dangerous and never requested at runtime |
| Preview channels | Feasible | Provider accepts them (`WRITE_EPG_DATA` is normal); stock-launcher display is not guaranteed |
| MediaSession | Shipped | `NotificationListenerGuard` is an enabled listener; sessions were not enumerated |
| UsageStats | Shipped | `PACKAGE_USAGE_STATS` app-op `allow`; used by `AppLaunchHistory`; ordering not exercised |
| TV inputs / HDMI | Blocked | `android.software.tv_input=false`; no inputs; `/sys/class/cec` absent |
| Remote protocol v2 | Feasible | A phone app can pair with the TV's remote service; the launcher cannot own 6466/6467 |
| Focus engine | Feasible | Compose gives requesters, not a policy; repo has no tests, so the reachability check must be debug-only |
| Voice without `RECORD_AUDIO` | Blocked | `SpeechRecognizer` requires it; only activity-based `RecognizerIntent` avoids it |
| Multi-user homes | Blocked | One user exists; switching needs system or device-owner rights |
| Bench harness | Feasible | `gfxinfo`/`framestats` work; no evidence for `lx` |
| Widget host | Conditional | Feature true and `appwidget grantbind` exists; no picker activity, so selection must be built |
| On-device semantic search | Blocked | No AICore on the box; docs scope it to phones and tablets; LiteRT is the alternative |
| Platform-signed mode | Blocked | Requires the OEM key; not distributable |

## Bucket A: privileged paths

### Device owner

`DevicePolicyManager` is annotated `@RequiresFeature(PackageManager.FEATURE_DEVICE_ADMIN)` in the API source,
and `pm has-feature android.software.device_admin` returns `false` on this build. The service is registered
(`service list` shows `device_policy`), the `dpm` command accepts `set-device-owner`, and the device has one
Google account. `dpm set-device-owner` refuses while any account or additional user exists, so both must be
removed first; a factory reset is the reliable way to do that on a TV, but the account is the gate. The feature
flag says NVIDIA did not enable managed provisioning on this firmware, so even a wiped unit is untested. This is
not a feature an APK can ship.

What it would buy is already partly present: `cmd package resolve-activity` returns
`com.carteltv.tv/.MainActivity` as `isDefault=true` for `MAIN` + `HOME`, and the stock launcher is disabled on
this box. Lock task and uninstall blocking need the owner role, but neither is part of the product.

### Magisk / priv-app mode

The box is a `user` build with verified boot green and the bootloader locked. `/system` is dm-verified and
read-only; a Magisk module or a `.replace` inside `priv-app` needs an unlocked bootloader and a patched boot
image. That is a device-modification project, not a mode the launcher can offer.

The permission payoff is also smaller here than the catalogue claims. `com.android.providers.tv.permission.
WRITE_EPG_DATA` and `READ_EPG_DATA` are `prot=normal` on this build (`dumpsys package permissions`) and already
granted; `ACCESS_ALL_EPG_DATA` is `signature|privileged`, which priv-app placement alone does not grant without
the permissions allowlist. The activity-priority lever the catalogue names is a priv-app consequence, not an EPG
one (see [Claims checked](#claims-checked)).

### Self-update

Shipped. `ReleaseUpdater` checks the release feed, downloads the APK with `DownloadManager`, verifies its
SHA-256, and hands it to the system installer through the existing `REQUEST_INSTALL_PACKAGES` permission
(`appops get com.carteltv.tv REQUEST_INSTALL_PACKAGES` returns `allow`). The install flow itself was not run for
this review. The APK must be signed with the installed app's key; a differently signed release fails the
installer's signature check before the update screen appears. This is the one privileged-looking path built for
a retail box after the one-time "install unknown apps" grant. The December 2026 registered-store change does not
remove it; see the corrections.

### Wireless ADB bootstrap

The pairing code is generated by the TV's adb daemon and displayed by system Settings. It is not a public API and
not a readable setting, so an app cannot render its own pairing QR and drive the pairing; the QR payload in the
catalogue needs the code the app cannot see. An app can show the TV's address and open the developer settings,
which removes some steps but not the scan. On this box `adb_wifi_enabled=0` and port 5555 is already open from the
development session, so the bootstrap is moot for development and not shippable for users. The catalogue's
Android 13+ restricted-settings trap is real for the phone-side helper: sideloaded apps can be held back from
sensitive toggles until the user allows restricted settings, and that path was not tested here.

## Bucket B: display and rendering

### Ambient mode

Shipped, observed. `ui/screensaver/CartelScreensaver.kt` is the `DreamService` the manifest declares with
`BIND_DREAM_SERVICE` (`com.carteltv.tv/.ui.screensaver.CartelScreensaver`). The 2026-12-01 probe recorded
`screensaver_components` as `com.carteltv.tv/com.carteltv.tv.CartelDream`, a component name from before the
class was renamed to `CartelScreensaver`; that string has not been re-probed, so it is the probe record's old
name, not the component this build ships. `screensaver_enabled=1` and `dumpsys dreams` showed a working
DreamManager. The Xiaomi "no dream manager" report is vendor firmware we cannot
check here; the failure mode to code for is a missing service, and the app should keep a fallback for it. The
catalogue's fixed 10-minute trigger is not this device's behaviour: `screen_off_timeout` is 1800000 ms and
`screensaver_timeout` is `null`, so the screensaver follows the device's display settings.

### OLED burn-in guard

Not implemented, and purely app-side. The safe surface is the launcher's own chrome: shift the grid and clock by a
few pixels on a slow schedule, dim after a long static period, and never move the video surface. The panel's own
pixel shift is not observable from an app, so the guard has to compose with it rather than fight it. This is one
of the few items on the list with no platform dependency at all.

### Video backdrop

`WallpaperService` is a dead end as a live wallpaper: `android.software.live_wallpaper` is false,
`mDefaultWallpaperComponent=null`, and the selected component is SystemUI's `ImageWallpaper`. An in-app
looping surface behind the tiles is the Projectivy/Emotn approach and works, but it spends decoder budget on a
3 GB box; it has to idle to zero frames when the row is static or the launcher will never hold its frame budget.

### PiP home

The feature flag is true on this build, but TV PiP is an Android 14 feature for qualified models, and this box is
API 30. On API 33+, `ActivityOptions.makeLaunchIntoPip(PictureInPictureParams)` is public and needs no permission:
its documentation says it is "normally used by a Host activity to start another activity that will directly enter
picture-in-picture upon its creation". So a launcher on a qualified Android 14 TV can put another app's
PiP-capable activity in the corner; the condition is the target's `supportsPictureInPicture`, not the launcher's
ability. On this SHIELD the API does not exist and TV PiP is not implemented, so the feature is blocked here.
`PlayerHostActivity`'s own PiP call is a separate API 30 path for CartelTV's player only.

### Accessibility overlay launcher

Possible, with conditions. A `TYPE_ACCESSIBILITY_OVERLAY` window belongs to an enabled `AccessibilityService`
(`KeyRemapService` is already one), so it needs no `SYSTEM_ALERT_WINDOW` prompt; the service itself is enabled in
Settings, and this build already holds `WRITE_SECURE_SETTINGS`, which is the mitigation for OEMs that do not
restart the service at boot. An overlay is not focusable while idle; making it focusable means removing and
re-adding it without `FLAG_NOT_FOCUSABLE`, and while it holds focus the app underneath gets no keys. Hardware
video planes can also draw above overlays on some firmware. That is a lot of conditions for a surface that sits
beside the real HOME rather than replacing it.

## Bucket C: data sources

### Watch Next

Built: `WatchNextPublisher` writes `content://android.media.tv/watch_next_program` rows for unfinished movies,
episodes and YouTube videos, with `carteltv://watch` deep links; `WatchNextRepository` and `ChannelRepository`
read the provider. Two provider rules matter. SQL selection is not supported for query, update or delete on these
tables, so per-row URIs are the only way to change one row. And `android.permission.READ_TV_LISTINGS` is
`prot=dangerous` on this build; it is granted here (`granted=true`), which a grant-all development install
explains. The app's runtime requests are `POST_NOTIFICATIONS`, `RECORD_AUDIO` and location for weather; none is
`READ_TV_LISTINGS`. A fresh sideload without the grant-all flag therefore logs "Watch Next unavailable" in
`WatchNextRepository` and shows no rows, and the publisher cannot read back its own rows to dedupe. A shell
`content query` returned `No result found`; the shell's own grant is not established, so that does not prove the
app has published nothing. The named 13-column projection and the Philips `split_id` failure are vendor reports
that cannot be checked here; asking for named columns is still the right habit.

### Preview channels

`TvContract.PreviewPrograms` exists and `WRITE_EPG_DATA` is `prot=normal` on this build, so the permission
contract allows a `TYPE_PREVIEW` channel and its programs without a privileged install; the create was not
exercised here. The same
no-selection rule applies, so per-program URIs are required. Whether a stock launcher shows the channel after
CartelTV stops being HOME is launcher behaviour, not a provider guarantee; current Google TV launchers read
Watch Next more than preview channels. Treat "survives a stock-launcher comeback" as conditional.

### MediaSession

Shipped. `NowPlaying` and `WatchProgressRecorder` use `MediaSessionManager`; the API source requires
`MEDIA_CONTENT_CONTROL` or an enabled notification listener component, and `settings get secure
enabled_notification_listeners` contains `com.carteltv.tv/...NotificationListenerGuard`. The catalogue's
"without ADB" claim is correct, and this app already relies on it.

### UsageStats

Shipped. `AppLaunchHistory` merges `UsageStatsManager` foreground history into the most-used ordering, and
`appops get com.carteltv.tv GET_USAGE_STATS` returns `allow`. The permission is an app-op granted in Settings,
not a runtime dialog; the app already degrades when it is denied.

### TV inputs and HDMI

Not applicable on this box. `android.software.tv_input` is false, `dumpsys tv_input` shows no inputs, and the
SHIELD has no tuner or HDMI input. `HdmiControlManager` is `@SystemApi`, and `/sys/class/cec` does not exist, so
the raw CEC route would need root anyway. This primitive belongs to a TV-set launcher, not a box launcher.

## Bucket D: input and control

### Remote protocol v2

The protocol is real and documented by open-source clients: mDNS service `_androidtvremote2._tcp`, pairing on port
6467, control on 6466, TLS with self-signed certificates, protobuf framed with a varint length prefix, and a TV
ping every ~5 seconds. The correction is where it runs: the TV's `com.google.android.tv.remote.service` owns those
ports, so a launcher cannot accept the phone's connection. What can ship is a phone app that pairs with the TV's
remote service and injects key codes, which land in whichever app has focus, this launcher included. The client
must not validate the TV certificate, because nothing chains to a CA; the TV remembers the client certificate
after pairing. "Per-device server-cert pinning" overstates it: the client keeps its own key, and the TV remembers
that certificate.

### Focus engine

Feasible, and mostly discipline rather than API. Compose for TV gives `FocusRequester` and `focusRestorer` but no
initial focus and no arrow guarantee; the app already uses `FocusRequester` across its screens. A shared policy
that owns initial focus, restores it on back, and checks that every tile is reachable by arrows is worth building.
The catalogue's "CI tests that fail if a tile is unreachable" conflicts with the repo rule that there are no
tests; the same check can run as a debug-only traversal assertion.

### Voice without the runtime permission

Wrong for `SpeechRecognizer`. The API source says "the application must have `RECORD_AUDIO` permission to use
this class", and `VoiceEngine` checks and requests it, which is why voice works. The permission-free path is
`RecognizerIntent.ACTION_RECOGNIZE_SPEECH` started as an activity: the recognizer app records, and the caller
receives text through `onActivityResult`. That is a different user experience (a system dialog for every
utterance), not `SearchFragment` or `SpeechRecognitionCallback`.

### Multi-user homes

One user exists (`pm list users` shows only `Owner`), with one Google account. `UserManager.getUserProfiles()` can
enumerate profiles, but switching needs `MANAGE_USERS`/`INTERACT_ACROSS_USERS` or device-owner `switchUser`;
`DISALLOW_USER_SWITCH` is a device-owner restriction; `TvSettings.UserSwitchListenerService` is a system
component. On a consumer box with no second user, this is not a launcher feature.

## Bucket E: subsystems

### Bench harness

The measurable parts are real and already used in this repo's baseline: `dumpsys gfxinfo <pkg> reset`,
`framestats` (the last 120 frames), injected key events, `dumpsys thermalservice`, `dumpsys meminfo`. A tool
called `lx` with `lx lint` / `lx bench --tv` returned no evidence of existing; no such tool was found. The
discipline the catalogue describes (medians, interleaved A/B, idle frames, watchdog) is the valuable part, not a
binary.

### Widget host

`android.software.app_widgets` is true and `appwidget grantbind --package <pkg> --user current` exists on the
device. But `cmd package resolve-activity -a android.appwidget.action.APPWIDGET_PICK` returns "No activity found",
and `dumpsys appwidget` shows no providers, hosts or grants. So the host is buildable, the bind grant is an ADB
step, and the picker has to be built from `AppWidgetManager.installedProviders()` because the system one is
absent. Real primitive, real work, and only worth it if a widget the user wants exists.

### On-device semantic search

No AICore: no package on this build, and Google's documentation scopes AICore to Android 14+ phones and tablets.
LiteRT with a small embedding model is possible, but this box has 3 GB (the catalogue's 2 GB is a different
device), the launcher already competes for frames, and a 100 ms cold start is optimistic. Not worth doing before
the focus and frame work.

### Platform-signed mode

Requires the OEM's platform key. An APK cannot obtain it and an app cannot provision it. No.

## Claims checked

1. **"HOME priority 1."** Right for a priv-app, with one condition. `android:priority` "has meaning for both
   activities and broadcast receivers", and when several activities match, only those with higher priority values
   are potential targets. The cap is what makes it a priv-app lever: a non-privileged app that requests above 0 is
   forced to 0 (AOSP `PackageManagerService.adjustPriority`: "non-system applications can never define a priority
   >0"). It is not sufficient by itself, because the default-home role or the user's "always" choice still
   applies. On this box CartelTV is the default home at `priority=0` and no second launcher is enabled, so the
   device cannot demonstrate the ordering either way.
2. **"Device owner ... can block its own uninstall."** True only with the owner role, which needs
   `FEATURE_DEVICE_ADMIN` (false here), no accounts and no additional users.
3. **"PiP home ... a launcher drops into a corner over playing video."** Feasible, with two conditions: a target
   activity with `supportsPictureInPicture`, and TV PiP support. `ActivityOptions.makeLaunchIntoPip` (API 33,
   public, no permission) starts another activity directly into PiP. This API 30 box has neither.
4. **"Voice without the runtime permission."** `SpeechRecognizer` requires `RECORD_AUDIO`. Only activity-based
   `RecognizerIntent` delegation avoids the caller holding it, and that returns through `onActivityResult`.
5. **"Per-device server-cert pinning" for the remote protocol.** The client does not pin the TV certificate: it
   is self-signed and does not chain to a CA, and client implementations do not validate it. The TV stores the
   client certificate after pairing, which is the trust anchor.
6. **"From 1 December 2026, Android 17 QPR2 changes background update rules for alternative stores."** The
   Registered App Stores programme gives registered stores one-tap installs and background updates on Android 17
   QPR2+ from that date; stores that do not register keep today's per-install confirmation. It does not remove
   `PackageInstaller` self-update, and it does not apply to this Android 11 box.
7. **"`READ_TV_LISTINGS` runtime permission, no selection."** It is dangerous on this build and therefore runtime,
   but the app never requests it, so a plain sideload gets no rows. "No selection" is a provider contract for the
   table, not a consequence of the permission.
8. **"`WRITE_EPG_DATA`" as a privileged payoff.** It is `prot=normal` here and granted at install; Magisk or
   priv-app status buys nothing for it.
9. **"Android TV does not support system live wallpapers."** Correct: the feature is false, the default wallpaper
   component is `null`, and only SystemUI's image wallpaper is present.
10. **"`lx lint` / `lx bench --tv`."** No evidence such tooling exists. The measurements are available through
    `gfxinfo` and `framestats`.
11. **"Multi-user on TV is famously half-built."** The framework has users and profiles; this box has one user,
    and switching is a system/owner capability. The statement is directionally right but not a launcher feature.
12. **"Philips TPM191E dies on `split_id`."** A vendor report that cannot be checked here; the named-projection
    habit is sound regardless.

## Hard walls the catalogue names

- **No D-pad injection into other apps without ADB or root.** `INJECT_EVENTS` is a signature permission, so an
  ordinary app cannot post key events into another app. The accessibility service in this app can dispatch touch
  gestures (`dispatchGesture`), not D-pad keys. This is the platform permission model, not a device test.
- **No force-stop of other apps.** `ActivityManager.forceStopPackage` is a system API; `KILL_BACKGROUND_PROCESSES`
  only kills background processes, which is what the app overlay uses. Not a launcher power.
- **Web DRM is Widevine L3 only.** Not measured in this review: `dumpsys media.drm` is not the service name on
  this build (`drm.drmManager` is, and printed no level), and `pm list features` exposes no DRM line. Treat the L3
  claim as unverified here.
- **OEMs do not always restart an accessibility service at boot.** Vendor-specific; this build holds
  `WRITE_SECURE_SETTINGS` and declares `KeyRemapService`, which is the mitigation, but restart behaviour was not
  tested.

## The four open questions

- **`dpm set-device-owner` on TV firmware:** blocked on this unit by `android.software.device_admin=false` and a
  live Google account. Testing it needs a wiped, account-free box; until then, do not design around it.
- **Priv-app HOME priority 1:** real, and priv-app-specific because non-privileged apps are capped to 0. It is
  still subject to the default-home role or the user's "always" choice. See [Claims checked](#claims-checked).
- **WallpaperService outright or just unlisted:** the class exists and SystemUI's `ImageWallpaper` runs, but
  `live_wallpaper` is false and there is no live component. A third-party live wallpaper would not be selected, so
  the dead end is confirmed for this purpose.
- **AICore on any TV build:** no package here and no TV in Google's documented scope. LiteRT is the portable
  answer.

## Recommendation: what is worth building here

These are recommendations, not shipped state.

1. Request `READ_TV_LISTINGS` at the point Watch Next is first used, and verify a row round-trips on a clean
   install. This is the one item that is already built but not reachable for a normal user.
2. A burn-in guard in the screensaver and the launcher chrome. App-side, low risk, no dependency.
3. A focus policy with a debug-only arrow-reachability check. No test suite is allowed, so the check belongs in a
   debug build or a developer overlay.
4. A bench script over `gfxinfo`/`framestats` that records medians and idle frames, replacing the current manual
   baseline procedure.

Skip on this hardware: device owner, Magisk/priv-app, platform signing, PiP home (its API 33 route needs a newer
TV), live wallpaper, AICore, multi-user, a wireless-ADB QR bootstrap, and a launcher-side phone-remote listener.
