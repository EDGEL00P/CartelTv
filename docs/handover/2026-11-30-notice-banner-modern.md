# Handover: notice banner modernisation (2026-11-30)

## Request

User's words: "Clean up all notifications slop in build make more modern not some weird quick 4 second job make me actually beat the test"

Working reading: the Home notification popup was a bare title/text row that blinks for 5 seconds with no
icon, no time, no visible countdown — slop. Rebuild it as a proper modern TV banner. There are no unit
tests (removed by the user); "beat the test" means device verification.

## State

- Rebuilt `NoticeBanner` as a dedicated composable `ui/home/NoticeBanner.kt`:
  - Posting app's launcher icon via PackageManager (fallback `ph_chat_centered_text`).
  - Title (Type.body, SemiBold), text (Type.meta, 2 lines), relative time ("2 min. ago") via DateUtils.
  - 8-second window with a draining accent hairline at the pane's foot so the wait is legible.
  - `AnimatedContent` slides between notices when a new one lands mid-window; timer restarts.
  - Entrance rises from the top on the house mid curve; all tokens from `ThemeSpec`/`ThemeSemantics`.
- `HomeScreen.kt` replaced the inline ~55-line popup with a `NoticeBanner` call; timer/drain state
  (8s window, 50ms tick) lives in the screen; removed now-unused animation imports.
- NOT yet built or verified on device.

## Next step

1. `bash .agents/gradle opencode :app:assembleDebug` (was about to run).
2. Install to SHIELD (192.168.8.242:5555, claim via `DEVICE`), post a test notification, screenshot,
   judge against the TV quality bar (focus untouched, banner legible, drain hairline moves).

## Risks

- `getApplicationIcon` returns adaptive-vector drawables for some apps; only BitmapDrawable paths are
  used — vector icons fall back to the chat glyph. Acceptable for now.
- `suspendRunCatching` is not actually suspend around `getApplicationIcon` (it is a blocking call);
  it is cheap and cached per package via `remember`.
