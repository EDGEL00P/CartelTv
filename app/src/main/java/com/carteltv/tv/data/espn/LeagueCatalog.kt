package com.carteltv.tv.data.espn

import java.time.ZoneId

/** The leagues the app can show, as (label, ESPN path) pairs, plus the viewer's selection and regional presets. */
object LeagueCatalog {

    /** League keys this catalog shares with BroadcastNetworks — named so the two tables can never drift apart. */
    const val CHAMPIONS_LEAGUE = "ChampionsLeague"
    const val CONFERENCE_LEAGUE = "ConferenceLeague"
    const val SCOTTISH_CHAMPIONSHIP = "ScottishChampionship"
    const val SCOTTISH_LEAGUE_CUP = "ScottishLeagueCup"
    const val RUGBY_CHAMPIONSHIP = "RugbyChampionship"
    const val WORLD_BASEBALL_CLASSIC = "WorldBaseballClassic"
    const val NATIONS_CHAMPIONSHIP = "NationsChampionship"

    /** Two-sided events only: racing and golf have a field, not a matchup, so they stay out. */
    val DEFAULT_LEAGUES = listOf(
        "NFL" to "football/nfl",
        "NBA" to "basketball/nba",
        "MLB" to "baseball/mlb",
        "NHL" to "hockey/nhl",
        "WNBA" to "basketball/wnba",
        "NCAAF" to "football/college-football",
        "NCAAB" to "basketball/mens-college-basketball",
        "MLS" to "soccer/usa.1",
        "PremierLeague" to "soccer/eng.1",
        CHAMPIONS_LEAGUE to "soccer/uefa.champions",
        "EuropaLeague" to "soccer/uefa.europa",
        "LaLiga" to "soccer/esp.1",
        "Bundesliga" to "soccer/ger.1",
        "SerieA" to "soccer/ita.1",
        "Ligue1" to "soccer/fra.1",
        "UFC" to "mma/ufc",
    )

    /** Leagues the viewer can switch on in the league manager; every path was checked against the live API. */
    val OPTIONAL_LEAGUES = listOf(
        "CFL" to "football/cfl",
        "PFL" to "mma/pfl",
        "Boxing" to BoxingClient.BOXING,
        "NWSL" to "soccer/usa.nwsl",
        "Championship" to "soccer/eng.2",
        "FACup" to "soccer/eng.fa",
        "CarabaoCup" to "soccer/eng.league_cup",
        "ScottishPrem" to "soccer/sco.1",
        "Bundesliga2" to "soccer/ger.2",
        "Eredivisie" to "soccer/ned.1",
        "Primeira" to "soccer/por.1",
        "SuperLig" to "soccer/tur.1",
        "LigaMX" to "soccer/mex.1",
        "BrasilSerieA" to "soccer/bra.1",
        "LigaArgentina" to "soccer/arg.1",
        "ALeague" to "soccer/aus.1",
        CONFERENCE_LEAGUE to "soccer/uefa.europa.conf",
        "NationsLeague" to "soccer/uefa.nations",
        "Libertadores" to "soccer/conmebol.libertadores",
        "ConcacafCup" to "soccer/concacaf.champions",
        "WorldCup" to "soccer/fifa.world",
        "NCAAW" to "basketball/womens-college-basketball",
        "NCAAHockey" to "hockey/mens-college-hockey",
        "NCAABaseball" to "baseball/college-baseball",
        "AFL" to "australian-football/afl",
        "NRL" to "rugby-league/3",
        "NBL" to "basketball/nbl",
        "ALeagueW" to "soccer/aus.w.1",
        "SuperRugby" to "rugby/242041",
        "NPC" to "rugby/270563",
        "League1" to "soccer/eng.3",
        "League2" to "soccer/eng.4",
        "NationalLeague" to "soccer/eng.5",
        "EFLTrophy" to "soccer/eng.trophy",
        "WSL" to "soccer/eng.w.1",
        SCOTTISH_CHAMPIONSHIP to "soccer/sco.2",
        "ScottishCup" to "soccer/sco.tennents",
        SCOTTISH_LEAGUE_CUP to "soccer/sco.cis",
        "WelshPremier" to "soccer/wal.1",
        "IrishPremier" to "soccer/irl.1",
        "Premiership" to "rugby/267979",
        "SixNations" to "rugby/180659",
        "URC" to "rugby/270557",
        "ChampionsCup" to "rugby/271937",
        "ChallengeCup" to "rugby/272073",
        "Top14" to "rugby/270559",
        RUGBY_CHAMPIONSHIP to "rugby/244293",
        "RugbyWorldCup" to "rugby/164205",
        "LionsTour" to "rugby/268565",
        "MLR" to "rugby/289262",
        "IPL" to "cricket/8048",
        "BBL" to "cricket/8044",
        "T20WorldCup" to "cricket/8604",
        "AusCricket" to CricketInternationalsClient.AUSTRALIA,
        "NZCricket" to CricketInternationalsClient.NEW_ZEALAND,
        "SheffieldShield" to "cricket/8043",
        "WBBL" to "cricket/21284",
        "SuperSmash" to "cricket/8654",
        "SuperSmashW" to "cricket/8819",
        NATIONS_CHAMPIONSHIP to "rugby/17567",
        "PWHL" to "hockey/pwhl",
        "NLL" to "lacrosse/nll",
        "PLL" to "lacrosse/pll",
        "NSL" to "soccer/can.w.nsl",
        "GLeague" to "basketball/nba-development",
        "USL" to "soccer/usa.usl.1",
        "USLOne" to "soccer/usa.usl.l1",
        "USOpenCup" to "soccer/usa.open",
        "UFL" to "football/ufl",
        "NCAAMSoccer" to "soccer/usa.ncaa.m.1",
        "NCAAWSoccer" to "soccer/usa.ncaa.w.1",
        "FIBA" to "basketball/fiba",
        WORLD_BASEBALL_CLASSIC to "baseball/world-baseball-classic",
        "NCAASoftball" to "baseball/college-softball",
        "NCAAWVB" to "volleyball/womens-college-volleyball",
        "UEFAEuro" to "soccer/uefa.euro",
        "CopaAmerica" to "soccer/conmebol.america",
        "AFCON" to "soccer/caf.nations",
        "AsianCup" to "soccer/afc.asian.cup",
        "ClubWorldCup" to "soccer/fifa.cwc",
        "WomensWorldCup" to "soccer/fifa.wwc",
        "GoldCup" to "soccer/concacaf.gold",
    )

