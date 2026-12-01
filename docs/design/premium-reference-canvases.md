# Premium canvases: interfaces worth copying

*Status: reference · Owner: repo maintainer · Last verified: 2026-12-01*

The visual companion to `docs/premium-free-techniques.md`. That page answers *what can run*; this one answers
*what should it look like* — real shipped TV interfaces and editorial canvases, described in dp so a screen can
be laid out from them. No API notes, no Compose advice.

## How to read a reference

Three tests decide whether a reference is usable here. A look that fails one is a picture, not a plan.

1. **It survives 10 feet.** If the hierarchy depends on 14 px detail or a hover state, it does not transfer.
2. **It survives the D-pad.** If it needs a pointer, a scroll wheel or hover to reveal the point, it does not.
3. **It survives the licence.** A layout can be studied from any screenshot. Code, CSS and artwork cannot be
   copied unless the licence allows it; that is noted per reference.

## The canvases this app already owns

Everything below is measured on the 960 × 540 dp canvas (`ThemeSpec.Safe`, `ThemeSpec.Layout`), not on a 1080p
pixel grid. The four archetypes in `docs/design/screen-grammar.md` are the vocabulary; this page only proposes
compositions inside them.

| Canvas | Geometry | Used by | What it is for |
|---|---|---|---|
| Stage | art bleeds; copy column 520; shelves start 320 (300 with `DeckLead`) | Home, Discover, detail | one lead, then rails |
| Shelf | poster 124 × 186, wide 210 × 118, tile 150 × 86; gutter 16; readout band 62 / 88 | Search, Library, YouTube | browse a set |
| Board | rail 304, lane 56, grid head 216, row 76, readout 32 / 40 | Guide, Scores, Multiview | compare time, channels, scores |
| Page | 720 column; 280 index + 24 gap + 560 content | Settings, Login, dialogs | read or configure |

There is no fifth canvas. A reference that needs one is either a Stage with different proportions or a
composition that does not belong on this product.

## References, one at a time

### Netflix, 2025 TV home — the focus block

The redesign moved navigation from a left rail to a top bar and made the *focused* item enormous: at most four
items are legible at once, the focused card grows into a block with its synopsis, runtime, rating and short
call-outs ("Emmy Nominee", "Highly Rewatched") printed **on the card itself**, and the first item on a page
nearly fills it.

**Steal:** the call-out. CartelTV already computes exactly this information for the readout band, but keeps it
out of the rail. Netflix's move is to let one focused card carry a short state pill — CartelTV's `state` field
("New", "Leaving") is already the same idea. It is one pill on the focused card, not a second readout.

**Geometry to copy:** idle wide card 210 × 118; focused card grows to roughly 1.6× — 336 × 189 — which means the
rail must *reserve* 189 dp of height at all times. That reservation is the cost of the look: on a 540 dp canvas
it buys one less shelf. Do not adopt the block without adopting the reservation, or the row will reflow on every
focus move — the exact defect the screen grammar forbids.

**Do not copy:** autoplay previews, and the four-up density. Four items is a billboard, not a library; this app's
Home carries watch-next, sport, weather and holidays in the same screen, and cannot spend its width on four
posters.

### Disney+, 2025 home — the full-bleed carousel and badges

A rotating hero carousel with full-bleed video, "characters and stories front and centre", cinematic
poster-style artwork in the rows, and a badge vocabulary on cards: "Season Finale", "New Series", "New Movie".

**Steal:** the badge vocabulary, translated to the one shape this app allows. `ThemeSpec.Card.tagShape` — a
square with the far corner cut — is a broadcast lower-third, which is a better TV badge than Disney+'s pill.
Three words maximum, `Type.label`, tracked caps only where the grammar already permits it (the stage eyebrow).

**Geometry:** hero art bleeds to all four edges and under the bar; copy column stays at 520 dp on the 48 dp
margin; the scrim is a single vertical gradient from art to stage, ending exactly at the shelf region — never a
colour-to-colour wash.

**Do not copy:** video in the carousel. Beyond the policy ban, a moving hero under a D-pad ring is a legibility
problem at ten feet: the ring has to compete with motion.

### Apple TV / tvOS 26 — the poster-forward stage

