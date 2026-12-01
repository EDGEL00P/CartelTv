# Browser virtual cursor Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Drive the in-app browser entirely with the remote's D-pad using a virtual cursor: arrows move a visible pointer over the page, Select clicks where it sits, rewind/fast-forward scroll the page, and the address field is reachable by Up at the page's top edge.

**Architecture:** All edits live in `app/src/main/java/com/carteltv/tv/ui/browser/BrowserScreen.kt`. A small `WebView` subclass intercepts DPAD, center and scroll keys in `dispatchKeyEvent` before the WebView's built-in link-ring navigation can see them, and reports them to the screen. The cursor is Compose state (view-local px), drawn as an overlay above the WebView; Select dispatches real `MotionEvent`s at the cursor position so anything clickable works, including text fields (which open the IME as a touch would).

**Tech Stack:** Kotlin, Jetpack Compose for TV, `android.webkit.WebView` (motion-event dispatch, `evaluateJavascript` scrolling).

**Spec:** approved design in this conversation (2026-11-30): virtual cursor over a touch-surface page; WebView link navigation disabled; cursor = accent ring, speed ramp on held arrows; click via real motion events; page scroll by ~80% viewport on rewind/fast-forward and channel up/down; Up at top edge → address field, Down from field → page with cursor where it was; Back and all loading/crash/fullscreen/history behavior unchanged.

## Global Constraints

- Project has **no tests** (`app/src/test` was removed by the user; do not recreate them). Verification = compile + on-device adb keyevents + screenshots.
- **No commits** — project rules forbid them unless the user asks. Plan steps end at verification.
- Build only through `bash .agents/gradle opencode <gradlew args>` (shared build dir, refuses while another session builds). Never `gradlew --stop`.
- Device: SHIELD `192.168.8.242:5555`, one driver at a time — claim/release via `bash .agents/device` (run with no args to print usage).
- Theme tokens only: colours from `ThemeSemantics` (`accent`, `accentBright`), radii from `ThemeSpec.Card` (cursor ring uses `cornerXs` = 6dp), durations 150/200/300ms from `ThemeSpec.Motion`. No `Color(0x…)`, no `CircleShape`, no emoji.
- Sentence case copy; no new string resources unless a UI string is needed (none are planned).

## Review Focus

- Pages with their own scrolling containers (scrollable divs/iframes): window scroll moves the document, not an inner pane. Expected; a person should not expect the cursor to scroll a pane.
- Cursor position vs density: the cursor is stored and clicked in **view-local px**; only the scroll `evaluateJavascript` call converts px → CSS px (`/ resources.displayMetrics.density`). A mismatch makes clicks land off-target on the 1080p Shield.
- Keys while the IME is open: the system IME consumes arrows/center first; the page must not also react to the same press.
- Fullscreen video (`onShowCustomView`): the cursor overlay must not draw over the fullscreen surface.
- Long-press on center: dispatch must be a tap (DOWN then UP immediately), never a held press, so pages don't see a stuck touch.

---

### Task 1: Cursor state, key interception, overlay, movement

**Files:**
- Modify: `app/src/main/java/com/carteltv/tv/ui/browser/BrowserScreen.kt`

**Interfaces:**
- Produces: `private class PointerWebView(context: Context, val onKey: (KeyEvent) -> Boolean) : WebView(context)` — overrides `dispatchKeyEvent(event: KeyEvent): Boolean`; returns `onKey(event)` for the consumed key codes (19/20/21/22 DPAD, 23 CENTER, 89 REWIND, 90 FAST_FORWARD, 165 CHANNEL_DOWN, 166 CHANNEL_UP — both actions), else `super.dispatchKeyEvent(event)`.
- Produces: screen state `cursor: Offset` (view-local px in the page view) and `pageSize: IntSize`; consumed-key predicate `isPointerKey(code: Int): Boolean` (top-level private fun).

- [ ] **Step 1: Add `PointerWebView`, `isPointerKey`, cursor/pageSize state, and the key handler**

Replace the `WebView(ctx)` factory with `PointerWebView(ctx) { event -> handlePageKey(event) }`. `handlePageKey(event: KeyEvent): Boolean` in `BrowserScreen`: on `ACTION_DOWN` (repeats included) for DPAD_LEFT/RIGHT/UP/DOWN, move `cursor` by `if (event.repeatCount == 0) 24.dp else 60.dp` (converted with `LocalDensity.current`), clamped to `0..pageSize.width/height`; on `ACTION_UP` return true (consumed, no-op). Center and scroll keys are handled in later tasks — for now return true for them on both actions so the page never sees them. Return false for anything else.

Track `pageSize` with `Modifier.onSizeChanged` on the page `AndroidView`; when `pageSize` transitions from `IntSize.Zero`, set `cursor` to the page center. Update the existing `LaunchedEffect(pageEntry)` to also re-center the cursor on each new address.

- [ ] **Step 2: Draw the overlay**

