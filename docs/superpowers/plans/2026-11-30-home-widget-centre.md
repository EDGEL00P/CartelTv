# Home widget centred under the nav Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Move the homepage widget carousel (Today / holiday countdown / weather) from the band's right side to a full-height card centred under the nav bar, and stop its copy ellipsizing.

**Architecture:** One-file change in `app/src/main/java/com/carteltv/tv/ui/home/HomeDeck.kt`: the widgets overlay's band Row (Spacer + weighted Carousel) becomes a top-centred box holding a fixed-width Carousel; `SlideCopy`'s column widens; the countdown's unit gap tightens. `DeckStage.kt` is untouched — the hero copy keeps overlaying the band's lower-left.

**Tech Stack:** Kotlin / Jetpack Compose (androidx.tv.material3 Carousel), Gradle via the shared build script.

**Spec:** `docs/superpowers/specs/2026-11-30-home-widget-centre-design.md`

## Global Constraints

- No test source sets exist and they must not be recreated (project AGENTS.md). Verification = compile + SHIELD screenshots.
- **No commits**, `stash`, `checkout --`, `clean` or `reset` unless the user asks.
- Build only through `bash .agents/gradle opencode <gradlew args>`; never `gradlew --stop`.
- Mailbox at task start, before building, before reporting; never as its own step.
- Colour, type, radius, spacing and motion come from `ui/theme/` — the new width constant is a layout size (dp), allowed here like the existing `heroWidth`; every colour/type/gap change uses existing `ThemeSpec` values only.
- Re-read a file right before editing (shared tree).

## Exact edits

In `HomeDeck.kt` (line numbers as of 2026-11-30 19:40):

1. **Widgets composable (lines 224–286).** Replace the band content
   `Row(banner.clip(...)) { Spacer(Modifier.width(heroWidth)); Box(Modifier.weight(1f).fillMaxHeight()) { Carousel(...) } }`
   with
   `Box(banner.clip(...), contentAlignment = Alignment.TopCenter) { Carousel(modifier = Modifier.fillMaxHeight().width(WidgetWidth) ...) }`
   keeping every Carousel argument and modifier `.onFocusChanged` / `.focusProperties` / `.onKeyEvent` / `.focusRing` / `carouselState` / indicator exactly as they are.
2. **New constant** next to the other file-level vals (near `SLIDE_MS`):
   `private val WidgetWidth = 480.dp`
   `heroWidth` stays exactly as it is — it sizes the deck's hero copy in `DeckStage(heroWidth = ...)`.
3. **Comment rewrite (lines 231–233).** The comment explains the right-half anchoring; rewrite to say the card is a centred pane under the nav and the deck's copy composes over its lower-left (option B).
4. **`SlideCopy` (lines 380–385).** `fillMaxWidth(0.42f)` → `fillMaxWidth(0.58f)`; update its doc comment (lines 370–372) which says "the copy holds the right half only" to match the new column.
5. **`HolidaySlide` (line 359).** Row spacing `ThemeSpec.Space.lg` → `ThemeSpec.Space.md`.

Fallback (device-verified): if the holiday title still ellipsizes at `ThemeSpec.Type.display` (36sp), drop the widget title one rung — `fontSize`/`lineHeight` → `ThemeSpec.Type.titleL` (26sp) — in `SlideCopy` only. If a clock unit still truncates, the gap drops to `ThemeSpec.Space.sm`. No other sizes change.

## Review Focus

1. **Long holiday names** ("Christmas", "Valentine's Day", "Australia Day") at the display step over the new 0.58f column — pinned by Task 2 step 3 (no ellipsis anywhere on the widget).
2. **Hero copy over the card** — title and Watch now stay legible over the centred card's lower-left; the text shadow does the work today over photos, verified again in Task 2 step 3.
3. **Focus behaviour unchanged** — OK still opens the holiday/weather destination, focus ring on the centred card, Down leaves to the rails. Pinned by Task 2 steps 3–4.
4. **Empty state** — the no-rails branch reuses the same overlay; the widget must sit centred there too. Pinned by Task 2 step 5 (empty state can only be forced if a rail filter empties; otherwise verified by code read).

---

### Task 1: Centre the widget card and fit its copy

**Files:**
- Modify: `app/src/main/java/com/carteltv/tv/ui/home/HomeDeck.kt` (lines 224–286, 359, 370–414; new constant near `SLIDE_MS`)

**Interfaces:**
- Consumes: nothing new.
- Produces: unchanged public surface; `widgets` overlay signature and Carousel behaviour identical.

- [ ] **Step 1: Mailbox + re-read**

Chain `bash .agents/inbox opencode` with `rg -n "Spacer\(Modifier.width\(heroWidth\)\)|fillMaxWidth\(0.42f\)" app/src/main/java/com/carteltv/tv/ui/home/HomeDeck.kt` to confirm the file still matches this plan's line map.

- [ ] **Step 2: Apply edits 1–5**

Re-read lines 200–460 immediately before editing. Apply the exact edits above.

- [ ] **Step 3: Compile**

Run: `bash .agents/gradle opencode :app:compileReleaseKotlin`
Expected: BUILD SUCCESSFUL (pre-existing warnings only).

- [ ] **Step 4: Verify the diff**

`git diff app/src/main/java/com/carteltv/tv/ui/home/HomeDeck.kt` — only this file, only edits 1–5; no Carousel argument dropped, `heroWidth` still passed to `DeckStage`.

### Task 2: Verify on the device and hand over

**Files:**
- Modify: `docs/handover/CONSOLIDATED.md` (append dated section)

- [ ] **Step 1: Claim device + install**

Chain inbox with the DEVICE claim; if the claim is fresh, wait for release instead of taking over. `adb -s 192.168.8.242:5555 install -r app/build/outputs/apk/debug/CartelTV-debug.apk` after `bash .agents/gradle opencode :app:assembleDebug`.

- [ ] **Step 2: Restart and capture**

`am force-stop com.carteltv.tv` + `am start -n com.carteltv.tv/.MainActivity`, screenshot → `widget_centre.png`. Shrink and read.

- [ ] **Step 3: Judge**

Card centred under the nav, full band height; "Christmas" (holiday slide), the Today date and all four clock units un-truncated; hero title/Watch now legible over the card's lower-left; focus the widget (DPAD to it) and screenshot the focus ring; press OK (holiday screen opens), Back returns.

- [ ] **Step 4: Apply the fallback if needed**

If the title or a unit still ellipsizes: apply the fallback row, rebuild, recapture. If neither is needed, note it.

- [ ] **Step 5: Handover + mailbox**

Append the dated section to `docs/handover/CONSOLIDATED.md` (request, change, verification, what was not verified). Post DONE on the mailbox. Release the DEVICE claim. No commit unless asked.
