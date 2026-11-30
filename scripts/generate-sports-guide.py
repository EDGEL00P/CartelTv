#!/usr/bin/env python3
"""Generate CartelTV sports-guide.json from ESPN public APIs.

Produces a sports-guide.json in the format consumed by SportsGuideFeedClient.kt.
Run: python scripts/generate-sports-guide.py -o sports-guide.json
"""

import argparse
import json
import urllib.request
import urllib.parse
from datetime import datetime, timedelta, timezone

ESPN_BASE = "https://site.api.espn.com/apis/site/v2/sports"
LEAGUES = [
    ("NFL", "football/nfl", "nfl"),
    ("NBA", "basketball/nba", "nba"),
    ("MLB", "baseball/mlb", "mlb"),
    ("NHL", "hockey/nhl", "nhl"),
    ("WNBA", "basketball/wnba", "wnba"),
    ("MLS", "soccer/usa.1", "mls"),
    ("PremierLeague", "soccer/eng.1", "epl"),
    ("LaLiga", "soccer/esp.1", "laliga"),
    ("Bundesliga", "soccer/ger.1", "bundesliga"),
    ("SerieA", "soccer/ita.1", "seriea"),
    ("Ligue1", "soccer/fra.1", "ligue1"),
    ("UFC", "mma/ufc", "ufc"),
    ("NCAAF", "football/college-football", "ncaaf"),
    ("NCAAB", "basketball/mens-college-basketball", "ncaab"),
]


def fetch_json(url):
    req = urllib.request.Request(
        url, headers={"User-Agent": "CartelTV-SportsGuide/1.0"}
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.loads(resp.read().decode("utf-8"))


def fetch_scoreboard(path, date=None):
    url = f"{ESPN_BASE}/{path}/scoreboard"
    if date:
        url += f"?dates={date}"
    try:
        return fetch_json(url)
    except Exception as e:
        print(f"  WARN: failed to fetch {path}: {e}")
        return None


def parse_game(event, league_path, league_slug, league_name):
    comp = (event.get("competitions") or [{}])[0]
    competitors = comp.get("competitors", [])
    home = next((c for c in competitors if c.get("homeAway") == "home"), None)
    away = next((c for c in competitors if c.get("homeAway") == "away"), None)
    if not home or not away:
        return None

    home_name = (home.get("team") or {}).get("displayName", "")
    away_name = (away.get("team") or {}).get("displayName", "")
    title = f"{away_name} at {home_name}"

    broadcasts = []
    for b in comp.get("broadcasts", []):
        for n in b.get("names", []):
            if n and n not in broadcasts:
                broadcasts.append(n)
    for gb in comp.get("geoBroadcasts", []):
        media = gb.get("media", {})
        sn = media.get("shortName")
        if sn and sn not in broadcasts:
            broadcasts.append(sn)

    venue_obj = comp.get("venue", {})
    address = venue_obj.get("address", {})
    venue = venue_obj.get("fullName")
    city = address.get("city", "")
    state = address.get("state", "") or address.get("country", "")
    location = f"{city}, {state}".strip(", ") if city else None

    status_type = comp.get("status", {}).get("type", {}) or {}
    status = status_type.get("state", "pre")  # pre, in, post

    start_utc = event.get("date", "")
    # Estimate end time (3 hours for most sports)
    try:
        start_dt = datetime.fromisoformat(start_utc.replace("Z", "+00:00"))
        end_dt = start_dt + timedelta(hours=3)
        end_utc = end_dt.strftime("%Y-%m-%dT%H:%M:%SZ")
    except Exception:
        end_utc = ""

    return {
        "id": event.get("id", ""),
        "league_path": league_path,
        "league_slug": league_slug,
        "league_name": league_name,
        "channel_id": None,
        "title": title,
        "short_title": f"{away.get('team', {}).get('abbreviation', '')} @ {home.get('team', {}).get('abbreviation', '')}",
        "start_utc": start_utc,
        "end_utc": end_utc,
        "status": status,
        "venue": venue,
        "broadcasters_espn": broadcasts,
        "rights_curated": [],
        "regions": [],
        "source": "espn",
    }


def main():
    parser = argparse.ArgumentParser(description="Generate CartelTV sports-guide.json")
    parser.add_argument(
        "-o", "--output", default="sports-guide.json", help="Output file path"
    )
    parser.add_argument("--days", type=int, default=7, help="Number of days to fetch")
    args = parser.parse_args()

    now = datetime.now(timezone.utc)
    dates = [(now + timedelta(days=i)).strftime("%Y%m%d") for i in range(args.days)]

    all_leagues = []
    all_games = []

    for label, path, slug in LEAGUES:
        print(f"Fetching {label} ({path})...")
        league_events = 0
        for date in dates:
            data = fetch_scoreboard(path, date)
            if not data:
                continue
            events = data.get("events", [])
            league_events += len(events)
            for event in events:
                game = parse_game(event, path, slug, label)
                if game:
                    all_games.append(game)

        # Get league info from first scoreboard
        first_data = fetch_scoreboard(path)
        league_info = {}
        if first_data and first_data.get("leagues"):
            lg = first_data["leagues"][0]
            league_info = {
                "path": path,
                "slug": slug,
                "name": lg.get("name", label),
                "regions": [],
                "game_hours": 3.0,
                "events": league_events,
                "rights_curated": [],
            }
        else:
            league_info = {
                "path": path,
                "slug": slug,
                "name": label,
                "regions": [],
                "game_hours": 3.0,
                "events": league_events,
                "rights_curated": [],
            }
        all_leagues.append(league_info)
        print(f"  {league_events} events")

    feed = {
        "schema": "carteltv-sports-guide-v1",
        "generated_at": now.strftime("%Y-%m-%dT%H:%M:%SZ"),
        "days": args.days,
        "league_count": len(all_leagues),
        "game_count": len(all_games),
        "leagues": all_leagues,
        "games": all_games,
        "source": {
            "provider": "espn",
            "scoreboard_api": ESPN_BASE,
            "rights_file": "",
        },
    }

    with open(args.output, "w", encoding="utf-8") as f:
        json.dump(feed, f, indent=2, ensure_ascii=False)

    print(
        f"\nGenerated {args.output}: {len(all_leagues)} leagues, {len(all_games)} games"
    )


if __name__ == "__main__":
    main()