    /**
     * One-tap league sets by country, for the league manager. Every label must exist in [ALL_LEAGUES]
     * (a test enforces it). Countries share leagues: NHL is in both Canada and the USA.
     */
    val REGIONS: List<Pair<String, List<String>>> = listOf(
        "Australia" to listOf(
            "AFL", "NRL", "NBL", "ALeague", "ALeagueW", "SuperRugby", NATIONS_CHAMPIONSHIP, "AusCricket", "BBL", "WBBL",
            "SheffieldShield", "UFC", "Boxing",
        ),
        "New Zealand" to listOf(
            "SuperRugby", "NPC", "NRL", "NBL", "ALeague", RUGBY_CHAMPIONSHIP, NATIONS_CHAMPIONSHIP, "RugbyWorldCup", "NZCricket",
            "SuperSmash", "SuperSmashW", "BBL", "UFC", "Boxing",
        ),
        "United States" to listOf("NFL", "NBA", "MLB", "NHL", "WNBA", "NCAAF", "NCAAB", "MLS", "NWSL", "USL", "UFC", "PFL", "Boxing", "UFL", "MLR"),
        "Canada" to listOf("NHL", "CFL", "NBA", "MLB", "MLS", "PWHL", "NLL", "NSL", "PremierLeague", CHAMPIONS_LEAGUE),
        "United Kingdom" to listOf(
            "PremierLeague", "Championship", "League1", "League2", "FACup", "CarabaoCup", "WSL",
            "ScottishPrem", SCOTTISH_CHAMPIONSHIP, "ScottishCup", "WelshPremier", CHAMPIONS_LEAGUE, "EuropaLeague",
            "Premiership", "SixNations", "URC", "ChampionsCup", "IPL", "UFC", "PFL", "Boxing",
        ),
    )

    val ALL_LEAGUES: List<Pair<String, String>> get() = DEFAULT_LEAGUES + OPTIONAL_LEAGUES

    /**
     * Leagues to fetch: the viewer's saved list (CSV of labels), or, when none is saved, the built-in set for where
     * the viewer is ([zone], the sports zone).
     */
    fun enabled(csv: String, zone: ZoneId = SportsTimeZone.live): List<Pair<String, String>> {
        val wanted = csv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        return ALL_LEAGUES.filter { it.first in wanted }.ifEmpty { defaultsFor(zone) }
    }

    /**
     * The built-in set, plus the Australian and New Zealand presets for a viewer in either country: their seasons
     * run while the North American defaults are asleep, and Tasman viewers follow both sides of the ditch.
     */
    fun defaultsFor(zone: ZoneId): List<Pair<String, String>> {
        val id = zone.id
        val oceania = id.startsWith("Australia/") || id == "Pacific/Auckland" || id == "Pacific/Chatham"
        if (!oceania) return DEFAULT_LEAGUES
        val local = REGIONS.filter { it.first == "Australia" || it.first == "New Zealand" }.flatMap { it.second }.toSet()
        return DEFAULT_LEAGUES + ALL_LEAGUES.filter { it.first in local && it !in DEFAULT_LEAGUES }
    }

