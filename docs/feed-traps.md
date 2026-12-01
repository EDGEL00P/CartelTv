# Feed traps

*Owner: repo maintainer · Last verified: 2026-12-01*

Silent failure modes in ESPN's scoreboard API: status 200, parse succeeds, wrong board on the wall. Every entry
below was reproduced against the live endpoint, with the request that shows it. These are the facts the scoreboard
layer is built to survive; treat a change that removes a guard as a regression.

Diátaxis type: reference.

## Index

| # | Trap | Differs on | Guarded by |
|---|---|---|---|
| 1 | `200` with `events: []` | nothing — empty is legitimate | `ScoreboardRepository.boardOrNull()` null/empty split |
| 2 | Week selector returns another season | NRL | closed for this app; see re-open condition |
| 3 | Week selector returns an empty slate | A-League, NBL, rugby union | closed for this app; see re-open condition |
| 4 | Cricket rejects date ranges | cricket | one date per request |
| 5 | No `dates` serves the nearest fixture day | every sport | caller-supplied `dates`; four sites still omit it |
| 6 | Abbreviation punctuation drift | NRL | `ScoreboardModel.side()`, `GameFace.crestText()` |
| 7 | `dates` resolves on the US Eastern day | every league | `EspnDateMapper.espnDates()` converts to Eastern |
| 8 | Ranges are accepted per league, not globally | cricket | one date per request |
| 9 | A literal `;` in a query is the transport's call | Squiggle | `SquiggleAflClient.requestSeason()` reads the final URL back and retries `%3B` |

## 1. `200` with `events: []`

A transport failure and a genuinely quiet day are both HTTP 200. The repository's `boardOrNull()` returns `null`
for a failed fetch and an empty list for an empty day, and that distinction is load-bearing: collapsing it is how
a dropped connection wipes the scores off the screen.

Assert: a transport failure and an empty day produce different return values and different UI states.

## 2. Week selector returns another season

`rugby-league/3/scoreboard?week=1&seasontype=2&year=2026` answers 200 with four pairings, and `leagues[0].season.name`
reads `2027 REG NRL` while the fixtures are dated `2026-09-11`. The season object and the fixture dates disagree
with each other, so a consumer that validates either one alone passes.

Guard: unused. `dates=YYYYMMDD` stays the only selector this app builds.

## 3. Week selector returns an empty slate

The same selector on the other leagues this app carries returns 200 with zero events: A-League 2699 B, NBL 3279 B,
URC 1660 B. Cricket answers 404. Trap 1's guard cannot catch this — it correctly reports "empty day" for what is
actually "this league does not support the selector".

Guard: unused, per the re-open condition below.

**Re-open condition.** The selector may be adopted for a league only when it returns a season object and fixture
dates that both match the requested year, cross-checked against a `dates=` fetch for the same round. Today the only
sport that passes is NFL, which this app does not carry, so the selector is closed rather than pending.

## 4. Cricket rejects date ranges

The cricket scoreboard accepts a single date and 404s on a range. A 404 for a malformed request reads on screen as
"no fixtures", which is the wrong story to tell a viewer.

Guard: the cricket request builds exactly one `dates=YYYYMMDD`, never a range.

## 5. No `dates` serves an arbitrary day

Omitting `dates` does not fail and does not default to today. It serves whichever day that league most recently or
next has fixtures, measured together on 2026-12-01:

| League | Served day | Offset | Events |
|---|---|---|---|
| `basketball/nba` | 2026-11-30 | −1 day | 0 |
| `soccer/aus.1` | 2026-11-28 | −3 days | 0 |
| `basketball/nbl` | 2026-12-02 | +1 day | 0 |
| `rugby/270557` | 2026-12-04 | +3 days | 2 |
| `rugby/244293` | 2025-10-04 | −423 days | 2 |
| `rugby-league/3` | no `day` object | — | 9 |

The mechanism is not staleness and not randomness: the host serves the **nearest fixture-bearing day in either
direction**. Against the measurements above — NBL +1 is its first fixture after the FIBA break of 23 Nov–1 Dec,
URC +3 is its next round, while NBA −1, A-League −3 and Rugby Championship −423 are each that league's last played
day. A board built from the default is therefore not merely old: it can be a year old, point forwards into a future
the viewer cannot watch, or be a round rather than a day (rugby league returns no `day` object at all and answers
with nine fixtures).

