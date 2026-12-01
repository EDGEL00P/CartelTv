# Home widget: full-width banner + live card preview — design

## Why (viewer's words, three rounds)

The homepage widget must be the **full width of the TV**, centred under the nav; **no text of any sort
may conflict with it** (nothing overlaps the photo, and its own copy never truncates); **no dark tint**
on the photos; and it must **auto-adjust to whatever card the viewer is looking at**, showing "not just
text but the whole card".

## What exists today (relevant)

- `HomeDeck.kt` widgets overlay: a carousel (Today / holiday countdowns / weather) in the hero band,
  currently a 480dp centred card (this session's intermediate state), slides carrying a 0.90-alpha
  glass pane and text shadows over their photos.
- `DeckStage.kt`: draws the band, the deck's hero copy (`Hero`: picked card title + action button)
  bottom-left over the band, and computes the focused card, publishing it as `LocalDeckSelection`
  with the comment "the selection pane yields to the widgets whenever focus is on the hero copy or
  the widget row". `HomeDeck` imports `LocalDeckSelection` but never reads it — the live preview was
  plumbed, not built.
- `RowsTop = 276.dp` is `DeckStage`-private and shared by every page that hosts a deck (Home, Sports,
  Live TV, On demand). Growing it globally would reshape those pages too.

## The design

Two surfaces, one band, no overlap anywhere:

```
│ nav bar                                                │
│████████████ banner: clean photo, edge to edge █████████│  ← full TV width, no insets, no radius,
│                                                        │     no overlay/scrim/text — the photo
│                                                        │     exactly as authored
│ [card art?] Title (2 lines)      Mon · 30 November     │  ← copy row: everything with words
│ [Resume]  Continue · 27m left    Christmas in 25 days  │     lives here, nothing on the photo
│ ──────────── shelves (start ≈70dp lower) ───────────── │     + the slide indicator
```

**Banner (photo only, clean).** Full bleed width; the slide photographs draw at full strength —
`TodaySlide`/`HolidaySlide` lose their `graphicsLayer { alpha = 0.90f }` glass and the
`ThemeAmbience`/`HolidayBackdrop` dark overlay tints; no `SlideCopy` on the photo; the indicator's
dark chip moves into the copy row. When the viewer browses the shelves, the banner auto-adjusts:
it shows the focused card's own artwork full-bleed instead of the seasonal photo. When focus leaves
the deck (nav, top bar, widget, copy row), the seasonal slides return and keep auto-advancing.

**Copy row (every word lives here).** Below the banner, full width, left/right split so nothing
collides:

- Left — the card being looked at: its title, caption (progress / "Continue · 27m left") and the
  action button (Resume / Watch now), auto-updating as focus moves along the rails. This is the deck
  copy, moved out of the band; it is the "whole card" with the banner's artwork above it.
- Right — the widget's own copy for the active slide: weekday + date, the live holiday countdown
  (coloured units, tabular numerals), or the weather reading; plus the slide indicator. Never
  truncates: the column is sized for "Christmas", the full date and all four clock units, verified
  on the device.

**Scoping the geometry.** `DeckStage` gains an optional `heroCopyRow: Dp = 0.dp` (default keeps every
other page exactly as it is): when a page passes a height, the band's bottom band-height is reserved
for that page's own copy row, `rowsTop` grows by it, and the deck copy renders in the row instead of
over the band. Home passes ≈100dp; Sports/Live TV/On demand pass nothing and see no change.

**Focus.** Unchanged paths: entry focus still lands on the widget, widget's DOWN still enters the
rails, the row's action button keeps the hero-copy focus behaviour; UP from the rails reaches the
banner. The row's button is the only focusable text; the copy row itself never fights the banner.

## Non-goals

- Other pages' decks (Sports, Live TV, On demand) keep today's band exactly (default params).
- No change to the slide set, holiday data, weather data, theme scheduling or the wallpapers.
- No new artwork: the browsing banner reuses each card's existing artwork at full bleed.

## Risks / costs

- The shelves start ≈70dp lower: the first row's peek shrinks; page-down still moves rail by rail.
- Focused card artwork at full bleed is cropped wider than its card shape — checked on the device for
  the three card shapes so nothing reads stretched.
- Weather slide's temperature moves to the copy row; its on-photo treatment is removed with the tint.

## Verify

- `compileReleaseKotlin` + `assembleDebug` green; SHIELD screenshots: idle (clean seasonal photo,
  date/countdown row), browsing (focused card's art full-bleed + that card's title/caption/button,
  countdown still ticking), focus ring on the widget and on the row's button, Back/focus restoration,
  and one other deck page (Sports) unchanged.