    /** The sports the league manager groups its leagues under, in the order it shows them. */
    enum class Sport(val title: String) {
        FIGHTING("Fighting"),
        AUSSIE_RULES("Australian rules"),
        RUGBY_LEAGUE("Rugby league"),
        RUGBY_UNION("Rugby union"),
        CRICKET("Cricket"),
        SOCCER("Soccer"),
        BASKETBALL("Basketball"),
        AMERICAN_FOOTBALL("American football"),
        HOCKEY("Ice hockey"),
        BASEBALL("Baseball and softball"),
        OTHER("Lacrosse and volleyball"),
    }

    /** The sport of an ESPN path ("mma/ufc", "rugby-league/3"), or of another source's path ("boxing/..."). */
    fun sportOf(path: String): Sport = when (path.substringBefore('/')) {
        "mma", "boxing" -> Sport.FIGHTING
        "australian-football" -> Sport.AUSSIE_RULES
        "rugby-league" -> Sport.RUGBY_LEAGUE
        "rugby" -> Sport.RUGBY_UNION
        "cricket" -> Sport.CRICKET
        "soccer" -> Sport.SOCCER
        "basketball" -> Sport.BASKETBALL
        "football" -> Sport.AMERICAN_FOOTBALL
        "hockey" -> Sport.HOCKEY
        "baseball" -> Sport.BASEBALL
        else -> Sport.OTHER
    }

    /** Every league under its sport, sports in [Sport] order and leagues in catalogue order. */
    val BY_SPORT: List<Pair<Sport, List<Pair<String, String>>>> get() =
        ALL_LEAGUES.groupBy { sportOf(it.second) }.toSortedMap().toList()

    /**
     * What a league is called on screen. The keys are stored in the viewer's saved list, so they never change;
     * these are the names the leagues go by ("Sheffield Shield", "A-League Men"). A key missing here is split at
     * its capitals, which is right for the plain ones ("PremierLeague" is "Premier League").
     */
    fun displayName(key: String): String =
        NAMES[key] ?: key.replace(Regex("(?<=[a-z])(?=[A-Z0-9])"), " ")

    private val NAMES = mapOf(
        "NCAAF" to "College football",
        "NCAAB" to "College basketball",
        "NCAAW" to "College basketball (women)",
        "NCAAHockey" to "College hockey",
        "NCAABaseball" to "College baseball",
        "NCAASoftball" to "College softball",
        "NCAAWVB" to "College volleyball (women)",
        "NCAAMSoccer" to "College soccer",
        "NCAAWSoccer" to "College soccer (women)",
        "Championship" to "EFL Championship",
        "FACup" to "FA Cup",
        "ScottishPrem" to "Scottish Premiership",
        "Bundesliga2" to "2. Bundesliga",
        "Primeira" to "Primeira Liga",
        "SuperLig" to "Süper Lig",
        "LigaMX" to "Liga MX",
        "BrasilSerieA" to "Brasileirão",
        "LigaArgentina" to "Liga Profesional",
        "ALeague" to "A-League Men",
        "ALeagueW" to "A-League Women",
        "Libertadores" to "Copa Libertadores",
        "ConcacafCup" to "Concacaf Champions Cup",
        "WorldCup" to "FIFA World Cup",
        "SuperRugby" to "Super Rugby Pacific",
        "League1" to "League One",
        "League2" to "League Two",
        "EFLTrophy" to "EFL Trophy",
        "WSL" to "Women's Super League",
        "WelshPremier" to "Cymru Premier",
        "IrishPremier" to "League of Ireland",
        "Premiership" to "Premiership Rugby",
        "Top14" to "Top 14",
        "T20WorldCup" to "T20 World Cup",
        "AusCricket" to "Australia internationals",
        "NZCricket" to "New Zealand internationals",
        "SuperSmashW" to "Super Smash (women)",
        "NSL" to "Northern Super League",
        "GLeague" to "G League",
        "USL" to "USL Championship",
        "USLOne" to "USL League One",
        "USOpenCup" to "US Open Cup",
        "UEFAEuro" to "Euro",
        "CopaAmerica" to "Copa América",
        "WomensWorldCup" to "Women's World Cup",
    )

    /** Resolves either a league label ("NBA") or raw ESPN path ("basketball/nba") to its API path. */
    fun pathFor(labelOrPath: String): String =
        ALL_LEAGUES.firstOrNull { it.first.equals(labelOrPath, ignoreCase = true) }?.second ?: labelOrPath

}

