# Guide (EPG) in the app

*Status: current · Owner: repo maintainer · Last verified: 2026-12-01*

Where the on-device guide comes from, how it stays fresh, and how channels without usable ids are
matched anyway. The source-model decision is [ADR-0004](adr/0004-guide-source-model.md).

## Sources

`EpgSync.sources` (`app/src/main/java/com/carteltv/tv/data/xtream/EpgSync.kt`) reads, in priority
order: the provider's own `xmltv.php` (or the custom URL that replaces it), then the extras the
viewer enabled from `EpgPresets` (`data/xtream/EpgPresets.kt`) — this repo's combined English
guide, its streaming and TVmaze guides, and curated country files. Only http(s) links, each once,
capped at `MAX_SOURCES = 6`, because each guide is a full download and parse on a TV box.

The preset URLs were verified answering 200 on 2026-11-21. On 2026-12-01 the CartelTV ones no longer
resolve: the repository lists no releases, so `epg-latest` and its three assets answer 404. The
iptv-epg.org and EPG Share presets come from other hosts. Nothing in this tree builds that release;
see the `OWN` comment in `EpgPresets.kt`.

## Sync

A refresh is due every 6 hours (`EpgFreshness.REFRESH_MS`); after a failure the retry backs off
to every 30 minutes and that backoff survives restarts. The download streams into a staging table
and only then replaces the programmes of channels the file actually covers — a failed or empty
download leaves the existing guide untouched, and a channel covered by no guide simply has no
programmes. The stored window keeps the past 24 hours and the coming 7 days.

## Matching channels to guide ids

`EpgMatcher` (`data/xtream/EpgMatcher.kt`) decides which guide channel answers for a provider
channel:

A viewer-supplied pairing (`EpgPreferences.epgOverrides`, stream id → guide id) is applied first, if
that guide id exists. The rest are `EpgMatcher.Tier`, strongest first:

1. **Id stem** — the provider id and a guide id agree once country and quality tags are dropped.
2. **Callsign** — the name's call letters are the guide channel's.
3. **Exact name** — the cleaned channel name equals a guide display-name or id stem.
4. **Alias** — a known alternate name (`EpgAliases`) equals the guide channel.
5. **Fuzzy** — the best token/trigram score, accepted only above 0.86 and clear of the runner-up
   by 0.07.

A provider id that a guide actually declares always wins and is never re-matched. Guards apply to
every name-based tier: both sides naming different countries is refused ("US|Discovery" never
takes another country's schedule); channel numbers are identity ("TSN 1" is never "TSN 2", "CTV +1"
is never "CTV", number words count as digits); time-zone feeds are identity ("CTV East" is never
"CTV West"), and feed ambiguity is refused rather than guessed.

## Display

`GuideModel` (`data/xtream/GuideModel.kt`) is pure guide maths: provider entries become ordered,
non-overlapping slots (a missing end borrows the next start), the grid window opens an hour before
now on a half-hour line, and cells are clipped to it with a minimum width. Sports and big events
render through `EventSlots` (`data/xtream/EventSlots.kt`), which is DST-aware via
`ZoneId.of("America/New_York")` for its venue clocks.

## Sports fixtures

A fixture is the object the sports screens act on; a guide programme is evidence that a channel carries it.
`GuideGameMatcher` (`data/espn/GuideGameMatcher.kt`) scores listings against one fixture in tiers, strongest
first:

1. **Provider event id** — only when the guide genuinely carries the same id.
2. **Both participants in the title.**
3. **Both participants in the sub-title** — the field that holds "Arsenal v Chelsea" under "Live Premier League".
4. **Both participants in the description**, binding only when it is the window's one such listing and the
   competition is named too (the "Saturday Night Live" case).
5. **One participant plus the competition**, which is never auto-linked.

Inside a tier, a competition mention, a slot that covers the kickoff and a live label add; another declared sport,
another gender/age bracket, a replay, highlights or a studio show subtract or reject. `FixtureIdentity`
(`data/espn/FixtureIdentity.kt`) supplies the token runs per side (full name, feed-spelling alias, nickname,
abbreviation) and the bracket (open/men/women/youth/reserve/esports) that keeps a men's fixture from matching a
women's, youth or reserve listing that names the same club. A bracket the feed does not declare is unknown, not
men's, and a listing that declares one never matches a fixture that declares none.

`GuideGameMatcher.resolve` returns one of three verdicts: a confirmed broadcast, an **ambiguous** set of
candidates to offer instead of guessing, or nothing. `GameChannelFinder.resolve` exposes it; only confirmed
listings become channel matches.

The guide schema is v3: `programs.subtitle` and `programs.category` hold the two XMLTV fields, and the text index
covers them, so a search on a team finds a programme that names it only in the sub-title. The DB migrates in
place; the FTS tables are dropped and rebuilt because their columns changed.
