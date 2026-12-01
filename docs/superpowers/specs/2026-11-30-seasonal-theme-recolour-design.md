# Seasonal theme recolour — design (small change)

## Why

The holiday presets read brown on screen. Root cause, from today's SHIELD screenshots
(`wow*.png`, Christmas active): each preset's `surface` is a saturated dark hue
(maroon `0x7C000F`, olive `0x3E3E1A`, burnt pumpkin `0x672900`) used directly as the card
colour over 80%-glass panels, and its `backgroundOverlay` is a warm dark tint laid over the
wallpaper at ~58% alpha. Warm wallpapers (glamour/scene photos) bleed through and the
composite is mud. `EVERGREEN` already carries a comment recording exactly this finding and a
glass fix applied to that one theme only.

## Direction picked (with the user)

**Recolour the palettes only.** No glass, opacity, blur or wallpaper-treatment changes.
Accent colours are grounded in real palettes: **sports-broadcaster brand colours and vibrant
holiday palettes, sourced online; nothing dull or boring.**

## The rule

Follow the codebase's own stated model (`SeasonalTheme.kt`, `STAGE_MAX_CHROMA` comment):
a near-neutral ground where artwork and the accent carry colour — which is also the
broadcaster style: dark neutral + one or two vivid brand accents.

- `surface`: every preset moves to a near-neutral dark ground — Oklab lightness ≈ 0.20–0.24,
  chroma ≤ ~0.015 — tinted a whisper toward the theme's sourced hue. The `0xCC` alpha
  (card opacity) is kept.
- `backgroundOverlay`: same near-neutral treatment at the same alpha (0x94). The overlay
  keeps darkening the wallpaper; it stops browning it.
- Accents (`primary` / `secondary` / `accent`): already-vivid accents are kept (nothing dull
  to fix); every accent edit takes a **sourced** value. Currently-muddy pick to replace:
  ANZAC gold `0xFFD6B25E`.
- `textSecondary`, `lights`, motifs, wallpapers, Glass untouched. The four-colour Christmas
  string set is untouched.

## Sourced colour reference (found online this session; sources in the plan)

Sports broadcasters:
- **ESPN** — red `#DA020E`, dark slate `#48494A`, white (colorize.design/brand-colors/espn)
- **Kayo Sports (AU)** — Kayo Green `#40F87F`, Kayo Sea `#052942` (media.kayosports.com.au/media-assets);
  Fox Sports + Kayo rebrand under Kayo Sports for 2027 (Ministry of Sport report)
- **Fox Sports** — navy `#003380` / `#002D56`, grey `#8BA0B2` (brandcolorcode.com, logotyp.us);
  Fox Sports AU `#002644`, `#E0BB7F`, `#AC0033` (brandfetch.com); Fox Corp `#003998`
- **Sky Sports** — blue `#002675`, red `#DF1A19` (brandcolorcode.com/sky-sports)
- **NBC Sports** — peacock sports orange `#F37021`, plus `#FCB711`, `#CC004C`, `#6460AA`,
  `#0089D0`, `#0DB14B` (schemecolor.com NBC logo palette)
- **Stan Sport** — light blue `#0099FF`, blue `#007BFF` (brandcolorcode.com); Optus Sport
  dissolved 2025, successor Stan Sport (Wikipedia)

Vibrant holidays:
- **Christmas** — Persian red `#C63724`, vivid red `#D90429`/`#EF233C`, holly `#228B22`,
  gold `#D4AF37`/`#B8860B`, silver `#C0C0C0`/`#D7D9DA`/`#EDF2F4`, violet+silver
  (theseasonalnest.com, thecolorsmeaning.com)
- **Lunar New Year** — lucky red `#DE2910`, gold `#FFD700`/`#FFB400` (WLED holiday guide)
- **Diwali** — diya gold `#FFB400`, flame orange `#FF8000`, deep red `#B40000`,
  magenta `#FF00C0`, emerald, royal purple, peacock teal on dark (WLED; digisperse.com)
