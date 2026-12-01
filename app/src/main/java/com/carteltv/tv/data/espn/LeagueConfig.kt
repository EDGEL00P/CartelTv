package com.carteltv.tv.data.espn

import android.content.Context
import android.util.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** Where a league's fixtures come from. ESPN is the default; Squiggle covers AFL's live scores. */
enum class FeedKind { ESPN, SQUIGGLE }

/** What a feed row represents; a bout card and a match are not drawn the same way. */
enum class FixtureKind { MATCH }

/**
 * Whether the feed names the broadcaster for a fixture. The scoreboard is the only place ESPN puts a network, and
 * it is empty for every league this app carries except the A-League, so NONE is the honest default here.
 */
enum class BroadcastSource { NONE, SCOREBOARD }

/**
 * Where a league sits against its own calendar. UNKNOWN is a league whose window nobody has checked: it must not be
 * read as OFF_SEASON, or a stale record would hide a league that is playing.
 */
enum class SeasonState { IN_SEASON, BREAK, OFF_SEASON, UNKNOWN }

/** A league as the shipped catalogue describes it: its feed, its zone, and its season. */
data class LeagueEntry(
    val id: String,
    val sport: LeagueCatalog.Sport,
    /** ESPN's own path key for the league: "nfl", "afl", "3" for the NRL, "aus.1" for the A-League. */
    val espnLeagueKey: String,
    val competition: String,
    val feed: FeedKind,
    val fixtureKind: FixtureKind,
    /** The zone a fixture is stamped in when the feed does not say: it never does, so this is the fallback. */
    val zoneId: ZoneId,
    val supportsDateRange: Boolean = false,
    val guideDays: Int = 7,
    val broadcastSource: BroadcastSource = BroadcastSource.NONE,
    /** Null when the season bounds are not known; then [seasonState] reports UNKNOWN rather than guessing. */
    val seasonWindow: ClosedRange<LocalDate>? = null,
    /** Scheduled gaps inside the window: a break is not a quiet week and a quiet week is not a break. */
    val breakWindows: List<ClosedRange<LocalDate>> = emptyList(),
    /** When this record was written. */
    val verifiedOn: LocalDate,
    /** After this date the window is no longer trusted, and [seasonState] stops answering. */
    val refreshAfter: LocalDate,
) {
    /**
     * ESPN's path segment for the sport. It is not the enum name: the app says RUGBY_LEAGUE, ESPN says
     * "rugby-league". Derived here so the file cannot disagree with itself.
     */
    val espnSport: String
        get() = when (sport) {
            LeagueCatalog.Sport.AUSSIE_RULES -> "australian-football"
            LeagueCatalog.Sport.RUGBY_LEAGUE -> "rugby-league"
            LeagueCatalog.Sport.RUGBY_UNION -> "rugby"
            LeagueCatalog.Sport.SOCCER -> "soccer"
            LeagueCatalog.Sport.BASKETBALL -> "basketball"
            LeagueCatalog.Sport.CRICKET -> "cricket"
            LeagueCatalog.Sport.AMERICAN_FOOTBALL -> "football"
            LeagueCatalog.Sport.HOCKEY -> "hockey"
            LeagueCatalog.Sport.BASEBALL -> "baseball"
            LeagueCatalog.Sport.FIGHTING -> "mma"
            LeagueCatalog.Sport.OTHER -> "other"
        }

    /** The scoreboard path this league is fetched from: "rugby-league/3", "soccer/aus.1". */
    val path: String get() = "$espnSport/$espnLeagueKey"

    fun seasonState(
        on: LocalDate,
        today: LocalDate = LocalDate.now(),
    ): SeasonState {
        val window = seasonWindow ?: return SeasonState.UNKNOWN
        if (today > refreshAfter) return SeasonState.UNKNOWN
        return when {
            on !in window -> SeasonState.OFF_SEASON
            breakWindows.any { on in it } -> SeasonState.BREAK
            else -> SeasonState.IN_SEASON
        }
    }
}

/** The asset, parsed and checked. [warnings] are true but not fatal: a stale record, a break outside its season. */
class Loaded(val entries: List<LeagueEntry>, val warnings: List<String>)