The Apple TV app moved to "cinematic poster art" and keeps the focus on what is playing. tvOS 26 introduced
Liquid Glass for navigation and controls, with a specular, refracting surface.

**Steal:** the poster, not the still, as the primary home card. This app's Stage leads with a 16:9 backdrop,
which is a *film* convention; a 2:3 poster is a *cinema* convention, and it is the one that reads as "a curated
collection" rather than "a channel guide". What transfers is the *card shape*: the lead is 2:3, not 16:9. The
specific plate this document proposes — 124 × 186 at 2×, so 248 × 372 — is sized in §3 as one of this app's own
compositions, not lifted from Apple's layout.

**Geometry worth comparing:** Apple insets its TV layouts 80 pt from the sides and 60 pt top and bottom on a
1920 × 1080 point space. Halved onto this app's 960 × 540 canvas that is **40 dp / 30 dp** — 8 dp *tighter*
horizontally than the 48 dp here and 3 dp looser vertically than 27 dp. Their chrome floats over content as
glass, so it can afford to sit closer to the edge; a matte bar cannot. The vertical 30 dp is the interesting
number: this app's 27 dp bottom inset is the tighter of the two, and the readout band sits on it.

**Do not copy:** Liquid Glass. It needs API 31+ at the earliest, and this app retired translucency deliberately.

### HBO Max — in-line hero

A "new hero unit with in-line video": full-bleed artwork that plays a few seconds of the title's own footage,
not a trailer. The source is from 2021 and the service has been redesigned since; the composition point is what
survives the redesign, not the chrome around it.

**Steal:** the *composition* — full-bleed art, copy anchored bottom-left inside the safe area, nothing else on
the screen. It is the quietest hero of the four and the closest to this app's Stage.

**Do not copy:** the movement. `screen-grammar.md` bans autoplaying trailers and previews, and an in-line video
hero on a 2019 SHIELD is a decoder session spent on chrome.

### Plex, Modern layout — context on focus

The row card reveals genres, parental rating and a short synopsis *while focused*, so the viewer decides without
opening a page.

**Steal:** the decision content itself — genre and parental rating belong in the readout's facts line, and this
app already orders it year · runtime · rating · genre. What Plex adds that is worth taking is the **parental
rating** as a first-class fact rather than a badge buried on a detail page.

**Do not copy:** revealing it *inside the row*. This app's fixed readout band is better: it cannot reflow, and it
reserves its height so the page never jumps. Plex's inline reveal is exactly the layout shift the grammar bans.

### ijelly and Jellyfin TV themes — the horizon detail page

The strongest single composition in the open-source TV world is the Jellyfin detail page: a widescreen backdrop
banner, the poster overlapping the theme's "horizon" seam where banner meets floor, a focus-safe action bar
beside the poster, then title and synopsis below.

**Steal:** the whole page. It is a better use of a title page than a text block under a full-bleed still,
because the poster stays on screen the entire time and the actions sit at the same eye line as the artwork.

**Geometry, on this canvas:**

| Layer | Value |
|---|---|
| Backdrop | 960 × 320 — a 3:1 crop of the 16:9 source (960 × 540), top-aligned — bled from the top edge and under the bar |
| Horizon seam | y = 320, one 1 dp hairline in `ThemeSemantics.hairline` |
| Poster | 124 × 186 at 2× — 248 × 372 — at x = 48, y = 320 − 186 = 134 (half-overlapping the seam) |
| Action bar | x = 312 (poster right + 16), y = 286, one primary and one secondary control, 48 dp tall |
| Title | below the seam, at y = 336, `Type.display` |
| Facts and synopsis | 520 dp measure at y = 384, `Type.meta` |

**Licence:** `jellyfin-tv` is MIT and can be studied freely; the `ijelly` theme's licence is not stated in its
readme, and Arctic Fuse is CC BY-NC-SA — neither can be copied into a GPL-3.0 build. Layout ideas are not
copyrightable; CSS, XML and artwork are.

**Do not copy:** the glass header and the parallax tilt. Both are tvOS mimicry, both are gated here.

### Arctic Fuse 3 — hubs, not a single wall

