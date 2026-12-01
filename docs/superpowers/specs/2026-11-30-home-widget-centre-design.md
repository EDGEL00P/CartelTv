# Home widget centred under the nav — design (small change)

## Why

The homepage widget (the hero-band carousel: Today / holiday countdown / weather slides) sits on the
band's right side. The viewer wants it centred under the nav bar, full size (option B picked from two
sketches): the card keeps today's presence and slides to the centre; the hero title and Watch now
overlay its bottom-left like a normal hero.

Also fixed while the layout is open (defects seen in today's screenshots): the slides' copy column
truncates its own content — "Christm…" on the holiday title, "seco…" on the countdown, "30 Nove…" on
the Today slide. Nothing on the widget may ellipsize.

## The change

`app/src/main/java/com/carteltv/tv/ui/home/HomeDeck.kt` (widgets composable + slide copy):

- The band row `Spacer(heroWidth) + weight(1f) { Carousel }` becomes a top-centred box holding the
  Carousel at a fixed `WidgetWidth = 480.dp`, full band height. The deck's hero copy (`Hero(...,
  width = heroWidth)` in `DeckStage.kt`) is untouched and overlays the card's lower-left, as option B.
- The carousel indicator keeps its bottom-end position inside the card; focus ring, key handling,
  `down = downTo`, auto-advance and the empty-state branch (which reuses the same overlay) unchanged.
- `SlideCopy`'s column widens (0.42f → ~0.58f of the card) and the countdown's unit gap tightens
  (`Space.lg` → `Space.md`) so the holiday title, the Today date and the four clock units fit;
  the exact value verified on the device. If "Christmas" still ellipsizes at the display step, the
  title drops one type step for this widget rather than shrinking the whole hierarchy.

## Non-goals

- No change to the slide set (Today / holidays / weather), their photographs, the theme tie-ins
  (`ThemeAmbience`, `HolidayBackdrop`, `holidayWash`), or `DeckStage.kt`'s copy/layout.
- No change to selection-pane behaviour (the widget yields to the picked card as today).

## Verify

- `compileReleaseKotlin` green; `:app:assembleDebug` installed on the SHIELD.
- Screenshots: home with the calendar theme (Today + Christmas countdown slides), plus focus on the
  widget (focus ring on the centred card) and Back/focus-restoration untouched. Nothing ellipsized;
  the card reads centred under the nav; title/Watch now legible over its lower-left.