class LeagueConfigException(val violations: List<String>) :
    IllegalStateException("leagues.json is invalid:\n" + violations.joinToString("\n") { " - $it" })

/**
 * Parses `assets/leagues.json` and collects every violation before failing, so a bad edit reports the whole list
 * rather than the first line. Structural errors are fatal; a stale record is a warning, because the calendar
 * moving on is not a reason to refuse to launch.
 */
object LeagueCatalogLoader {
    private const val SCHEMA_VERSION = 1

    private val json = Json { ignoreUnknownKeys = false }

    private val SPORTS =
        mapOf(
            "australian_football" to LeagueCatalog.Sport.AUSSIE_RULES,
            "rugby_league" to LeagueCatalog.Sport.RUGBY_LEAGUE,
            "rugby_union" to LeagueCatalog.Sport.RUGBY_UNION,
            "soccer" to LeagueCatalog.Sport.SOCCER,
            "basketball" to LeagueCatalog.Sport.BASKETBALL,
            "cricket" to LeagueCatalog.Sport.CRICKET,
            "american_football" to LeagueCatalog.Sport.AMERICAN_FOOTBALL,
            "hockey" to LeagueCatalog.Sport.HOCKEY,
            "baseball" to LeagueCatalog.Sport.BASEBALL,
            "fighting" to LeagueCatalog.Sport.FIGHTING,
        )

    fun load(
        raw: String,
        today: LocalDate = LocalDate.now(),
        /** True for a build check, false at launch: a record going stale is not a reason to refuse to start. */
        staleIsFatal: Boolean = true,
    ): Result<Loaded> {
        val file =
            runCatching { json.decodeFromString<LeagueFileDto>(raw) }.getOrElse {
                return Result.failure(LeagueConfigException(listOf("parse: ${it.message}")))
            }
        val violations = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        if (file.schemaVersion != SCHEMA_VERSION) {
            violations += "schemaVersion ${file.schemaVersion}, expected $SCHEMA_VERSION"
        }
        file.leagues.groupBy { it.id }.filterValues { it.size > 1 }.keys.forEach { violations += "duplicate id: $it" }
        val entries = file.leagues.mapNotNull { dto -> toEntry(dto, today, staleIsFatal, violations, warnings) }
        return if (violations.isEmpty()) {
            Result.success(Loaded(entries, warnings))
        } else {
            Result.failure(LeagueConfigException(violations))
        }
    }

    private fun toEntry(
        d: LeagueDto,
        today: LocalDate,
        staleIsFatal: Boolean,
        violations: MutableList<String>,
        warnings: MutableList<String>,
    ): LeagueEntry? {
        if (d.id.isBlank()) {
            violations += "blank id"
            return null
        }
        val sport = SPORTS[d.sport] ?: run { violations += "${d.id}: unknown sport '${d.sport}'"; return null }
        // The key is never derived from an id or a slug: "3" for the NRL is a path, 8370 is the league object's id.
        val leagueKey =
            d.espnLeagueKey?.trim()?.takeIf { it.isNotEmpty() }
                ?: run { violations += "${d.id}: missing espnLeagueKey"; return null }
        if (!KEY_FORMAT.matches(leagueKey)) {
            violations += "${d.id}: espnLeagueKey '$leagueKey' is not a path segment"
            return null
        }
        val feed = enumOf<FeedKind>(d.feed) ?: run { violations += "${d.id}: unknown feed '${d.feed}'"; return null }
        val kind =
            enumOf<FixtureKind>(d.fixtureKind)
                ?: run { violations += "${d.id}: unknown fixtureKind '${d.fixtureKind}'"; return null }
        val broadcast =
            enumOf<BroadcastSource>(d.broadcastSource)
                ?: run { violations += "${d.id}: unknown broadcastSource '${d.broadcastSource}'"; return null }
        val zone =
            runCatching { ZoneId.of(d.zoneFallback) }.getOrNull()
                ?: run { violations += "${d.id}: unknown zone '${d.zoneFallback}'"; return null }
        if (d.guideDays !in 1..14) violations += "${d.id}: guideDays ${d.guideDays} outside 1..14"

        val window = d.seasonWindow?.let { parseRange(d.id, it, "seasonWindow", violations) }
        val breaks = d.breakWindows.mapNotNull { parseRange(d.id, it, "breakWindow", violations) }
        if (window != null) {
            breaks.filter { it.start < window.start || it.endInclusive > window.endInclusive }.forEach {
                warnings += "${d.id}: break $it falls outside the season window"
            }
        }

        val verified = date(d.verifiedOn) ?: run { violations += "${d.id}: bad verifiedOn '${d.verifiedOn}'"; return null }
        val refresh = date(d.refreshAfter) ?: run { violations += "${d.id}: bad refreshAfter '${d.refreshAfter}'"; return null }
        if (refresh <= verified) violations += "${d.id}: refreshAfter must be after verifiedOn"
        if (today > refresh) {
            val stale = "${d.id}: stale since $refresh"
            if (staleIsFatal) violations += stale else warnings += "$stale, seasonState reports UNKNOWN"
        }

        return LeagueEntry(
            id = d.id,
            sport = sport,
            espnLeagueKey = leagueKey,
            competition = d.competition,
            feed = feed,
            fixtureKind = kind,
            zoneId = zone,
            supportsDateRange = d.supportsDateRange,
            guideDays = d.guideDays,
            broadcastSource = broadcast,
            seasonWindow = window,
            breakWindows = breaks,
            verifiedOn = verified,
            refreshAfter = refresh,
        )
    }

