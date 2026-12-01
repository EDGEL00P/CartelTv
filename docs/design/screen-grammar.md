# Screen grammar

*Status: Phase 1–2 and 4–6 implemented; Phase 7 verification partial; Phase 3 pending · Owner: repo maintainer · Last verified: 2026-12-01*

**Screen grammar** is the structural spec for every CartelTV screen. It defines four archetypes —
Stage, Shelf, Board and Page — one matte stage, one focus readout and one motion budget. The name
describes the system: the archetypes are the vocabulary, but the shell, slots, readout and motion
are the grammar that keeps them one product.

This document owns screen structure. `ui/theme/SeasonalTheme.kt` still owns colour values, and
`ui/theme/ThemeSpec.kt` still owns type, radii, spacing and focus geometry. Where this document
conflicts with an older layout or material note, this document wins for structure. Where it
conflicts with the build-enforced source rules, the build still wins.

The thesis in one sentence: **every screen is one of four layouts on one opaque stage, with one
readout that says what the focused thing is, and motion that only explains a change of state.**

## The system in one page

| If the screen... | Archetype | Primary unit | Readout |
|---|---|---|---|
| leads with one thing and its next steps | **Stage** | Hero copy + rails | Hero copy |
| browses a set of things | **Shelf** | Rail | Bottom band |
| compares time, channels or scores | **Board** | Lane, cell or game tile | Header scorebug |
| reads, chooses or configures | **Page** | Row | None |

One screen, one archetype. A surface that cannot fit one is a named exception, not a fifth layout.
The four archetype names are deliberately unchanged: they are the product vocabulary this spec
defines. The system and document are renamed to Screen grammar because the rules between them are
as important as the layouts themselves.

### Non-negotiables

1. **One archetype per screen.** No Stage/Board hybrids, no Page with a media grid.
2. **One matte stage.** Content sits on the floor; the matte rules below are the only material policy.
3. **One readout where the archetype defines one.** It names the focused item from live data.
4. **One entrance, one spring, one ambient layer.** Motion explains state; it is never texture.
5. **Theme tokens only.** No new colour, family, size, radius or duration outside `ui/theme/`.
6. **No sample data.** Loading, empty, error and offline are designed states, not placeholders.

## Why this exists

The app already has a strong visual identity: CTV Sans, one accent, a 3 dp focus ring, a top-lit card
surface, the deck stage and the broadcast package in the live guide. What it lacks is shared
structure. Home, catalog and detail use `DeckStage`. Search, YouTube and parts of sports use panels
and rails. Live, scores, weather, multiview and settings each invent their own composition. They
share tokens but not grammar, so moving between sections feels like moving between products.

The material layer has the same problem. Content on the default `STAGE` ambience sits on a
wallpaper with a blurred copy behind it, and panels are translucent (0.80–0.86 alpha) with a 36–44
dp blur. Home (`PHOTO`) and Settings (`CARD`) already avoid the blur, but they still inherit the
same translucent panel grammar. That filter sits between the viewer and the artwork, and it is the
most dated visual decision in the app.

This spec replaces it with a smaller, harder system: four layouts, an opaque floor, artwork where
artwork belongs, one readout, one motion budget.

## Current state and target

The spec describes the **target**. Phases 1–2 and 4–7 landed on 2026-12-01, so the rows they cover
describe the current state; Phase 3 (Shelf and Stage) remains the one migration still open. The Board
readout and the Stage hero already exist, so Phase 3 is now the Shelf band and its card contract, not
a second pass over the Stage screens.

| Area | Today | Target |
|---|---|---|
| Top bar | Floor, 1 dp hairline, `BarInset = Safe.horizontal` | Floor, 1 dp rule, `Safe.horizontal` |
| Content panels | No `panelSurface` and no `panel`; content and board plates sit on the floor | Floor; no content panel |
| Cards | Opaque composite over the floor | Opaque composite over the floor |
| Panes | `surfaceModal` fully opaque | 100% opaque |
| Wallpaper | Sharp, and only a Stage fallback; Shelf, Board and Page draw the floor, Home and Weather none | Stage fallback and theme preview only |
| Dialogs | 320 compact, 480 standard, 680 wide; the configuration code is a 720 dp Page | `dialogCompact` / `dialogStandard` / `dialogWide`; no wider pane |
| Board | Guide's reserved header readout and time ruler; Timeline on opaque plates; Sports preview and guide bugs on plates; Multiview 8 dp gutters | One readout per board; `board*` metrics |
| Readout | Home's hero copy and the Guide's header line are readouts; no shared Shelf component yet | One `FocusFacts` contract; measured band |
| Shelf spacing | `CardGap` 12, `ShelfGap` 10; the shelf stagger is retired | `Space.gutter`, `sectionGap`, `pageRise` |
| Settings | 280 dp index, 24 dp gap, 560 dp content; plain rows; no hub cards | Indexed page: `indexRail` + `indexContent` |

Only the Current column and the code references are verified. Target values are design decisions in
this document, not runtime measurements.

## Vocabulary

| Term | Meaning |
|---|---|
| **Floor** | The opaque stage colour every screen sits on. `ThemeSemantics.stage`. |
| **Art** | A photograph or poster that carries meaning: hero backdrop, poster, channel logo, game still. |
| **Plate** | An opaque card surface that holds a poster or a control. |
| **Pane** | Floating chrome: folder, dialog, sheet, stream picker, now-playing bar. Opaque, hairline edge, pane shadow. |
| **Readout** | The one information layer that names the focused thing and says what can be done with it. |
| **Shell** | The frame every screen shares: top bar, safe area, floor, focus memory. |

The material rule is simple: **art is the only thing allowed to be translucent, and only through a
scrim.** Everything that holds content is opaque.

## The shell

The shell is not a fifth archetype. It is the frame every archetype shares.

### Anatomy

| Part | Position | Size |
|---|---|---|
| Top bar | 27 dp from the screen top | 48 dp tall |
| Page start | below the bar | 79 dp from the screen top (`BarTop + BarHeight + Space.sm`) |
| Safe margin | left and right | 48 dp |
| Content gutter | page content | 16 dp (`ThemeSpec.Space.margin`) |
| Page bottom | last row | 16 dp above the safe bottom |

The bar holds section titles, clock, weather, profile and settings. It is part of the floor: no
panel fill, no blur, no shadow. A 1 dp hairline separates it from the page when the page scrolls
under it. A dropdown folder, a search field or a dialog that opens from the bar is a pane.