- **Halloween** — pumpkin `#FF7518`, hot pink `#FF5EA8`, `#8B0000`, eerie green `#4A5D23`,
  deep purple `#1F1B3A` (theseasonalnest.com Halloween palette)
- **Australia Day** — national green Pantone 348 C `#00843D`, red, gold (already in code)
- **ANZAC Day** — red poppy + rosemary + medal gold family; vivid gold `#D4AF37`

## Per-theme assignments (ground tint + accents)

| preset | ground tint (whisper) | accent sourcing | change |
|---|---|---|---|
| christmas | warm red neutral | holly/Persian red+green+gold sourced; current neon red/green/gold already vivid | ground only |
| new_year | indigo | cornflower `#5B8CFF`, firework pink `#FF5CA8`, gold `#FFD60A`; NBC peacock blues/oranges as reference | ground only |
| australia_day | national green | Pantone 348 C `#00843D`, neon mint `#00E05A`, `#FFCD00` | ground only |
| valentines | rose | raspberry `#E0115F`, peach `#FFD08A`, pink `#FF9BBA` | ground only |
| easter | violet | lilac `#C9A7FF`, mint `#7DFFC4`, yellow `#FFE14D` | ground only |
| anzac_day | sage neutral | poppy `#FF3B30`, rosemary `#A8C97F`, gold `#D6B25E`→`#D4AF37` | accent + ground |
| kings_birthday | purple | violet `#BF40FF`, rose `#FF5A7A`, `#FFD700` | ground only |
| halloween | pumpkin | pumpkin `#FF7A00`, violet `#C77DFF`, acid `#B6FF00`; sourced `#FF7518`/`#FF5EA8`/`#4A5D23` as reference | ground only |
| melbourne_cup | turf | `#76FF03`, `#FFD700`, `#FF95BA`; Fox `#E0BB7F` gold as reference | ground only |
| labour_day | denim | safety orange `#FF8A1F`, `#FFD43B`, white; denim `#3F6FB5` kept for `primaryContainer`; accentSource already picks `#FF8A1F` first | ground only* |
| summer | aqua | `#00E5D4`, `#FFD23F`, `#FF5E5B` | ground only |
| winter | ice | `#2979FF`, `#9D8CFF`, `#00E5FF`; Sky `#002675`/Fox navy as reference | ground only |
| lunar_new_year | lacquer red | lucky `#FF3B30`, lantern `#F5C518`, jade `#2FD48E`; sourced `#DE2910`+`#FFD700` | ground only |
| diwali | indigo | `#FFB547`, `#FF4FA3`, `#7BE0FF`; sourced `#FFB400`/`#FF8000`/`#FF00C0` | ground only |
| eid | emerald | `#1FBF8F`, `#F5C518`, silver `#CFE8E0`; `accent` silver kept for `tertiary`/`lights`, accent role resolves to sourced gold `#F5C518` via `accentSource` | ground only |
| evergreen | spruce | `#2FA58C`, `#F7A8C4`, `#FF9E6D`; Kayo Green `#40F87F` / ESPN `#DA020E` as broadcast reference | ground only |

\* Labour Day is already picked correctly by `accentSource` order; only the ground changes.

## Per-theme ground tints (exact hex values set in implementation, verified against screenshots)

Grounds are near-neutral dark; tints above are direction only.

## Non-goals

- No change to glass opacity, blur, scrims or how photos are drawn.
- No new or removed presets; calendar scheduling, ordering, previews unchanged.
- No invented colours; accent edits take sourced values.
- Daylight variant derives from the same palettes; no separate day palettes.

## Verify

- `compileReleaseKotlin` (or assembleDebug) green.
- Screenshots of at least Christmas, ANZAC Day, Halloween, Labour Day and EID on the SHIELD
  or emulator: grounds read neutral dark, accents carry colour, contrast holds (WCAG AA 4.5:1
  text is enforced by `ThemeRoles`, so it holds by construction).
