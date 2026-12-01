# Live TV guide: grid view design (2026-11-30)

## Intent

The live guide's only layout ("Horizon": channel rail + one hero + one channel's schedule shelf)
cannot show what is coming across channels. Research (TiviMate, YouTube TV, Apple TV guide) puts a
cross-channel grid EPG — channel rows, shared time axis, now-line — at the centre of every
best-in-class live TV interface. The guide gains that grid as a second view; the Horizon stays as
the opening "now" view.

## Approaches

1. **Replace Horizon with a grid** — rejected: the broadcast-package landing is distinctive and
   already fits its job (surf one channel, see it large); TiviMate-style grids are familiar but
   generic as the only view.
2. **Polish Horizon only** — rejected: the real gap is cross-channel comparison; no amount of
   polish on a one-channel shelf fixes it.
3. **Grid as a second view, toggled from the chip row** (chosen): zero new data plumbing
   (reuse `GuideData` and `GuideModel.cells()`), the Horizon keeps its job, and the grid answers
   "what's on across channels tonight".

## Design

- **Toggle**: two view chips ("Now" / "Grid") in `GroupChips` trailing, selected state reflects the
  current view; `rememberSaveable` in `GuideContent`, reset per provider.
- **Grid** (`ui/live/LiveGrid.kt`):
  - Window: `now` aligned down to the half-hour, 6 hours ahead (`GuideModel.cells`).
  - One panel (`panelSurface`) holds the whole grid: time header + channel rows.
  - Rows in a `LazyColumn`; each row = fixed channel head (mark, number, name; click tunes) +
    lane with programme blocks positioned absolutely by `offsetMin * pxPerMin`.
  - All lanes + header share one `rememberScrollState`, so time scrolls together; per-lane
    `horizontalScroll` also gives bring-into-view when focus moves off-screen.
  - `pxPerMin` sized so ~2.5 h is visible (`VIEW_MIN` constant).
  - Cells: LIVE = glow top edge + progress bar, tuned/watched on click; FUTURE opens
    `ProgramSheet`; no PAST cells (window starts at now; catch-up lives on the Horizon shelf).
  - Now-line: glow hairline drawn in every lane at the current time; a "Now" chip in the header.
  - Focus: head carries `keyFocusTarget` (zone `live-grid:<pick>`, key = channel id) so Back from
    the player restores the same channel row; lanes use `focusRestorer` for last-cell return;
    `entryFocus` on the first row when nothing is remembered.
- **Strings**: `live_view_now`, `live_view_grid`, `live_hint_grid`.

## Non-goals

No new guide fetching, no category colour coding (colours stay theme/data-only), no player overlay
changes, no recording/alert features beyond what `ProgramSheet` already has.

## What's left to the builder

Device verification (build + screenshots) once the other session releases the SHIELD; the shared
Gradle slot must go through `.agents/gradle`.