The bar keeps the existing behaviour: titles chain left and right; Up from page content lands on the
current title; Down returns to the last content node; Back from a page returns to the bar; the bar is
hidden for full-surface routes (player, YouTube full-screen, browser) and restored on exit. Its
contents stay contextual but restrained: clock and weather on Home and Live, the followed game on
Sports, nothing but the clock when a full-surface route leaves a bar on screen.

### Shell rules

1. One top bar per app, never per screen.
2. One page title. The section title lives in the bar; a Stage may carry the item title in its hero,
   but no screen draws a second masthead. Full-page routes that hide the bar carry their own title.
3. The bar never covers a focused control. Page content starts below `ShellTop`; only a deliberate
   full-bleed Stage may run under it, and its copy clears the bar.
4. The bar is matte. It may use a pane only when it opens a folder or a search field.
5. The bar never animates on scroll. It hides on a route change, not on a scroll threshold.

## The archetype contract

A screen is not a Stage because it has a big image, and not a Shelf because it scrolls sideways. It
is one because it implements the contract below. Every route declares its archetype in the route
matrix; a new screen that does not fit needs a spec change.

| Slot | Owner | Rule |
|---|---|---|
| Shell | `ShellChrome` | The screen never draws its own bar, clock, profile or safe margin. |
| Backdrop | Archetype | Stage: artwork, or the wallpaper fallback. Shelf/Board/Page: floor only. |
| Primary | Archetype | Stage: hero copy + rails. Shelf: rails. Board: lanes/cells. Page: rows. |
| Readout | Archetype | Stage: hero copy. Shelf: bottom band. Board: header scorebug. Page: none. |
| State | `PageStateViews` | Loading, empty, error and offline use the shared treatments. |
| Focus | Screen | One initial focus; identity restoration; no focus made of colour alone. |

A screen may not add a second readout, a second hero or a second navigation bar. A screen that needs
a new surface adds a pane, not a new archetype.

### Choosing an archetype

1. Does one item lead the screen? Use **Stage**.
2. Is the job browsing a set? Use **Shelf**.
3. Is the axis time, channels or scores? Use **Board**.
4. Is the job reading or configuring? Use **Page**.
5. Nothing fits? It is an exception; name it in the exceptions table.

## Stage

A Stage presents one lead and, usually, shelves beneath it. It is the only archetype allowed a
full-bleed photograph on a content screen.

**Anatomy, top to bottom:**

1. Full-bleed hero art, behind the bar and down to the shelf region.
2. A scrim from the art into the floor, so copy always reads.
3. Hero copy in a 520 dp column, left-aligned on the 48 dp safe margin.
4. Shelves below the hero, starting at 276 dp from the top; 300 dp when the page uses a `DeckLead`
   with its own buttons.
5. The page runs to the bottom edge; the last shelf bleeds.

**Hero contract:**

| Field | Type | Limit |
|---|---|---|
| Eyebrow, only for a real state (live, new, leaving) | `label`, tracked caps | 1 line |
| Title | `display` or `titleL`, display face | 2 lines |
| Facts | `meta`, joined with `·` | 1 line |
| Synopsis | `meta` | 2 lines |
| Buttons | primary + one secondary | 1 row |

The hero copy is the Stage's readout. A Stage does not also draw a bottom band. The table is visual
hierarchy only; the data contract below owns the `FocusFacts` field names.

**Rules:**

- One hero per screen. One focus region that moves between the hero and its rails.
- Artwork changes with the focused card; the copy lands with it.
- The hero's type is capped at 130% (`HeroTypeCeiling = 1.3f`) even when system text is 140%.
  This is the one named exception to the 80–140% rule: the hero stays at 130% so the shelves keep
  their rows, while body, readout and Page text scale to 140%.
- The hero backdrop is the only full-bleed photograph on a content screen. When a Stage has no
  artwork, the seasonal wallpaper is the fallback. No Shelf, Board or Page shows wallpaper.
- No autoplay video in the hero. A trailer is an explicit action, not an ambient behaviour.

**Examples:** Home (`HomeScreen` + `DeckStage`), Discover (`DiscoverScreen`), title detail
(`MetaDetailScreen`), catalog landing (`VodBrowse`), weather (custom canvas inside the Stage's art
region).

## Shelf

A Shelf browses a set with no hero. It exists so the viewer can move through a rail and read one
thing at a time.

**Anatomy, top to bottom:**

1. The shell's bar.
2. Optional screen controls: search field, scope line, filter row. One band, never a panel.
3. One or more shelves: heading row, rail, optional see-all.
4. One readout band, reserved at its measured height, anchored above the page bottom inset.

**Shelf heading:**

- One line, `title` size, display face, sentence case, left-aligned on the margin.
- A count on the right only when it is meaningful ("42 channels", "6 apps"). No decorative counts.
- An optional "See all" at the right; it is a focusable control, not a label.
- No tracked caps, no `01 / 02 / 03`, no `WORD — fragment`.

**Rail:**

- Card shapes: poster 124 × 186 dp, wide 210 × 118 dp, tile 150 × 86 dp. A shelf of three or fewer
  wide or tile cards may scale by 1.25; posters do not scale.
- Gutter 16 dp; 36 dp of loom room above and below a poster rail for the focus lift.
- The last visible card peeks past the right edge. The rail feathers at both edges rather than
  slicing the next card.
- Cards are art first. A card whose art cannot name itself (a channel without a logo, an app without
  a recognisable icon) may carry a persistent label; otherwise the readout names it.
- A focused card lifts, rings and brightens. It does not move its neighbours or change the row
  height.

**Readout band:**

- One per Shelf content screen, full width between the margins, separated by a 1 dp hairline. The
  Recents launcher is the one Shelf overlay without a band.
- The band is two rows: label, facts and state; then provenance, action and progress. The list
  reserves the measured height.
- It is always present, including before the first focus change, so the page never jumps. Before
  that first focus, the label slot carries the screen's scope and the other slots drop out.
- The shared readout section owns the fields and the height budget; this section owns the band
  structure and placement.

The card shapes and the 1.25 cap stay; spacing and entrance changes are in the current/target table.

**Examples:** Search, Library, YouTube, YouTube Music. Recents uses the Shelf rail as a launcher
overlay; it has no readout and is not a Page.

## Board

A Board compares time, channels or scores. Cards are the wrong unit; the primary unit is a lane, a
cell or a game tile. A Board is dense, tabular and quiet: the app as a broadcast instrument.

**Anatomy:**

1. The shell's bar.
2. A board header: 48 dp title band with the day, league or time range, plus any filter. The
   scorebug is a 32 dp second line when the header carries one (40 dp at 140% text).