The other open-source lesson is structural rather than visual: a *hub* per interest (custom hubs, Discover, Next
Aired, Live TV), each a page of widgets, with the hub switcher at the top.

**Steal:** the idea that the dock is a hub switcher, and that a section's landing page is a set of *widgets*
rather than a fixed rail order. This app's Home already is a widget page; the lesson is that Live, Movies and
Sports could each land on one too, instead of landing on a bare rail.

**Licence:** CC BY-NC-SA 4.0 — read the XML to learn the composition, do not port it.

### The broadcast bug — sports and the guide

Scorebug practice is older and harder than streaming UI, and it is where the app's Board already comes from:
decide what the viewer reads first (score, clock, state), protect it, and let everything else be quiet. One hero
per board, two faces maximum, vary size and weight rather than family, fixed margins.

**Steal:** the discipline, not a graphic. The readout's first three slots are score, state and time; the league
badge, the venue and the broadcast channel all sit behind them at `Type.micro` in secondary ink.

**Geometry:** crest 40, score column 64, row 88, readout 32 (40 at 140 %), numerals in `ThemeSpec.Font.mono`
with tabular figures so a column of scores never reflows.

## What each one looks like, in one line

The wireframes fix geometry; these fix art direction. Each line describes the actual image, not its layout, so a
photographer or a poster pipeline can be aimed at it.

| Reference | The image |
|---|---|
| Netflix 2025 | Near-black field; one card blown up past a third of the screen, its still underexposed at the edges, white title in the shadow, one small pill beneath it. The rest of the row sits dim behind it. |
| Disney+ 2025 | A full-bleed still with the character centred and a soft vignette; the title large in brand type low-left; a strip of small square brand tiles underneath. |
| Apple TV / tvOS 26 | Poster art at full height on a deep grey field; controls are small glass lozenges with one specular edge; the focused card lifts on a soft shadow. |
| HBO Max | One still cropped tight on a face, copy confined to the lower-left third, no chrome visible anywhere. |
| Plex Modern | A poster grid on near-black; the focused tile is the only bright object and carries two small lines of text at its foot. |
| Jellyfin horizon | A wide still across the top, a hard horizontal seam, the poster hanging over it, actions at the poster's right, body copy on flat black beneath. |
| Arctic Fuse 3 | A dark column of widgets, one large featured pane top-right, small-caps section labels, the accent used only on the selected row. |
| Broadcast bug | A flat lower-third band; tabular score figures at the right, the state as a small-caps word, everything else at half that size. |

## What "luxe" actually is

The editorial references agree on six rules, and none of them is a texture:

1. **Restraint is the signal.** One or two type families, a tiny palette, no decoration. Luxury editorial
   describes this as "quiet confidence, not novelty".
2. **Three sizes per composition, at most.** A brand guide's rule, and a harder constraint on TV than on paper
   because the screen is already large.
3. **Wide margins and generous leading.** Where cheap layouts cram, expensive ones let the page breathe. On this
   canvas that means the 48 dp margin is a floor, not a target.
4. **A measure of 45–75 characters.** At TV scale that lands nearer 40–55, which is why the Page column is
   720 dp and not full width.
5. **Every image earns its place.** Photography is narrative infrastructure, not filler. This app is already
   bound to catalogue artwork and `docs/photo-credits.md`; the rule is to let one image carry a screen.
6. **Break the grid once, on purpose.** One element per screen may leave the grid — the hero art, the poster
   over the seam. Two and it reads as an accident.

## Six compositions to build

Each is a Stage or Page variant on the 960 × 540 canvas, and each uses **exactly three type roles** — the rule in
§What "luxe" actually is, applied rather than quoted. Every measure below is derived from the usable width,
864 dp (960 − 2 × 48), or the usable height, 434 dp (540 − 79 bar − 27 foot). The wireframes are box positions,
not screenshots: they exist so a layout can be checked against the document.

### 1. The four-up focus block

Netflix's read at this app's card sizes: idle wide card 210 × 118, focused 336 × 189 (1.6×, still 16:9).

```text
x = 48           384  400      610 626      836 852
    +--------------+ +----------+ +----------+ +--
    |   focused    | |   idle   | |   idle   | | p
    |   336 x 189  | | 210 x 118| |          | | e
    +--------------+ +----------+ +----------+ +--
```