    private fun date(raw: String): LocalDate? = runCatching { LocalDate.parse(raw) }.getOrNull()

    /** Letters, digits, dots and dashes: "nfl", "afl", "3", "aus.1", "24271". */
    private val KEY_FORMAT = Regex("^[A-Za-z0-9][A-Za-z0-9._-]*$")

    private fun parseRange(
        id: String,
        parts: List<String>,
        what: String,
        violations: MutableList<String>,
    ): ClosedRange<LocalDate>? {
        if (parts.size != 2) {
            violations += "$id: $what needs two dates, got ${parts.size}"
            return null
        }
        val from = date(parts[0])
        val to = date(parts[1])
        if (from == null || to == null) {
            violations += "$id: bad date in $what $parts"
            return null
        }
        if (to <= from) {
            violations += "$id: $what ends on or before it starts ($from..$to)"
            return null
        }
        return from..to
    }

    private inline fun <reified T : Enum<T>> enumOf(raw: String): T? =
        runCatching { enumValueOf<T>(raw.trim().uppercase(Locale.ROOT)) }.getOrNull()

    @Serializable
    private class LeagueFileDto(val schemaVersion: Int, val leagues: List<LeagueDto>)

    @Serializable
    private class LeagueDto(
        val id: String,
        val sport: String,
        val competition: String,
        val feed: String,
        val fixtureKind: String,
        val espnLeagueKey: String? = null,
        val zoneFallback: String,
        val supportsDateRange: Boolean = false,
        val guideDays: Int = 7,
        val broadcastSource: String = "NONE",
        val seasonWindow: List<String>? = null,
        val breakWindows: List<List<String>> = emptyList(),
        val verifiedOn: String,
        val refreshAfter: String,
    )
}

/**
 * The catalogue as shipped in the APK. Reading before [install] is a bug, not an empty catalogue: a league list
 * that silently loses entries would quietly drop leagues from every screen that polls.
 */
object LeagueConfig {
    private const val ASSET = "leagues.json"

    @Volatile private var installed: List<LeagueEntry>? = null

    val catalog: List<LeagueEntry>
        get() = installed ?: error("LeagueConfig.install() has not run")

    /** Parses and validates the asset at launch. A structural violation throws: the file ships with the app. */
    fun install(context: Context) {
        val raw = context.assets.open(ASSET).bufferedReader().use { it.readText() }
        val loaded = LeagueCatalogLoader.load(raw, staleIsFatal = false).getOrElse { throw it }
        loaded.warnings.forEach { Log.w("LeagueConfig", it) }
        installed = loaded.entries
    }

    /** The leagues the catalogue knows, for a caller that has to work before or without an app context. */
    fun entriesOrEmpty(): List<LeagueEntry> = installed.orEmpty()
}