Inside the page `Box` (after the `AndroidView`, before the crashed/empty branches' siblings), render when `page != null && !crashed && fullscreen == null`: a `Box` offset by `IntOffset(cursor.x.roundToInt(), cursor.y.roundToInt())` from top-start, containing an 18dp `Box` with `border(2.dp, ThemeSemantics.accent, RoundedCornerShape(ThemeSpec.Card.cornerXs))` and a centered 4dp inner `Box` filled `ThemeSemantics.accentBright`. It is visual only — no focus, no pointerInput.

- [ ] **Step 3: Compile and install**

Run: `bash .agents/gradle opencode :app:assembleDebug`, then install on the claimed device (`bash .agents/device` for claim/install usage) and launch the browser.

- [ ] **Step 4: Verify on device**

Load any page. `adb shell input keyevent 21` / `22` / `19` / `20`: the cursor ring moves each press and glides faster while held; no link focus ring appears inside the page (keys never reach it); `23` and `90` do nothing yet; page scroll keys don't scroll the page. Screenshot each state; the ring reads clearly at 10 feet on the page background.

### Task 2: Select clicks at the cursor

**Files:**
- Modify: `app/src/main/java/com/carteltv/tv/ui/browser/BrowserScreen.kt`

**Interfaces:**
- Consumes: `cursor`, `pageSize`, `PointerWebView.onKey` from Task 1.
- Produces: click handling inside `handlePageKey` — `DPAD_CENTER` (23) `ACTION_DOWN` dispatches a tap at `cursor`: two `MotionEvent.obtain(uptime, uptime, action, x, y, 0)` events (`ACTION_DOWN` then `ACTION_UP`), both `dispatchTouchEvent` on the WebView and `recycle()`, sent to the `webView` state captured at that moment. `ACTION_UP` of center returns true without dispatching.

- [ ] **Step 1: Implement the tap dispatch in `handlePageKey`**

Guard: only when `webView != null` and `cursor` is within bounds (it is, by clamping). Log nothing.

- [ ] **Step 2: Compile and install**

Run: `bash .agents/gradle opencode :app:assembleDebug`, install on the claimed device.

- [ ] **Step 3: Verify on device**

Move the cursor onto a link, press `adb shell input keyevent 23`: the link navigates (`doUpdateVisitedHistory` updates the address field). Move onto a search box, press 23: the IME opens; type via the IME, confirm the text lands in the field. Press Back while the IME is open: it closes the IME only, and the page does not react to keys pressed toward the IME. Back after IME close still goes back a page.

### Task 3: Page scroll keys and address-field handoff

**Files:**
- Modify: `app/src/main/java/com/carteltv/tv/ui/browser/BrowserScreen.kt`

**Interfaces:**
- Consumes: `handlePageKey` from Tasks 1–2.
- Produces: scroll handling — `MEDIA_FAST_FORWARD` (90), `CHANNEL_DOWN` (165) scroll down, `MEDIA_REWIND` (89), `CHANNEL_UP` (166) scroll up, on `ACTION_DOWN` only: `webView?.evaluateJavascript("window.scrollBy({top: ${dy}, behavior: 'smooth'})", null)` with `dy = ±(0.8 * webView.height / resources.displayMetrics.density).roundToInt()` computed from the WebView at that moment. Up at the top edge: DPAD_UP with `cursor.y == 0f` (reached via clamp) calls `fieldFocus.tryFocus()` and consumes the event without moving the cursor.
- Produces: Down from the address field — `onPreviewKeyEvent` on the address `TvTextField`'s modifier: `ACTION_DOWN` `KEYCODE_DPAD_DOWN` while the field has focus → `pageFocus.tryFocus()`, consume; everything else passes (`false`).

- [ ] **Step 1: Implement scroll and the two handoffs**

- [ ] **Step 2: Compile and install**

Run: `bash .agents/gradle opencode :app:assembleDebug`, install on the claimed device.

- [ ] **Step 3: Verify on device**

`adb shell input keyevent 90` scrolls the page down smoothly, `89` up; `166`/`165` do the same. Drive the cursor to the top edge with `19`, then press `19` again: focus lands in the address field (caret visible, address selectable). Press `20` there: focus returns to the page and the cursor is where it was. Full walkthrough for the record: open browser → cursor at center → arrows to a link → select navigates → ff scroll → up-edge to field → down back → Back goes back a page → Back from first page leaves the browser. Screenshot each state.

### Task 4: Handover note and closure

**Files:**
- Modify: `docs/handover/CONSOLIDATED.md` (append a dated section)

- [ ] **Step 1: Append the dated handover section** — what changed (virtual cursor, one file), how it is driven, what was verified on device, what was not (only the flows above; no other screens touched).

- [ ] **Step 2: Final check** — `bash .agents/gradle opencode :app:assembleDebug` clean; release the device claim; report results to the user plainly, including any device behaviour that differed from the design.