| Slot | Value |
|---|---|
| Focused card | 336 × 189 at x = 48 |
| Idle cards | 210 × 118, 16 dp gutter: 400, 626, then 852 (a 60 dp peek past the safe edge) |
| Rail reservation | 189 + 36 dp looms = 225 dp, fixed |
| Type | `cardTitle` on the plate, `label` for the state pill, `meta` for the facts |

**Cost, honestly:** 225 dp does not fit under Home's 320 dp Stage hero. 540 − 320 − 62 readout leaves 158 dp,
less than one rail. Adopt it on a Shelf screen (no hero), or drop the hero to 220 dp and accept a smaller lead.
That trade is the whole decision; there is no version where the block is free.

### 2. The horizon detail page

The composition is the table in the ijelly section above; this is its build entry. Replaces the current
still-plus-text title page, and the poster stays on screen for the whole page instead of scrolling away.

```text
 y = 0    +------------------------------------------+
          |            960 x 320 backdrop            |
 y = 320  +------------------------------------------+  <- 1 dp seam
 y = 134     +--------+
             | 248x372|   [Play] [More]   <- y = 286, x = 312
 y = 336     | poster |   Title (display)
             +--------+   Facts, synopsis (meta)
```

| Slot | Value |
|---|---|
| Backdrop, seam, poster | the table in the ijelly section above |
| Actions | x = 312, y = 286, 48 dp tall |
| Type | `display` title, `meta` facts and synopsis, `label` actions |

**Cost:** a rewrite of the detail header only. No new data, no new token, no new route.

### 3. The cinema hero

```text
 x = 48     296 312                        832
 y = 84   +----------+  Title (display)
          |          |  Facts (meta)
          | 248x372  |  Synopsis, 2 lines
          |          |  [Play]  [More]
 y = 456  +----------+
```

| Slot | Value |
|---|---|
| Poster plate | 248 × 372 at x = 48, y = 84 |
| Copy column | 520 dp at x = 312 |
| Type | `display` title, `meta` facts and synopsis, `label` controls |

**Cost:** the plate ends at y = 456, so there is no room for a shelf below it. This is a *detail-page* lead, not a
Home hero — on Home the 320 dp Stage keeps its full-bleed backdrop. A title with no poster falls back to the
current text hero rather than showing an empty plate.

### 4. The plinth

A monochrome wall: stage, one 1 dp rule under the section heading, posters on a **6-column** rhythm, no plates, no
shadows, a caption only under the focused item.

The column count is arithmetic, not taste: 6 × 124 + 5 × 24 = 864 dp, exactly the usable width. Seven columns
would need 7 × 124 + 6 × 24 = 1 012 dp and overflow by 148 dp.

```text
 x = 48   196   344   492   640   788   912
          | 124 | 124 | 124 | 124 | 124 | 124 |
          +--24-+--24-+--24-+--24-+--24-+
```

| Slot | Value |
|---|---|
| Columns | 6 × 124 dp, 24 dp gutters, starting at x = 48 |
| Row pitch | 186 poster + 20 caption + 24 gap = 230 dp; one full row and most of a second inside 434 dp |
| Heading | `title` at y = 64, 1 dp rule at y = 96 |
| Type | `title` heading, `cardTitle` caption, `label` count |

**Cost:** none. It is the Shelf canvas with the plate removed, and it is the quietest way to show a large library.

### 5. The broadcast bug

The Board readout as three fixed columns, with everything else demoted. Already close to shipped; the work is
demotion, not construction.

| Slot | Value |
|---|---|
| Row | 88 dp, crest 40, state chip 44 at x = 48 |
| Score column | 64 dp, right-aligned, ending at x = 912 |
| Readout | 32 dp above the rows (40 dp at 140 % text) |
| Type | `score` numerals (mono, tabular), `cardTitle` team, `micro` badge and venue |

**Cost:** none in layout. The cost is disciplinary: every secondary fact must move behind the score, the state
and the clock, and stay there when a designer wants the league badge to be bigger.

### 6. The editorial opener

A Page that opens a section with one sentence, a rule, and its index beside it.