3. The board: a fixed left rail of channels, teams or fixtures, and a scrolling field of time or
   events. The grid's 34 dp time header is part of the field, not the title band.
4. A scorebug readout, as the second line in the header. Never a floating strip.

A Board has five variants. They share the header and the readout, not the metrics. The current
column is verified in code; the target column is what this spec asks for.

| Variant | Used by | Current | Target |
|---|---|---|---|
| Timeline | Live (`LiveHorizon`) | Rail 304 dp; lane 56 dp; number 32 dp; logo 36 dp; channel plate 44 dp; schedule rows forward | Same metrics; `boardRail`, `boardLane`, `boardNumber`, `boardLogo`, `boardChannel` |
| Grid | Guide (`LiveGrid`) | Channel head 216 dp; row 76 dp; time header 34 dp; readout 32 dp (40 at 140%); time window 150 min; now-line 2 dp | Same metrics; `boardGridHead`, `boardGridRow`, `boardGridHeader`, `boardReadout` |
| Sports | Sports | Preview 270 × 152 dp in the header on a plate; game tiles 16:9; no channel rail | Same; preview plate |
| Scores | Scores | A `scoreFeature` plate for the live game (the sides' colours along its top edge and behind their marks, `Type.display` figures, the clock between them, league/ground/network along the foot), then `scoreRow` cells grouped by competition, each band wearing the league's badge, the group's count and a Live tag: state column, two stacked sides on colour-plated crests at `cardTitle`, one ruled `scoreColumn` at `Type.score`; one readout above the board | Same; `scoreFeature`, `scoreRow`, `scorePlate`, `scoreColumn` |
| Multiview | Multiview | 2, 3 or 4 tiles; 8 dp gutters; label chip; audio follows focus | Same; `boardMultiviewGutter` |

**Rules:**

- Up and Down move between channels, teams or rows; Left and Right move in time or between events.
  The axes keep those roles.
- No 2:3 posters in a Board. Channel marks, programme stills, team marks and game tiles are the only
  art.
- Scores use the mono face with tabular figures. Time and score never reflow.
- A Board's readout is the header's second line: label and facts left, state and action right. It
  may show score, time and channel in place of year and runtime. It never shows a synopsis.
- Spoiler protection is a product option, not a visual one: a Board may hide a score while the
  viewer is browsing, and reveal it on focus or on request.

**Multiview** is the Board exception: no single readout, a per-tile label and audio indicator, and
audio follows the focused tile. Its target is 2, 3 or 4 tiles with 8 dp gutters; the 3-tile mode is
kept.

**Examples:** `LiveHorizon`, `LiveGrid`, `SportsBoard`, `ScoresScreen`, `MultiViewScreen`.

## Page

A Page reads, chooses or configures. It is not a grid of media cards and not a rail.

**Variants:**

| Variant | Anatomy | Used by |
|---|---|---|
| Single page | One 720 dp column on the 48 dp margin | Settings detail pages, Login, About, dialogs |
| Indexed page | 280 dp index rail + 24 dp gap + 560 dp content column | Settings root and families with many subpages |

**Anatomy:**

- One column, maximum 720 dp for a single page; 560 dp beside a 280 dp index.
- Section heading: `label` or `title`, one line, with a hairline under it.
- Rows: 48 dp minimum height, label left, value or control right, 16 dp between sections.
- No media cards, no posters, no hero, no readout band.

**Rules:**

- A row is a control, not a card. It may have a leading glyph, a label, a value and a chevron.
- Destructive actions are separated by a section gap, never placed next to a save action.
- Dialogs are panes at `Layout.dialogCompact` (the Apps overlay), `Layout.dialogStandard` and
  `Layout.dialogWide`: opaque, hairline edge, pane shadow. A diagnostic wider than `dialogWide`
  becomes a Page, not a wider pane.
- Long text wraps at its column; it does not stretch across the screen.
- The hub cards are not a Page component.

**Examples:** Settings, Login, About, provider forms, dialogs and Apps overlays.

## Exceptions

An exception cannot use one of the four layouts without losing its job. It still inherits the floor,
the type, the focus ring, the readout rule where one applies, and the motion budget.

| Surface | Allowed deviation | Must inherit |
|---|---|---|
| Player | No shell bar; its own overlay deck and controls | Floor, type, focus ring, motion budget; no blur behind copy |
| Weather | Custom sky canvas as the Stage's art | Stage copy contract, header readout, tokens; no wallpaper |
| Screensaver | Photo reel, its own clock and weather, no navigation | Type roles, no chrome, no ambient motion beyond the reel |
| Browser | Third-party web content, shell hidden | A visible way out, focus ring, no Cartel chrome over the page |
| Multiview | Grid of feeds, no single readout | Board header, per-tile label and audio indicator, focus ring |
| Apps overlays | Compact `Layout.dialogCompact` pane over any archetype | Pane material, shared row and focus rules |

## The matte stage

The matte stage removes the blurred wallpaper and the translucent content panels. It lets artwork be
the only colour that is not the theme's accent.

### Material stack

| Layer | Token | Opacity | Use |
|---|---|---|---|
| Floor | `ThemeSemantics.stage` | 100% | Every screen's ground |
| Art | hero backdrop, poster, logo | 100% | Only where it carries meaning |
| Scrim | `stage` gradient over art | 0–100% | Copy over art, card foot over art |
| Plate | `surfaceRest` / `surfaceRaised` / `surfaceFocus` | 100% | Cards, tiles, controls |
| Pane | `surfaceModal` | 100% | Bar folders, dialogs, sheets, now playing |
| Veil | `stage` alpha | 70% | Modal scrims only, never content |

### Rules

1. **No blur behind content.** `ThemeAmbience` stops drawing a blurred wallpaper copy for content
   routes. The sharp photo remains only for the theme preview and a Stage with no art.
2. **No translucent content panels.** `panelSurface` is retired for Shelf, Board and Page content.
   They sit directly on the floor. Panes are the only raised surfaces.
3. **Opaque cards.** The seasonal `surface` colours are authored with alpha. Composite the palette
   surface over the floor so a plate is fully opaque.
4. **Artwork is the Stage's backdrop.** A Stage uses the focused artwork; when it has none, the
   seasonal wallpaper is the fallback. No Shelf, Board or Page shows wallpaper.
5. **One accent per screen.** The accent marks selection, live state and the primary action. It is
   not a wash, a glow or a gradient.
6. **One scrim per image.** A scrim exists to make copy legible over art. It is not decoration and
   never sits over the floor.
7. **Shadows are for focus and panes only.** A resting card has no shadow; a pane has the pane
   shadow; a focused card has the focus shadow.
8. **Hairlines, not boxes.** A plate has one 1 dp edge; a focused plate replaces it with the 3 dp
   ring. Never both.
9. **No texture overlay.** No grain, noise, scanline or mesh. The photograph is the texture.
10. **Seasonal colour is ambience, not chrome.** The theme supplies the accent and the fallback art.
    It does not tint the floor behind content or the cards on it.

### Allowed gradients

Only three, each with a job:

1. **Hero foot scrim:** transparent to stage, so copy reads over art.
2. **Card top light:** `surfaceLit` to `surfaceRest`, so a plate reads as lit from above.
3. **Card foot scrim:** transparent to stage over artwork, so a badge or title reads.

No colour-to-colour gradients. No gradient text. No gradient borders. No gradient button fills.

### Theme migration notes

These are targets for the implementation phase, not changes in this document:

- `ThemeAmbience`: remove `BlurredWallpaper` from `AmbienceStyle.STAGE`; the sharp photo path stays
  for the theme preview and a Stage with no art. Keep the neutral knockout and stage veils. The shell
  chooses ambience per route: Shelf, Board and Page get the floor only.
- `ThemeRoles.panel`: stop using it for content. Keep the token only while a legacy screen still
  references it; delete it when the last caller is gone.
- `ThemeRoles.surfaceRest` / `surfaceRaised` / `surfaceLit`: resolve to opaque colours by compositing
  the palette surface over the stage.
- `ThemeRoles.surfaceModal`: raise `MODAL_OPACITY` to 1.0 for panes; 0.96 belongs to no content
  surface.
- `Modifier.panelSurface`: remove callers from Shelf, Board and Page screens. A Page uses the floor.
- `ThemeSemantics.panel` direct callers: `SportsBoard` fills its preview pane with it and
  `SportsGuide` paints its bug slab with it. Both bypass `panelSurface`; replace them with an opaque
  plate, or the matte cut leaves glass on the Sports screens.
- `ShellChrome`: the bar drops its panel fill; it becomes floor plus a 1 dp rule, and `BarInset`
  moves from 36 dp to 48 dp.
- `Glass` / `panelOpacity` / `blur`: no longer used by content. Delete them once the last preview
  caller is gone; a theme thumbnail does not need a live blur.

## The focus readout

The readout answers one question: **what is this, and what happens if I press OK?** It is not a
tooltip, a toast or a card caption. It is a fixed part of the screen and never changes the layout
when focus moves.

### Anatomy

| Slot | Content | Type | Limit |
|---|---|---|---|
| Label | Title or channel name | `cardTitle`, display face, semibold | 1 line, ellipsis |
| Facts | Year · runtime · rating · genre | `meta`, body face | 1 line |
| Provenance | "On this TV", "TMDB", "YouTube", "Stremio" | `label`, broadcast face | 1 line |
| State | Live, replay, new, leaving, unavailable | `label`, accent or semantic | 1 chip or word |
| Action | "OK to play", "OK to open" | `label`, secondary ink | 1 line |
| Progress | Resume or live progress | 4 dp bar | 0–100% |

Facts are ordered year, runtime, rating, genre. A live item replaces year and runtime with the
current programme and its end time. A zero, a dash and an empty string are omitted; the line never
shows a placeholder.

Two inks only, plus one semantic: the label is `textEmphatic`; every other slot is `textSecondary`.
State is the one place a semantic colour is allowed (`win` for live, `danger` for unavailable), and
it is never the only signal: the word is always present.

### Placement by archetype

| Variant | Placement | Height |
|---|---|---|
| Stage | Hero copy | Hero column |
| Shelf | Band at the foot | Measured |
| Board | Second line in the header | 32–40 dp |
| Page | None | — |

**Stage.** The hero copy is the readout. Buttons are the action, so the action hint is omitted.

**Shelf.** A two-row band. Row one: label, facts and state. Row two: provenance, action and progress.
At 100% text the two rows are 24 + 18 + 4 + 16 = 62 dp, fitting the 64 dp band; at 140% the band
measures 88 dp. It is always reserved; before the first focus it shows the screen's scope ("42
channels", "Results from this TV and online"). The band is separated by a hairline, not a card.

**Board.** A 32 dp second line (40 dp at 140%) in the board header, never a floating strip.

**Page.** No readout. Apps overlays and dialogs are panes, not Pages with bands.

### Behaviour

1. The readout updates on focus change, immediately. A 150 ms crossfade is allowed; a slide is not.
2. The band is reserved at its measured height; the Shelf variant owns the height budget. Long
   labels ellipsis.
3. The readout is not focusable. It never traps focus or adds a stop to the D-pad path.
4. The readout never scrolls with a rail. It is anchored to the page, not to the card.
5. It is hidden only on immersive surfaces: player, browser, screensaver, multiview tiles.
6. Every field comes from live data. No sample titles, no generated summaries, no invented
   "matches your mood" reasons.
7. Screen readers announce the readout once per focus change, as one sentence. The visual crossfade
   does not re-announce.

### Accessibility

- Text meets 4.5:1 against its surface; large text and the focus ring meet 3:1 against neighbours.
  The matte floor and scrims are tested at both stage lightnesses (evening and daylight).
- The focus ring is 3 dp and is never replaced by colour alone. A selected control keeps its mark
  while focused.
- Text scale runs 80–140%; no layout may clip, overlap or hide a control at either end. Hero
  display copy is the named exception, capped at 130% by `HeroTypeCeiling`. The accessibility face
  (Atkinson Hyperlegible Next) keeps every role and size.
- Reduced motion removes springs, rises, the idle tour and the deck drift. State changes are
  instant or a 150 ms opacity crossfade.
- Every focusable control is at least 48 dp in its smallest dimension.
- The readout is announced once per focus change, not once per frame. Artwork that carries no
  information has no description; artwork that is the only label keeps one.

### Data contract

The UI layer passes one immutable record:

```kotlin
data class FocusFacts(
    val label: String,
    val facts: List<String>,      // year, runtime, rating, genre; joined with " · "
    val provenance: String?,      // "On this TV", "TMDB", "YouTube", "Stremio"
    val state: String?,           // "Live", "Replay", "New", "Leaving"
    val action: String?,          // "OK to play", "OK to open"
    val progress: Float?,         // 0..1, null when not resumable
    // Stage-only; null on Shelf and Board.
    val eyebrow: String? = null,
    val synopsis: String? = null,
    val primaryAction: String? = null,
    val secondaryAction: String? = null,
)
```

| Variant | Uses |
|---|---|
| Stage | `label` as title, `facts`, `eyebrow`, `synopsis`, `state`, `primaryAction`, `secondaryAction` |
| Shelf | `label`, `facts`, `provenance`, `state`, `action`, `progress` |
| Board | `label`, `facts`, `state`, `action`; score and time live in `facts` |
| Page | No record |

There is no second readout model. The target components are `StageHero(facts: FocusFacts)` for
Stage and `ScreenReadout(facts: FocusFacts, variant: ReadoutVariant)` for Shelf and Board, in
`ui/components/Readout.kt`. `ReadoutVariant` has two values, Shelf and Board. Both components
consume the same record; no screen formats fields. The composable that draws the readout owns
layout only and does not fetch, format or invent facts.

## The motion budget

Motion explains a change of state. It is not texture and not a brand asset.

### The moves

| Move | Trigger | Spec | Budget |
|---|---|---|---|
| Focus lift | D-pad focus | Spring, damping 0.8, stiffness 380; lift 1.03–1.08 by card type | Always |
| Focus ring | Focus change | 3 dp ring appears; 1 dp edge at rest | Always |
| Selection tint | Focus or select | 300 ms `easeStandard` colour change | Always |
| Page entrance | Shelf, Board or Page opens | 300 ms `easeEnter`, 12 dp rise + fade, once | One per screen |
| Hero arrival | Stage opens | 750 ms build, top-down, once; replaces the page entrance | One per Stage |
| Content swap | Focused item changes | 300 ms crossfade + 8 dp rise | One at a time |
| Scrim | Overlay opens or closes | 200 ms `easeStandard` | One at a time |
| Backdrop settle | Theme or route change | 300 ms fade/scale, once | Part of the entrance |
| Idle ambient | 6 s with no input | One loop, max 30 fps; stops on first key | Only when idle |

### Rules

1. **One entrance per screen.** The page builds once; a data refresh never replays it.
2. **One spring.** Focus uses `ThemeSpec.Motion.focusSpring`. No second spring, no bounce, no
   overshoot on layout.
3. **Durations are 150, 200 or 300 ms.** The only exceptions are the hero arrival (one 750 ms build)
   and the idle ambient loop.
4. **No ambient motion while reading.** After `IDLE_MS` (6 s) with no input, one ambient layer may
   run on Stage or ambient screens: the tour or the drift, never both. Shelf, Board and Page are
   still while the viewer is reading.
5. **No motion on data.** Rows do not reorder, cards do not slide in, and counts do not animate when
   a feed updates. New data takes the same slot.
6. **No looping effects behind content.** No shimmer except while loading. No glow pulse, gradient
   shift or scanline.
7. **No parallax on scroll.** The backdrop may settle on a route change; it does not follow the rail.
8. **Reduced motion.** When system animations are removed, springs, rises, tours and ambient loops
   are off. State changes are instant; opacity may crossfade at 150 ms.

### Concurrency

A route change has one content response: the page entrance (or Stage hero arrival) and its backdrop
settle are one beat. There is no separate title, rail or backdrop animation. A focus change may add
one focus spring and one content swap, never during the entrance. At idle exactly one ambient layer
runs: the tour or the drift, not both. An overlay adds one scrim and one pane. This is what "one
moving layer" means in practice.

### Retired moves

| Current move | Today | Target |
|---|---|---|
| Art push (`pushIn`) | 1600 ms zoom on a new picture | Retired; art crossfades at 300 ms |
| Shelf stagger | 36 dp rise, 0.15 stagger per shelf | Retired; one 12 dp page entrance |
| Hero rise | 18 dp over 750 ms | Kept as the one hero arrival |
| Idle tour | 6 s idle, 7 s rotation | Kept, Stage only, stops on input |

### Banned

- Autoplay trailers or previews.
- Animated counters, scores or clocks that roll without a value change.
- Parallax on card art.
- Motion on every shelf at once.
- More than one content or background beat at a time; one focus over a static stage is the only
  exception.
- Motion that repeats until the viewer leaves.

## Tokens

Use the existing `ThemeSpec` roles. These are the values this spec depends on.

### Non-goals

- No new palette, font family, icon set or illustration style.
- No new data source, player surface or navigation section.
- No change to the seasonal theme list. The matte stage changes where the theme is allowed, not
  which themes exist.
- No change to playback controls; the player keeps its overlay deck as an immersive exception.

### Type

| Role | Size | Face | Use |
|---|---|---|---|
| `display` | 36 sp | CTV Sans display | Hero title, page-level statements |
| `titleL` | 26 sp | CTV Sans display | Screen-level headings, hero alternative |
| `title` | 20 sp | CTV Sans display | Shelf headings |
| `cardTitle` | 18 sp | CTV Sans broadcast | Readout label, card labels |
| `body` | 20 sp | CTV Sans body | Body copy |
| `meta` | 16 sp | CTV Sans body | Facts, secondary copy |
| `label` | 14 sp | CTV Sans broadcast | Badges, provenance, action hints |
| `micro` | 14 sp | CTV Sans broadcast | Board metadata |

Numeric data (time, score, clock) uses `ThemeSpec.Font.mono` with tabular figures. Nothing is
smaller than 14 sp before the viewer's scale.

### Spacing and shape

| Token | Value | Use |
|---|---|---|
| `Safe.horizontal` | 48 dp | Page edge |
| `Space.margin` | 16 dp | Content gutter |
| `Space.gutter` | 16 dp | Between cards |
| `Space.sm` | 4 dp | Shell top, hairline-to-content |
| `Space.md` | 8 dp | In-card gaps |
| `Space.lg` | 12 dp | Header-to-content |
| `Space.xl` | 16 dp | Section inset |
| `Card.cornerSm` | 8 dp | Controls, chips, small tiles |
| `Card.corner` | 12 dp | Cards, posters |
| `Card.cornerLg` | 16 dp | Panes, dialogs, sheets |
| `Focus.ringWidth` | 3 dp | Focus ring |
| `Motion` | 150 / 200 / 300 ms | Every transition |

### Additions

Layout values belong in `ThemeSpec.Layout`; motion values belong in `ThemeSpec.Motion`:

| Name | Value | Use |
|---|---|---|
| `sectionGap` | 24 dp | Between a shelf and the next section |
| `shelfHead` | 40 dp | Shelf heading row |
| `readoutMin` | 64 dp | Shelf readout band at 100% text |
| `readoutMax` | 88 dp | Shelf readout band at 140% text |
| `pageRise` | 12 dp | Non-Stage page entrance |
| `heroRise` | 18 dp | Stage hero arrival |
| `heroArrival` | 750 ms | Stage only; replaces page entrance |
| `idleAfter` | 6 s | Ambient motion may start |
| `pageWidth` | 720 dp | Maximum single Page column |
| `indexRail` | 280 dp | Indexed Page rail |
| `indexContent` | 560 dp | Indexed Page content column |
| `heroWidth` | 520 dp | Stage hero copy column |
| `rowsTop` | 276 dp | First shelf under a card-led Stage |
| `leadRowsTop` | 300 dp | First shelf under a `DeckLead` |
| `boardRail` | 304 dp | Timeline Board channel rail |
| `boardLane` | 56 dp | Timeline Board channel lane |
| `boardFocus` | 540 dp | Timeline focused channel, full |
| `boardFocusCompact` | 260 dp | Timeline focused channel, compact |
| `boardSlab` | 88 dp | Timeline programme slab |
| `boardNumber` | 32 dp | Timeline channel number |
| `boardLogo` | 36 dp | Timeline channel logo |
| `boardGridHead` | 216 dp | Grid Board channel head |
| `boardGridRow` | 76 dp | Grid Board row |
| `boardGridHeader` | 34 dp | Grid Board time header |
| `boardHeader` | 48 dp | Board title band |
| `boardReadout` | 32 dp | Board scorebug line at 100% text |
| `boardReadoutLarge` | 40 dp | Board scorebug line at 140% text |
| `scoreFeature` | 184 dp | The live game's plate at the top of the Scores board |
| `scoreFeatureMark` / `scoreFeatureCrest` | 56 / 44 dp | The feature's crest plate and mark |
| `scoreRow` | 88 dp | Scores row: two 44 dp sides |
| `scorePlate` / `scorePlateCrest` | 40 / 30 dp | A scorecell's crest plate, in the side's own colour |
| `scoreColumn` | 64 dp | Scores score column, ruled off from the names |
| `boardMultiviewGutter` | 8 dp | Multiview target gutter |
| `dialogStandard` | 480 dp | Standard pane |
| `dialogWide` | 680 dp | Wide pane |

### Constant ownership

Today these values live in screen files. The target is one owner in `ThemeSpec.Layout`; the old
constants are deleted when the last caller moves.

| Today | Owner | Target |
|---|---|---|
| `RowsTop` | `DeckStage.kt` | `Layout.rowsTop` |
| `DeckLeadRowsTop` | `DeckStage.kt` | `Layout.leadRowsTop` |
| `HeroWidth` | `DeckStage.kt` | `Layout.heroWidth` |
| `ShelfGap` | `DeckStage.kt` | `Layout.sectionGap` |
| `CardGap` | `DeckStage.kt` | `Space.gutter` |
| `HeroRise` | `DeckStage.kt` | `Motion.heroRise` (Stage only) |
| `ShelfRise` | `DeckStage.kt` | Retired; `Motion.pageRise` |
| `ARRIVE_MS` | `DeckLife.kt` | `Motion.heroArrival` (Stage only) |
| `PUSH_MS` | `DeckLife.kt` | Retired |
| `IDLE_MS`, `ROTATE_MS` | `DeckLife.kt` | `Motion.idleAfter` |
| `BarTop`, `BarHeight` | `ShellChrome.kt` | `Layout.barTop`, `Layout.barHeight` |
| `BarInset` | `ShellChrome.kt` | `Safe.horizontal` |
| `HEAD_WIDTH`, `ROW_HEIGHT`, `HEADER_HEIGHT` | `LiveGrid.kt` | `Layout.boardGrid*` |
| `RAIL_WIDTH`, `LANE_HEIGHT`, `CARD_HEIGHT` | `LiveHorizon.kt` | `Layout.boardRail`, `Layout.boardLane` |
| `HERO_WIDTH`, `COMPACT_HERO` | `LiveHorizon.kt` | `Layout.boardFocus`, `Layout.boardFocusCompact` |
| `TvDialog` max width | `TvDialog.kt` | `Layout.dialogStandard`, `Layout.dialogWide` |
| `dialogCompact` | `ThemeSpec.kt` | Keep for compact panes |
| `SettingsCodePage` width | `SettingsCodePage.kt` | Page; no wide pane |
| Settings rail and hub cards | `SettingsScreen.kt` | `Layout.indexRail`, plain rows |

## Route matrix

Every route declares one archetype, or a named exception. The "today" column names the component
that owns the screen now; the phase is the migration phase that moves it.

| Route | Screen | Archetype | Today | Readout | Phase |
|---|---|---|---|---|---|
| `Home` | Home | Stage | `HomeScreen` + `DeckStage` | Hero copy | 1 |
| `Search` | Search | Shelf | `SearchScreen` | Bottom band | 3 |
| `LiveTv` | Live TV | Launcher (no screen) | `LiveTvLaunch` tunes the last channel; only a provider-less launch draws the Guide | None | 2 |
| `Guide` | Guide | Board | `LiveGrid` | Header scorebug | 2 |
| `Scores` | Sports | Board | `SportsBoard` / `ScoresScreen` | Header scorebug | 2 |
| `ProviderVod` | Provider VOD | Stage | `VodBrowse` | Hero copy | 3 |
| `Movies` | Movies | Stage | `VodBrowse` | Hero copy | 3 |
| `SeriesBrowse` | TV shows | Stage | `VodBrowse` | Hero copy | 3 |
| `Discover` | Discover | Stage | `DiscoverScreen` | Hero copy | 3 |
| `Library` | Library | Shelf | `LibraryScreen` | Bottom band | 3 |
| `YouTube` | YouTube | Shelf | `YouTubeScreen` | Bottom band | 3 |
| `YouTubeMusic` | YouTube Music | Shelf | `YouTubeMusicScreen` | Bottom band | 3 |
| `Recents` | Recents | Shelf overlay | `RecentsOverlay` | None | 4 |
| `Settings` | Settings | Page (indexed) | `SettingsScreen` | None | 4 |
| `Login` | Provider login | Page | `LoginScreen` | None | 4 |
| `Meta` | Title detail (add-on or TMDB) | Stage | `MetaDetailScreen` | Hero copy | 3 |
| `Movie` | Title detail (provider film) | Stage | `DetailScreens` | Hero copy | 3 |
| `Series` | Title detail (provider series) | Stage | `DetailScreens` | Hero copy | 3 |
| `Weather` | Weather | Stage exception | `WeatherScreen` | Header readout | 5 |
| `Browser` | Browser | Immersive exception | `BrowserScreen` | None | 5 |
| `Player` | Player | Immersive exception | `PlayerScreen` | Overlay deck | 5 |
| — | Screensaver | Ambient exception | `CartelScreensaver` | Clock and weather | 5 |
| — | Multiview | Board | `MultiViewScreen` | Per-tile label | 2 |

## Migration

Each phase ships visual QA evidence: one screenshot per screen in its main states on the 960 × 540
dp canvas, plus one at 140% text. A phase is not done until every screen in it passes the checklist.

### Phase 1: shell, matte cut and Home

- Matte floor and bar in the shell.
- Shell-wide matte cut: remove blurred wallpaper from content routes, retire `panelSurface` for
  content, composite card surfaces, raise `surfaceModal` to 1.0 and move `BarInset` to 48 dp. The two
  direct `ThemeSemantics.panel` caller in `SportsBoard` is Phase 2.
- Home Stage: hero copy contract, shelf heading, readout as hero.
- Motion budget on the shell and Home: one entrance, no ambient while input, no motion on data.
- Because the cut covers every `panelSurface` caller, Search and Settings are the controls that
  confirm no content screen still depends on glass; their layout migrations stay in phases 3 and 4.
- Acceptance: Home, Search (as a control), Settings (as a control) show no blurred wallpaper behind
  content and no translucent panels.

**Landed 2026-12-01.** `ShellChrome` draws the bar as floor plus a 1 dp hairline, with `BarInset` on
`Safe.horizontal`; `panelSurface` has no callers and is deleted. `ThemeAmbience` no longer draws a
blurred copy, the plate roles composite over the floor, and `surfaceModal` is opaque. `ScreenFrame`
reads `Route.showsWallpaper`: Shelf, Board and Page draw the floor, a Stage keeps the sharp
wallpaper as its art fallback, and Home and Weather draw no wallpaper. Home's hero has the meta
facts line and the display-face shelf heading; the shelf stagger and the 1.6 s art push are retired,
and the banner only turns while the screen is idle. Search and Settings are the controls: both sit on
the floor with no translucent panel. At 140%, a deck whose caption band cannot stand above the screen
foot drops captions for the page instead of clipping them: a poster, channel or app card names
itself, and the hero names the focused one, so the band can go without losing a title. Captures live in `build/design-qa/2026-12-01-phase1/`, including Home, Search and
Settings at 140% text. The two direct `ThemeSemantics.panel` callers were retired in Phase 2.

### Phase 2: Board

- Live, Guide, Sports, Scores, Multiview.
- Replace the direct `ThemeSemantics.panel` caller in `SportsBoard` with a plate.
- Header readout, variant metrics, time axis, no poster rails.
- Acceptance: one readout per board where the variant defines one (Multiview uses per-tile labels),
  no focus reflow, timeline and grid metrics correct.

**Landed 2026-12-01.** `ThemeSemantics.panel` and `Glass` are gone: the Sports preview and the
sports-guide bug are opaque plates over the floor. Board metrics live once in `ThemeSpec.Layout`:
Timeline rail 304, lane 56, number 32, logo 36, channel plate 44; Grid head 168, row 76, time header
34; the readout 32 (40 at 140% text); the Sports preview 270 × 152; the Multiview gutter 8. The Guide
has one reserved readout above the ruler — label, facts, state and action from the focused channel or
programme — with hour rules, a continuous now-line and an opening position just behind now; the
Timeline is an opaque plate board, and the Multiview tiles are 8 dp apart. Scores is the dense board: grouped rows under one readout, every figure in a `scoreColumn` of its
own, so a column of scores never reflows. Captures in
`build/design-qa/2026-12-01-phase2/` show Scores and the Guide's channel rail; the Guide grid itself
had no EPG data from the connected provider, so that grid was not captured.

### Phase 3: Shelf and Stage

- Shelf: Search, Library, YouTube, YouTube Music.
- Stage: Discover, Provider VOD, Movies, TV shows, title details.
- Bottom readout band, heading row, see-all, card contract, hero copy contract.
- Acceptance: focus never changes row height; readout is populated from live data where one exists.

### Phase 4: Page

- Settings, Login, About, dialogs, overlays, Recents.
- Indexed page for Settings root; single page for detail pages; 320/480/680 panes for dialogs.
- Retire the 300 dp Settings rail, 228 dp hub cards and 760 dp code dialog.
- Acceptance: every dialog is a pane, no media cards in a Page, destructive actions separated.

**Landed 2026-12-01.** Settings opens straight on its indexed page: `Layout.indexRail` 280 dp, a
`sectionGap` 24 dp gap and `Layout.indexContent` 560 dp, with plain `CatRow`s and no 228 dp chooser
cards. The TV's own settings app is now a row in the System group; the chooser and its 300 dp rail are
deleted. `TvDialog` takes `Layout.dialogStandard` 480 for confirmations and notices and `Layout.dialogWide`
680 for menus and inputs; the Apps overlay keeps `dialogCompact` 320; the
configuration-code surface is a `Layout.pageWidth` 720 Page on the floor, not a 760 pane, with its own
file and title and the shell bar held down. The YouTube blocked-word and blocked-channel editors are a
`TvDialogs.input` pane at `dialogWide` 680, not a Page nested in a platform dialog. Login keeps its 492 dp
form, a full-width form rather than a Page column. Recents stays the Shelf overlay with no readout, and
confirmations keep their destructive action apart from Cancel. Captures in `build/design-qa/2026-12-01-phase4/` cover the index and a detail page at
100% and 140%, the configuration Code Page, and a 480 dp destructive confirmation. The focused Export
action opened the Code Page from Advanced → Backup & restore → Configuration. The Code Page captures
predate the final 48 dp start-inset correction; the corrected inset and its scrolling frame are
compile-verified only.

### Phase 5: exceptions

- Player overlay, Weather, Screensaver, Browser.
- They keep their custom canvases; they inherit the floor, the type and the motion budget.
- Acceptance: no blur behind text, no ambient motion during input, one readout per surface where a
  readout exists.

**Landed 2026-12-01.** No content blur remains anywhere: the only `blurRadius` values are text shadows
on media and player copy, not a backdrop filter. Browser holds the shell bar down with `HideBarWhile`
and keeps its own Back; the player runs in its own host; the screensaver draws no chrome; Weather's
`NowReadout` is its header readout and its sky canvas is the Stage art. Each keeps its own entrance and
stops ambient motion on the first key, so the exception surfaces inherit the motion budget without a
second chrome. Captures in `build/design-qa/2026-12-01-phase5/` show the Browser, Weather's loading
state and Recents' empty state; Weather's populated forecast was not captured before the session ended.

### Phase 6: consolidation

- One owner for every measure the Page and shell phases introduced.
- Retire the chooser, the 760 pane and every screen-local copy of a page, rail, bar or dialog width.
- Acceptance: no screen declares a width that `ThemeSpec.Layout` already owns, and no retired
  component survives as dead code.

**Landed 2026-12-01.** `ThemeSpec.Layout` now owns `pageWidth` 720, `indexRail` 280, `indexContent`
560, `sectionGap` 24, `dialogStandard` 480, `dialogWide` 680, `barTop` 27, `barHeight` 48,
`heroWidth` 520, `rowsTop` 276 and `leadRowsTop` 300. `ShellChrome` reads the bar measures, `DeckStage`
the hero and shelves start, and `TvDialog` its pane widths. The 300 dp Settings rail, `HubCard` 228,
`SettingsHub`, the 760 dp code column and the `BarTop`/`BarInset`/`BarHeight`/`RowsTop`/`HeroWidth`
locals are deleted. Phase 3's `ShelfGap`/`CardGap` remain until the Shelf itself moves.

### Phase 7: verification

- Every route in the matrix gets a 960 × 540 dp capture at 100% and 140% text.
- Run the review checklist; date the handover and say which surfaces were seen on the SHIELD.
- Acceptance: no screen clips at 140%, every action is reachable, and the captures it claims exist.

**Verified 2026-12-01 in part.** The Page, exception and consolidation work compiled and ran on the
SHIELD at 1920 × 1080 (density 320): the Settings index and Provider detail at 100% and 140%, the
configuration Code Page at both, the Scores board, the Guide's channel rail and the Browser/Recents
surfaces were seen. The Guide grid, a live Timeline and Weather's populated forecast were not seen; the
first two needed guide data the provider did not have, and the last was still loading. Captures live in
`build/design-qa/2026-12-01-phase4/`, `2026-12-01-phase5/` and `2026-12-01-phase2/`; the handover's
Phase 4–7 section carries the same list and residual. Phase 7's acceptance stays open until the full
route matrix is captured at both text scales, every dialog variant is exercised, and the Code Page's
final inset is recaptured.

## Review checklist

A screen is finished when all of these are true:

- [ ] It declares one archetype (or a named exception) and uses only that archetype's units.
- [ ] Passes the matte stage rules.
- [ ] One accent; no colour literals outside `ui/theme/`.
- [ ] One readout where the archetype defines one; it names the focused item from live data.
- [ ] Focus never changes layout; the readout band is reserved at its measured height.
- [ ] One entrance per screen; no ambient motion while input is active.
- [ ] Focus ring is visible at 10 feet and meets 3:1 against its neighbours.
- [ ] Text holds at 80–140% scale and with the accessibility face.
- [ ] Loading, empty, error and offline states exist and use the shared components.
- [ ] D-pad path is complete: every action is reachable; Back closes the topmost surface.
- [ ] Screenshot on the 960 × 540 dp canvas in the standard picture mode.
- [ ] Screenshot at 140% text with the accessibility face.

## References

### Code

- `app/src/main/java/com/carteltv/tv/ui/theme/ThemeSpec.kt` — type, radii, spacing, focus, motion.
- `app/src/main/java/com/carteltv/tv/ui/theme/ThemeSemantics.kt` — stage, surfaces, inks, accent.
- `app/src/main/java/com/carteltv/tv/ui/theme/ThemeAmbience.kt` — wallpaper, blur, veils.
- `app/src/main/java/com/carteltv/tv/ui/components/DeckStage.kt` — the Stage and its shelves.
- `app/src/main/java/com/carteltv/tv/ui/components/Page.kt` — the Page's 720 dp reading column.
- `app/src/main/java/com/carteltv/tv/ui/components/DeckLife.kt` — arrival, landing, tint, idle.
- `app/src/main/java/com/carteltv/tv/ui/nav/ShellChrome.kt` — the shell and top bar.
- `app/src/main/java/com/carteltv/tv/ui/live/LiveHorizon.kt` — the Timeline Board.
- `app/src/main/java/com/carteltv/tv/ui/live/LiveGrid.kt` — the Grid Board.
- `app/src/main/java/com/carteltv/tv/ui/components/BoardReadout.kt` — the one Board scorebug line.
- `app/src/main/java/com/carteltv/tv/ui/sports/SportsBoard.kt` — the Sports Board.
- `app/src/main/java/com/carteltv/tv/ui/sports/ScoresScreen.kt` — the current Scores screen.
- `app/src/main/java/com/carteltv/tv/ui/multiview/MultiViewScreen.kt` — the Multiview Board.
- `app/src/main/java/com/carteltv/tv/ui/settings/SettingsScreen.kt` — the current Page and its rail.
- `app/src/main/java/com/carteltv/tv/ui/settings/SettingsCodePage.kt` — the full-surface configuration code Page.
- `app/src/main/java/com/carteltv/tv/ui/nav/AppOverlays.kt` — the 320 dp Apps overlay.
- `app/src/main/java/com/carteltv/tv/nav/Nav.kt` — the full route list.
- `app/src/main/java/com/carteltv/tv/nav/SectionNav.kt` — the section registry.

### Research

| Source | Link |
|---|---|
| Smashing Magazine, designing for TV, 2025 | <https://www.smashingmagazine.com/2025/09/designing-tv-principles-patterns-practical-guidance> |
| Android Developers, design for TV, 2023 | <https://developer.android.com/design/ui/tv/guides/foundations/design-for-tv> |
| Apple HIG, search fields, 2026 | <https://developer.apple.com/design/human-interface-guidelines/search-fields> |
| Amazon, Fire TV 2026 redesign | <https://www.aboutamazon.com/news/devices/new-fire-tv-upgrades-features-2026> |
| Amazon, universal search and browse | <https://developer.amazon.com/docs/catalog/getting-started-universal-search-and-browse.html> |
| The Media Leader, Liberty Global on less UI | <https://uk.themedialeader.com/when-it-comes-to-the-tv-user-interface-less-could-be-more/> |
| The Media Leader, Allente experience modes | <https://uk.themedialeader.com/ux-modes-mean-allente-can-serve-linear-first-and-vod-first-viewers-without-compromises/> |
| Fantasy, Fubo streaming experience | <https://fantasy.co/work/fubo> |
| Hugo Naili, smart TV search | <https://hugonaili.com/projects/smart-tv-search-lightningjs> |
| Baymard, search bar UI | <https://baymard.com/blog/search-bar-ui> |
| Creative Boom, 2026 design trends | <https://www.creativeboom.com/insight/10-trends-creatives-are-so-over-in-2026/> |