Guard: `dates` passed explicitly at the call site. Not yet everywhere — `ui/home/HomeScreen.kt` and
`alert/BigGameMonitor.kt` fetch with no date, and `recording/RecordingService.kt` passes an explicit `null`, so those
three read whichever day ESPN picks, up to and including a whole rugby league round.
`data/espn/LiveGames.kt`, `ui/sports/ScoresScreen.kt` and `recording/GameRecordings.kt` compute the window and pass it.

Assert: every board the UI draws was fetched for a date the app chose, never for the feed's default. Open today.

## 6. Abbreviation punctuation drift

ESPN is the source of the variance, not the guide text. Its own NRL team objects send `ST.` (with a full stop) and
`PERTH` (five characters) beside three-letter codes such as `SOU`, `NEW` and `MEL`. Exact-string matching misses
without erroring, and an unnormalised label reflows the bug.

Guard: one rule at the display boundary, `ScoreboardModel.side()` — letters and digits only, three characters, upper
case — and `GameFace.crestText()` for crests. The matcher compares names, not labels, so normalisation sits in the
adapter rather than in `FixtureIdentity`.

Assert: `ST.`, `ST` and `St George Illawarra` resolve to one team, and no label drawn is longer than three characters.

## 7. `dates` resolves on the US Eastern day

Not UTC, not the venue's day, not the viewer's. A game that starts at 13:00 in Sydney is fetched under the
previous date, and nothing in the response says so. Measured on 2026-12-01:

| League | Requested | Event returned inside it |
|---|---|---|
| `basketball/nba` | `dates=20261201` | `2026-12-02T00:00Z` — 19:00 EST on 1 Dec |
| `soccer/aus.1` | `dates=20261205` | `2026-12-06T02:00Z` — 13:00 AEDT on 6 Dec |

For an Australian audience this is the difference between a fixture appearing on today's guide page and yesterday's.
`EspnDateMapper` already encodes the rule (`espnDates()` builds its window on `EASTERN`), so the conversion belongs
there and nowhere else.

Guard: the request builder converts the app's day to the US Eastern day before formatting `dates=`; the games that
come back are re-bucketed on the sports clock before they reach a screen.

Assert: a fetch for "today" in Australia/Sydney asks for the Eastern date that contains that instant, and the
guide buckets the result by the viewer's day.

## 8. Range vs single date is per league

Cricket 404s on a range (trap 4); the other leagues accept one. A window helper that assumes either behaviour is
wrong for half the catalogue.

Guard: window expansion is a capability of the league entry, defaulting to one request per date.

Assert: a cricket window emits N single `dates=` parameters and no ranges.

## 9. A literal `;` in a query is the transport's call, not the caller's

Squiggle takes one semicolon-delimited parameter (`?q=games;year=2025`) and rejects the query when the `;` arrives
percent-encoded. `HttpSupport` hands the string to `Request.Builder().url(...)`, so what leaves the device is
whatever OkHttp's canonicaliser makes of it — a property of the transport, not of the string literal. A library
bump that starts encoding `;` would look identical on the wire until the games vanish.

Measured on the SHIELD (192.168.8.242, OkHttp 4.12.0) on 2026-12-01, reading `response.request.url` back:

```
I Squiggle: season 2026 sent https://api.squiggle.com.au/?q=games;year=2026 games=218
```

The `;` and the `=` both survived unencoded and the answer carried 218 games, so the query is understood as sent.

Guard: `requestSeason()` asks with the literal `;` first, retries once with `%3B` only when the answer parses to
zero games, and logs the final URL with its game count either way. The evidence has to come from the device:
curl's URL is not the app's.

Assert: the `Squiggle` log line shows `?q=games;year=<year>` with a non-zero `games=`, and no `%3B` request is
made while that holds.

## Out of scope, recorded so it is not re-litigated

- The ESPN error envelope leaks an internal host on a bad `event` id. That is a misconfiguration on their side; the
  proportionate response is to report it, not to enumerate the tier.
- Personal and contract data reachable through the same `$ref` graph is not used anywhere in this app. CartelTV reads
  fixtures, scores and standings, and nothing that identifies a person.
