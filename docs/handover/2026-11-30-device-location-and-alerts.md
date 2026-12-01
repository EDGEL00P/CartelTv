# Handover: device-location weather + game/weather alerts (2026-11-30)

## Request

"maybe we can fix Weather to be more Device located then?" — after the earlier design for game alerts
+ weather alerts. Combined scope: (1) weather auto-locate prefers the device's own fix and asks for the
coarse-location permission on the Weather screen, (2) severe-weather alerts for the device's own
location, (3) game alerts (score changes + starts-soon) that also pulse the new Home notice banner,
(4) Settings toggles for both. Carries over the notice-banner work from
`2026-11-30-notice-banner-modern.md` (compiled in a previous build; ShellChrome compile errors came
from another session's in-progress file and were fixed by adding the missing `browsing`/`hasFocus`
declarations back).

## State

- `data/weather/WeatherAlertMonitor.kt` (new): polls every 10 min. Device fix first
  (`DeviceLocation.fix`), falling back to the watched place's coordinates. US: NWS via
  `OfficialAlerts` (Severe/Extreme only). Australia: BOM state warning XML
  (`https://www.bom.gov.au/fwo/IDZ00060.warnings_<state>.xml`, state from lat/lon boxes). Posts a
  system notification on channel `carteltv_weather_alerts`; the existing notification listener feeds
  it into the Home banner. Dedup by alert id in `WeatherPreferences.alertedWeatherIds`.
- `ui/weather/WeatherScreen.kt`: requests coarse-location permission on first load when
  `weatherAuto` is on and permission is missing; re-runs locateAuto on grant; starts/stops the
  weather alert monitor.
- `alert/LiveScoreMonitor.kt`: score alerts now gated on `AppPreferences.general.gameAlerts` and
  pulse `NotificationMirror` (banner shows while the app is open); new "starts in N minutes"
  heads-up 15 min before a followed game's `startMs`, said once.
- `ui/settings/SettingsAccounts.kt`: Game alerts + Weather alerts toggles in the Notices section.
- `data/preferences/GeneralPreferences.kt`: `gameAlerts`, `weatherAlerts` (both default on).
- `data/preferences/WeatherPreferences.kt`: `alertedWeatherIds`.
- Strings: `settings_game_alerts(_desc)`, `settings_weather_alerts(_desc)`,
  `weather_alerts_channel`, `weather_alerts_title`.
- Notice banner (`ui/home/NoticeBanner.kt`, from previous task): app icon, relative time, 8 s window
  with draining hairline, slides between notices.

## Next step

1. Build `:app:assembleDebug` (in progress in the background when this note was written).
2. Install to SHIELD (`192.168.8.242:5555`), then:
   - Weather screen: accept the permission dialog; confirm the place becomes the device's suburb
     (reverseGeocode), not the IP city.
   - Weather alerts: with an AU fix, verify the BOM feed actually parses (webfetch got HTTP 403 with
     a plain UA; if the app's UA is also blocked, the fetch returns null and there are simply no AU
     alerts — report honestly, consider a CAP feed pivot).
   - Game alerts: follow a game on Scores, confirm the banner pulses on score change and that a
     pre-game heads-up lands.
   - Settings: both toggles work.
3. Append a dated section to `docs/handover/CONSOLIDATED.md` when done.

## Risks

- BOM XML may 403 for non-browser UAs; the parser is tolerant (title/headline text inside
  `warning`/`item` tags) but the feed structure is unverified — verify on device before trusting.
- BOM state boxes are approximations; border suburbs may hit the neighbouring state's feed.
- `DeviceLocation.fix` inside the monitor's poll runs on Dispatchers.IO — network provider can take
  ~12 s; acceptable at a 10-min cadence.
