# Captures CartelTV sports API endpoints through a local mitmproxy for lawful inspection.
# Prerequisites: mitmweb/mitmdump running (default proxy http://127.0.0.1:8082).
# Usage: pwsh -NoProfile -File scripts/capture-sports-apis.ps1 [-Proxy http://127.0.0.1:8082] [-OutDir <path>] [-DelayMs 250]
#
# Scope: public/official endpoints already used by CartelTV or publicly documented endpoints relevant to the build.
# Only inspect sources you are authorized to access. Do not add credentials, bypass paywalls, or violate ToS.

param(
  [string]$Proxy = "http://127.0.0.1:8082",
  [string]$OutDir = "$env:TEMP\opencode\sports-inspect",
  [int]$DelayMs = 250
)

$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

$ua = "CartelTV-SportsCapture/1.0 (lawful local inspection; +https://github.com/EDGEL00P/CartelTv)"
$today = (Get-Date).ToUniversalTime().ToString("yyyy-MM-dd")

# Name, URL, optional NoProxy, optional Headers hashtable
$targets = @(
  # ESPN site v2 scoreboards (core sources used by app)
  @{ Name = "espn_nfl_scoreboard"; Url = "https://site.api.espn.com/apis/site/v2/sports/football/nfl/scoreboard" },
  @{ Name = "espn_nba_scoreboard"; Url = "https://site.api.espn.com/apis/site/v2/sports/basketball/nba/scoreboard" },
  @{ Name = "espn_nhl_scoreboard"; Url = "https://site.api.espn.com/apis/site/v2/sports/hockey/nhl/scoreboard" },
  @{ Name = "espn_mlb_scoreboard"; Url = "https://site.api.espn.com/apis/site/v2/sports/baseball/mlb/scoreboard" },
  @{ Name = "espn_wnba_scoreboard"; Url = "https://site.api.espn.com/apis/site/v2/sports/basketball/wnba/scoreboard" },
  @{ Name = "espn_ncaaf_scoreboard"; Url = "https://site.api.espn.com/apis/site/v2/sports/football/college-football/scoreboard" },
  @{ Name = "espn_ncaab_scoreboard"; Url = "https://site.api.espn.com/apis/site/v2/sports/basketball/mens-college-basketball/scoreboard" },
  @{ Name = "espn_mls_scoreboard"; Url = "https://site.api.espn.com/apis/site/v2/sports/soccer/usa.1/scoreboard" },
  @{ Name = "espn_epl_scoreboard"; Url = "https://site.api.espn.com/apis/site/v2/sports/soccer/eng.1/scoreboard" },
  @{ Name = "espn_ucl_scoreboard"; Url = "https://site.api.espn.com/apis/site/v2/sports/soccer/uefa.champions/scoreboard" },
  @{ Name = "espn_ufc_scoreboard"; Url = "https://site.api.espn.com/apis/site/v2/sports/mma/ufc/scoreboard" },
  @{ Name = "espn_f1_scoreboard"; Url = "https://site.api.espn.com/apis/site/v2/sports/racing/f1/scoreboard" },
  @{ Name = "espn_golf_pga_scoreboard"; Url = "https://site.api.espn.com/apis/site/v2/sports/golf/pga/scoreboard" },
  @{ Name = "espn_tennis_atp_scoreboard"; Url = "https://site.api.espn.com/apis/site/v2/sports/tennis/atp/scoreboard" },
  @{ Name = "espn_cricket_scorepanel"; Url = "https://site.api.espn.com/apis/site/v2/sports/cricket/scorepanel" },

  # ESPN standings (v2)
  @{ Name = "espn_standings_nfl"; Url = "https://site.api.espn.com/apis/v2/sports/football/nfl/standings" },
  @{ Name = "espn_standings_nba"; Url = "https://site.api.espn.com/apis/v2/sports/basketball/nba/standings" },
  @{ Name = "espn_standings_nhl"; Url = "https://site.api.espn.com/apis/v2/sports/hockey/nhl/standings" },
  @{ Name = "espn_standings_mlb"; Url = "https://site.api.espn.com/apis/v2/sports/baseball/mlb/standings" },
  @{ Name = "espn_standings_epl"; Url = "https://site.api.espn.com/apis/v2/sports/soccer/eng.1/standings" },

  # ESPN summaries/news/teams (public site APIs, useful for Match Centre enrichment)
  @{ Name = "espn_nba_summary_sample"; Url = "https://site.api.espn.com/apis/site/v2/sports/basketball/nba/summary?event=401585601" },
  @{ Name = "espn_nfl_news"; Url = "https://site.api.espn.com/apis/site/v2/sports/football/nfl/news" },
  @{ Name = "espn_nba_news"; Url = "https://site.api.espn.com/apis/site/v2/sports/basketball/nba/news" },
  @{ Name = "espn_nba_teams"; Url = "https://site.api.espn.com/apis/site/v2/sports/basketball/nba/teams" },
  @{ Name = "espn_soccer_scoreboard_all"; Url = "https://site.api.espn.com/apis/site/v2/sports/soccer/scoreboard" },

  # NHL official/public endpoints
  @{ Name = "nhl_score_now"; Url = "https://api-web.nhle.com/v1/score/now" },
  @{ Name = "nhl_schedule_now"; Url = "https://api-web.nhle.com/v1/schedule/now" },
  @{ Name = "nhl_standings_now"; Url = "https://api-web.nhle.com/v1/standings/now" },
  @{ Name = "nhl_score_today"; Url = "https://api-web.nhle.com/v1/score/$today" },

  # NBA CDN (often Akamai-protected; try direct with browser-like UA)
  @{ Name = "nba_cdn_scoreboard"; Url = "https://cdn.nba.com/static/json/liveData/scoreboard/todaysScoreboard_00.json"; NoProxy = $true; Headers = @{ "User-Agent" = "Mozilla/5.0"; "Accept" = "application/json,text/plain,*/*" } },

  # TheSportsDB public demo key (replace with licensed key for production)
  @{ Name = "thesportsdb_eventsday_soccer"; Url = "https://www.thesportsdb.com/api/v1/json/123/eventsday.php?d=$today&s=Soccer" },
  @{ Name = "thesportsdb_eventsday_boxing"; Url = "https://www.thesportsdb.com/api/v1/json/123/eventsday.php?s=Boxing" },
  @{ Name = "thesportsdb_all_leagues"; Url = "https://www.thesportsdb.com/api/v1/json/123/all_leagues.php" },
  @{ Name = "thesportsdb_search_team"; Url = "https://www.thesportsdb.com/api/v1/json/123/searchteams.php?t=Arsenal" },

  # Open-Meteo (match conditions used by app)
  @{ Name = "open_meteo_forecast_london"; Url = "https://api.open-meteo.com/v1/forecast?latitude=51.5072&longitude=-0.1276&hourly=temperature_2m,precipitation_probability,weather_code,wind_speed_10m&forecast_days=1&timezone=UTC" },
  @{ Name = "open_meteo_geocode_london"; Url = "https://geocoding-api.open-meteo.com/v1/search?name=London&count=1&language=en&format=json" },

  # CartelTV sports guide feed
  @{ Name = "sports_guide"; Url = "https://edgel00p.github.io/CartelTv/sports-guide.json" }
)

$results = @()
foreach ($t in $targets) {
  $file = Join-Path $OutDir ($t.Name + ".json")
  $args = @("-s", "-k", "-L", "-o", $file, "-w", "%{http_code}", "-A", $ua)
  if (-not $t.NoProxy) { $args += @("-x", $Proxy) }
  if ($t.Headers) {
    foreach ($k in $t.Headers.Keys) { $args += @("-H", ("{0}: {1}" -f $k, $t.Headers[$k])) }
  }
  $args += $t.Url
  try {
    $code = & curl.exe @args
  } catch {
    $code = "ERR"
  }
  $size = 0
  if (Test-Path $file) { $size = (Get-Item $file).Length }
  $line = "{0} code={1} size={2}" -f $t.Name, $code, $size
  Write-Output $line
  $results += $line
  Start-Sleep -Milliseconds $DelayMs
}

$summary = Join-Path $OutDir "_capture-summary.txt"
$results | Set-Content -Path $summary -Encoding UTF8
Write-Output ("summary={0}" -f $summary)
