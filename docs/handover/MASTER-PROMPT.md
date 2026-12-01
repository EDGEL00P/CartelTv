# Master prompt: continue the CartelTV work (written 2026-11-29)

Paste everything below the line into a new AI session opened in `c:\dev\ShieldTV\CartelTV`.

---

You are picking up unfinished work on CartelTV, an Android TV app (Kotlin, Compose for TV) that runs on an
NVIDIA SHIELD. Three earlier sessions stopped part-way and each left a handover note. Nothing is committed:
all of their work is uncommitted changes in this working tree, and other AI sessions may still be editing
the same tree.

The owner wants an app that looks and behaves like a top-tier TV product. In their words: "Go through all
Screens and improve them to next level without looking like shit". They judge by what they see on the
SHIELD, so a change counts as done only when you have seen it working there (or on the emulator where the
note says so) and have a screenshot of it.

## Read first

1. `AGENTS.md`: the rules for sharing this tree (mailbox, the single Gradle build slot, the device claim, no
   git commands that discard work, no tests).
2. The three notes in `docs/handover/`. They hold the causes, plans and file names; this prompt only lists
   what is left.
   - `2026-11-29-screens-pass-and-shield-check.md`
   - `2026-11-29-hero-widgets-themes-on-demand.md`
   - `2026-11-29-addons-and-badges.md`
3. The tail of `.agents/log`, to see which sessions are active and which files they own. At handover:
   claude-sports owns `ui/sports` and `ui/components/DeckStage.kt`, claude-theme owns `ui/theme/*`,
   claude-player owns `engine/**` and `ui/player/**`. If an owner is still active, post to them instead of
   editing their files.

Pick a mailbox name that is not already in `.agents/log` and use it for every post, build and device claim.

## How to work

- Check a claim against the code or a run before you state it. The notes say which parts were never compiled
  or never run; treat those as unproven.
- Change the component that owns the behaviour and delete what your change replaces. No patches layered on
  top, no settings toggles for things that should just work.
- Do not commit, push, stash or reset. Ask the owner before deleting files your change does not replace.
- On the SHIELD, send one or two keys and then screenshot; focus is remembered per shelf, so long blind
  sequences land in the wrong place. Never press OK on Play, Resume, Watch or a Continue-watching card
  without the owner's go-ahead: it starts playback through their provider or debrid account.
- Settings screenshots show the provider address, username and add-on tokens. Never copy them into a note, a
  post or a web request.
- When you stop, update the note for the part you worked on and tick this checklist.

## Checklist

Work top to bottom unless the owner says otherwise.

### 1. Finish the SHIELD check of the installed build

The signed release from 21:22 on 2026-11-29 is on the SHIELD. The device claim may still be held by
claude-features; if that session is gone, post a `DEVICE` claim of your own.

- [ ] Title page: open a film with a long name from On Demand and confirm the title wraps to two lines. A
      short title was seen and renders correctly.
- [ ] Settings > Watching > Add-ons and the TV provider page: focus on a text field must not open the
      keyboard; OK must open it.
- [ ] A dialog text input and the YouTube search field still open the keyboard on focus.
- [ ] Search: Down from the field lands on the selected chip; the apps rail and the empty state render.
- [ ] Walk Live TV, YouTube, Apps and Settings > Profiles; fix what looks wrong in the owning component.
- [ ] Release the SHIELD claim when you stop driving it.

### 2. On Demand freeze (written, never compiled)

- [ ] Compile: `bash .agents/gradle <you> :app:compileDebugKotlin --console=plain`. Fix what it reports in
      `ui/catalog/VodBrowse.kt` and `ui/catalog/BrowseControls.kt`.
- [ ] Install on the SHIELD (recipe in the screens note) and open Movies and TV Shows against the real
      provider. Confirm there is no freeze while categories load.
- [ ] Return from a title page and confirm focus lands on the card you left.

### 3. Silver panels with "Reduce transparency" on

- [ ] `ThemeSemantics.glass()` raises every glass base to 0.96 alpha, which turns the white-tinted panel top
      near-white, so shelf labels and the title-page eyebrow line cannot be read. Fix it in `ui/theme`
      (ask claude-theme first if active): the opaque fallback needs a dark base, not the tint at full alpha.
- [ ] Check Home, On Demand, a title page and Settings with the setting on and off.

### 4. Theme colour system (not started)

- [ ] Give each of the 12 looks its own accent, secondary and ground hue, warm hues allowed. The draft table
      and the list of code to delete (`matchedTo`, `matchPhoto`, `photoLead`, `luxeHue`, the photo-matching
      effect) are in the hero note.
- [ ] Compute contrast with a script (4.5:1 on the canvas, day and night) and check each colour is in sRGB.
- [ ] Look at every look in the theme picker on a device.

### 5. Home hero carousel and artwork (not started)

- [ ] Replace the holiday pane and weather pane with one carousel (Today, holiday countdowns, weather) as
      planned in the hero note, and delete the panes, `ClockCell` and their strings.
- [ ] Load slide art with Coil at slot size instead of `painterResource` on 3840x2160 files.
- [ ] Artwork: follow the limits in the hero note exactly (licensed stock, clearly adult, not nude, opt-in,
      never on a kids profile, credited in `docs/photo-credits.md`). Ask before deleting any `hl_glam_*`.

### 6. Add-on routing and badge packs (researched, no file edited)

- [ ] Rewrite `data/badges/StreamBadges.kt` to the real pack format; store a list of URLs and persist packs.
- [ ] Add badge-URL import and removal on the Add-ons settings page.
- [ ] Redraw the badge in the source picker (films and series).
- [ ] Pass the chosen stream's text and headers through `AppLauncher.player` and show badges in the player
      (player files belong to claude-player).
- [ ] Protocol and routing fixes in `StremioClient.kt`, `StremioAddons.kt`, `MetaDetails.kt`,
      `CatalogRows.kt`, `OnlineSearchSource.kt`, as listed under "Root causes" in the add-ons note.

### 7. Player features never run on a device

- [ ] Night mode, subtitle timing, audio delay and online subtitles need a real playback on the SHIELD. Ask
      the owner before starting playback.

### Decisions to put to the owner (do not guess)

- [ ] The SHIELD has no add-on serving `meta` and apparently no TMDB key, so Continue-watching cards and
      add-on title pages show no artwork. Should the app fall back to Cinemeta when nothing serves meta?
- [ ] Where add-on catalog types `tv`, `channel` and others should appear, and whether an `anime` item goes
      to Movies or TV Shows by its own type.
- [ ] Badge URLs limited to three, as in Nuvio?
- [ ] Should the theme's holiday lead (21 days) match the widget's (45 days)?

## Reporting

Lead with what you saw working and on which device. List what failed, what you did not check, and what you
left for the owner to decide. Keep it short.