| Slot | Value |
|---|---|
| Index rail | 280 dp at x = 48 |
| Gap | 24 dp |
| Content column | 560 dp at x = 352 |
| Heading | `titleL` at y = 96; 1 dp rule at y = 140; first row at y = 160 |
| Type | `titleL` sentence, `body` rows, `label` section rules |

**Cost:** one heading block on Settings-level pages. It buys the "magazine" read the editorial references all
share. §4 and §5 need no new layout — §4 is the Shelf canvas less its plate, §5 is demotion — where this one adds
a block that does not exist yet.

## What not to copy

| Look | Where it comes from | Why not |
|---|---|---|
| Liquid Glass, glass headers, frosted panes | tvOS 26, many Jellyfin themes | API 31+ at best, and the matte stage retired translucency on purpose |
| Parallax tilt and glint on focused posters | tvOS, jellyfin-tv | Motion budget bans parallax on card art |
| Autoplay previews in cards or the hero | Netflix, HBO Max, Disney+ | Banned, and it spends a decoder session on chrome |
| Four-up density everywhere | Netflix 2025 | Hides the library and costs a shelf per rail |
| Inline metadata reveal in the row | Plex Modern | Reflows the row — the exact shift the grammar forbids |
| Badge pills | Disney+ | Radii are 6/8/12/16; the cut-corner tag is this product's badge |
| Brand-colour hero washes | Disney+, HBO Max | One accent per screen; seasonal colour is ambience, not chrome |

## Sources

| Reference | Source |
|---|---|
| Netflix 2025 TV redesign (top nav, focused block, call-outs) | <https://www.netflix.com/tudum/articles/netflix-new-tv-layout> · <https://mlangendijk.medium.com/breaking-down-the-new-netflix-tv-ui-d651aff8bbee> |
| Netflix billboard / Disney+ carousel, design intent | <https://www.marketplace.org/story/2025/06/13/why-does-my-streaming-homescreen-looks-like-that> |
| Disney+ 2025 redesign (hero video, brand row, badges) | <https://www.disneyplus.com/explore/articles/disney-plus-app-redesign-new-features> |
| Apple TV redesign and tvOS 26 Liquid Glass | <https://www.apple.com/newsroom/2025/06/apple-tv-brings-a-beautiful-redesign-and-enhanced-home-entertainment-experience> |
| tvOS layout insets and grid guidance | <https://developer.apple.com/design/human-interface-guidelines/layout> |
| HBO Max hero unit with in-line video | <https://www.streamingmediablog.com/2021/03/hbomax-user-experience-updates.html> |
| Plex Modern layout (context on focus) | <https://www.plex.tv/blog/choose-your-own-adventure-introducing-modern-layout/> |
| Jellyfin detail-page composition ("horizon seam") | <https://github.com/safiyu/ijelly> |
| jellyfin-tv (MIT, tvOS-inspired focus engine) | <https://github.com/wrlliam/jellyfin-tv> |
| Arctic Fuse 3 (CC BY-NC-SA) hub architecture | <https://github.com/jurialmunkey/skin.arctic.fuse.3> · <https://deepwiki.com/jurialmunkey/skin.arctic.fuse.2/3-user-interface-components> |
| Wholphin, OSS Android TV client | <https://github.com/damontecres/Wholphin> |
| Scorebug hierarchy: score, clock and state read first | <https://www.actagraphica.hr/actagraphica/article/download/45/40/251> |
| TV grid: 12 columns, 52 dp, 20 dp gutters, 58 dp margins | <https://developer.android.com/design/ui/tv/guides/styles/layouts> |
| Odd-column trick and peeking last card | <https://www.smashingmagazine.com/2025/09/designing-tv-principles-patterns-practical-guidance/> |
| Luxury editorial rules (restraint, leading, margins) | <https://rethink-publishing.com/editorial-design-for-luxury-brands-guide-in-2026> |
| Three type sizes per composition, grid discipline | <https://brand.vevo.com/layout/> |
| Editorial grid and measure | <https://www.sortlist.co.uk/blog/editorial-design> |
| TV programme-graphics legibility research | <https://www.actagraphica.hr/actagraphica/article/download/45/40/251> |
