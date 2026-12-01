# 2026-11-30 — Shield sleeps when inactive (opencode)

Request: "fix shield to go to sleep when inactive".

Evidence: `dumpsys power` on 192.168.8.242 showed the Shield awake with our app's
`SCREEN_BRIGHT_WAKE_LOCK 'WindowManager'` (uid 10137) held for 7 min while MainActivity was resumed
and a media session played — the window flag `KEEP_SCREEN_ON` was held while nothing was watched.
Cause: `PlayerHostActivity` set `FLAG_KEEP_SCREEN_ON` unconditionally in onCreate (even paused),
and `YouTubeMusicScreen` set it while audio played.

Fix:
- `PlayerHostActivity.kt`: unconditional flag removed; `WindowManager` import removed.
- `PlayerScreen.kt`: local `screenAwake()` sets/clears `FLAG_KEEP_SCREEN_ON` from
  `playWhenReady && playbackState == STATE_READY`; called from `onPlayWhenReadyChanged`,
  `onPlaybackStateChanged`, once after `playWhenReady = handover?.playing`, and the flag is cleared
  in the player's `onDispose`. Import `android.view.WindowManager` added.
- `YouTubeMusicScreen.kt`: KEEP_SCREEN_ON add/clear removed (audio-only screen); bars hide/show kept.

Not yet done: compile/install/device verification of the new build. Live-video surfaces that
legitimately hold the screen (YouTube video screen, MultiView, SportsWatch FeedPicture) left as-is.

## Complete (1 Dec 2026, later)
- Tree's motif/theme breakage was fixed by other sessions; compileReleaseKotlin + assembleDebug pass.
- Installed CartelTV-debug-arm64-v8a.apk on the SHIELD and verified on device:
  - Player playing: window fl= contains KEEP_SCREEN_ON (screen stays on).
  - Media pause: flag cleared within ~2 s (system sleep allowed). Media error: stays cleared.
  - Fresh tune after error: flag set again.
  - Player closed: flag gone from MainActivity.
  - End-to-end: screen_off_timeout=15s, stay_on_while_plugged_in off -> idle Shield went
    mWakefulness=Asleep, Display Power: state=OFF.
- Device settings restored afterwards (screen_off_timeout=1800000, stay_on_while_plugged_in=7).
  NOTE: the device also has stay_on_while_plugged_in=7 ("stay awake while charging"), which by
  itself prevents sleep while plugged in — the original complaint persists until that device
  setting is cleared (user decision, dev device shared with other sessions).
