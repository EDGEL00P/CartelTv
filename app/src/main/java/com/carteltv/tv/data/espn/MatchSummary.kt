package com.carteltv.tv.data.espn

import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.network.arr
import com.carteltv.tv.data.network.obj
import com.carteltv.tv.data.network.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * What ESPN's per-game summary knows beyond the scoreboard. Sports and leagues differ in what they publish, so
 * every part may be empty; the match centre only offers the parts that are not.
 */
data class MatchSummary(
    val periods: List<Period> = emptyList(),
    val stats: List<Stat> = emptyList(),
    val away: List<Player> = emptyList(),
    val home: List<Player> = emptyList(),
    /** Newest first. */
    val events: List<Event> = emptyList(),
    /** Per-team injury lists; empty when none published. */
    val injuries: List<Injury> = emptyList(),
    /** Top performers by category (points, rebounds, assists, etc.). */
    val leaders: List<Leader> = emptyList(),
    /** Game info: venue, attendance, officials. */
    val gameInfo: GameInfo? = null,
    /** Win probability timeline; newest last. */
    val winProbability: List<WinProb> = emptyList(),
    /** ESPN's own pre-match projection, when the feed publishes one. */
    val prediction: Prediction? = null,
    /** Season series summary ("GS leads series 2-1"). */
    val seasonSeries: String? = null,
    /** Broadcast networks. */
    val broadcasts: List<String> = emptyList(),
    /** Odds/pickcenter line. */
    val odds: String? = null,
    /** News headline from the summary, if any. */
    val newsHeadline: String? = null,
) {
    data class Injury(
        val team: String,
        val player: String,
        val position: String,
        val status: String,
        val detail: String,
    )

    data class Leader(
        val category: String,
        val player: String,
        val value: String,
        val displayValue: String,
    )

    data class WinProb(
        val homeWinPercentage: Double,
        val playId: String,
    )

    /** The home side's chance before the first play, and what the model calls itself ("ESPN BPI"). */
    data class Prediction(
        val homeWinPercentage: Double,
        val model: String?,
    )

    data class GameInfo(
        val venue: String?,
        val attendance: Int?,
        val officials: List<String>,
    )

    data class Period(
        val away: String,
        val home: String,
    )

    data class Stat(
        val label: String,
        val away: String,
        val home: String,
    )

    data class Player(
        val number: String,
        val name: String,
        val position: String,
        val starter: Boolean,
    )

    /** [awaySide] is null for a moment that belongs to neither team, such as half time. */
    data class Event(
        val time: String,
        val awaySide: Boolean?,
        val title: String,
        val detail: String,
    )

    companion object {
        private const val BASE_URL = "https://site.api.espn.com/apis/site/v2/sports"

        /** Null when the request or the document failed. */
        suspend fun load(
            leaguePath: String,
            eventId: String,
        ): MatchSummary? =
            try {
                val body = EspnApi.get("$BASE_URL/$leaguePath/summary?event=$eventId")
                withContext(Dispatchers.Default) { parse(body) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

        fun parse(json: String): MatchSummary {
            val root = HttpSupport.lenientJson.parseToJsonElement(json) as JsonObject
            val competitors =
                root
                    .obj("header")
                    .list("competitions")
                    .firstOrNull()
                    .list("competitors")
            val away = competitors.firstOrNull { it.str("homeAway") == "away" }
            val home = competitors.firstOrNull { it.str("homeAway") == "home" }
            // The header names the team by id at the top level; plays and stats refer to it the same way.
            val awayId = away.str("id")
            val homeId = home.str("id")
            val awayLines = away.list("linescores")
            val homeLines = home.list("linescores")
            val periods =
                (0 until maxOf(awayLines.size, homeLines.size)).map { i ->
                    Period(
                        awayLines.getOrNull(i).str("displayValue") ?: "–",
                        homeLines.getOrNull(i).str("displayValue") ?: "–",
                    )
                }
            return MatchSummary(
                periods = periods,
                stats = stats(root),
                away = players(root, "away", awayId),
                home = players(root, "home", homeId),
                events = events(root, awayId, homeId),
                injuries = injuries(root),
                leaders = leaders(root),
                gameInfo = gameInfo(root),
                winProbability = winProbability(root),
                prediction = prediction(root),
                seasonSeries = seasonSeries(root),
                broadcasts = broadcasts(root),
                odds = odds(root),
                newsHeadline = newsHeadline(root),
            )
        }

        private val SOCCER_ORDER =
            listOf(
                "possessionPct",
                "totalShots",
                "shotsOnTarget",
                "wonCorners",
                "saves",
                "foulsCommitted",
                "offsides",
                "yellowCards",
                "redCards",
            )

        /** Baseball publishes well over a hundred figures; these are the ones on a line score. */
        private val BATTING = listOf("runs", "hits", "homeRuns", "RBIs", "walks", "strikeouts", "stolenBases")

        private const val MAX_GROUP = 30

        private class Figure(
            val name: String,
            val label: String,
            val value: String,
        )

        private fun figures(team: JsonObject?): List<Figure> =
            team.list("statistics").flatMap { entry ->
                val group = entry.list("stats")
                val items =
                    when {
                        group.isEmpty() -> listOf(entry)
                        entry.str("name") == "batting" -> group.filter { it.str("name") in BATTING }
                        group.size <= MAX_GROUP && entry.str("name") != "fielding" -> group
                        else -> emptyList()
                    }
                items.mapNotNull { item ->
                    val name = item.str("name") ?: return@mapNotNull null
                    val value = item.str("displayValue") ?: return@mapNotNull null
                    val label = item.str("label") ?: item.str("displayName") ?: return@mapNotNull null
                    // Soccer's other percentages are fractions rounded to one place, too coarse to show.
                    if (name.endsWith("Pct") && (value.toDoubleOrNull() ?: 2.0) <= 1.0 && name != "possessionPct") return@mapNotNull null
                    Figure(name, sentenceCase(label), if (name == "possessionPct") "$value%" else value)
                }
            }

        /** Soccer's labels arrive in capitals; short ones such as "FG" are abbreviations and stay. */
        private fun sentenceCase(label: String): String =
            if (label == label.uppercase() && label.split(' ').any { it.length > 3 }) {
                label.lowercase().replaceFirstChar { it.uppercase() }
            } else {
                label
            }

        private fun stats(root: JsonObject): List<Stat> {
            val teams = root.obj("boxscore").list("teams")
            val away = figures(teams.firstOrNull { it.str("homeAway") == "away" })
            val home = figures(teams.firstOrNull { it.str("homeAway") == "home" }).associateBy { it.name }
            return away
                .distinctBy { it.name }
                .sortedBy { SOCCER_ORDER.indexOf(it.name).takeIf { i -> i >= 0 } ?: SOCCER_ORDER.size }
                .mapNotNull { a -> home[a.name]?.let { h -> Stat(a.label, a.value, h.value) } }
        }

        /** Per-team injury lists; empty when the feed publishes none. */
        private fun injuries(root: JsonObject): List<Injury> =
            root.list("injuries").flatMap { entry ->
                val team = entry.obj("team").str("displayName").orEmpty()
                entry.list("injuries").mapNotNull { inj ->
                    val athlete = inj.obj("athlete")
                    val name = athlete.str("displayName") ?: return@mapNotNull null
                    val position = athlete.obj("position").str("abbreviation").orEmpty()
                    val status = inj.obj("status").str("abbreviation").orEmpty()
                    val detail = inj.str("details").orEmpty().ifBlank { inj.str("longComment").orEmpty() }
                    Injury(team = team, player = name, position = position, status = status, detail = detail)
                }
            }

        /** Top performers by category (points, rebounds, assists, etc.). */
        private fun leaders(root: JsonObject): List<Leader> =
            root.list("leaders").flatMap { entry ->
                val category = entry.str("name") ?: entry.str("displayName") ?: ""
                entry.list("leaders").mapNotNull { l ->
                    val athlete = l.obj("athlete")
                    val name = athlete.str("shortName") ?: athlete.str("displayName") ?: return@mapNotNull null
                    val value = l.str("displayValue").orEmpty()
                    val main = l.obj("mainStat").str("label").orEmpty()
                    Leader(category = category, player = name, value = l.str("value").orEmpty(), displayValue = value.ifBlank { main })
                }
            }

        /** Venue, attendance, and officials from the game info block. */
        private fun gameInfo(root: JsonObject): GameInfo? {
            val info = root.obj("gameInfo") ?: return null
            val venue = info.obj("venue")
            val venueName = venue.str("fullName").nonBlank() ?: venue.str("shortName").nonBlank()
            val attendance = info["attendance"]?.jsonPrimitive?.intOrNull
            val officials =
                info.list("officials").mapNotNull { it.str("fullName") ?: it.str("displayName") }
            if (venueName == null && attendance == null && officials.isEmpty()) return null
            return GameInfo(venue = venueName, attendance = attendance, officials = officials)
        }

        /** Win probability timeline, one entry per play. */
        private fun winProbability(root: JsonObject): List<WinProb> =
            root.list("winprobability").mapNotNull { wp ->
                val pct = wp["homeWinPercentage"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                WinProb(homeWinPercentage = pct, playId = wp.str("playId").orEmpty())
            }

        /**
         * ESPN's pre-match projection. `gameProjection` arrives as a percentage string ("62.3"), so the sign and
         * any padding are dropped before it is read; a value outside 0-100 is not a percentage and is ignored.
         */
        private fun prediction(root: JsonObject): Prediction? {
            val predictor = root["predictor"] as? JsonObject ?: return null
            val home = predictor["homeTeam"] as? JsonObject ?: return null
            val chance = home.str("gameProjection")?.removeSuffix("%")?.trim()?.toDoubleOrNull() ?: return null
            if (chance !in 0.0..100.0) return null
            return Prediction(homeWinPercentage = chance, model = predictor.str("header").nonBlank())
        }

        /** Season series summary ("GS leads series 2-1"). */
        private fun seasonSeries(root: JsonObject): String? {
            val series = root.list("seasonseries").firstOrNull() ?: return null
            return series.str("summary").nonBlank() ?: series.str("shortSummary").nonBlank()
        }

        /** Broadcast networks from the summary. */
        private fun broadcasts(root: JsonObject): List<String> =
            root
                .list("broadcasts")
                .flatMap { b ->
                    (b["names"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                }.filter { it.isNotBlank() }
                .distinct()

        /** Odds/pickcenter line. */
        private fun odds(root: JsonObject): String? {
            val pick = root.list("pickcenter").firstOrNull()
            val odds = root.list("odds").firstOrNull()
            val src = pick ?: odds ?: return null
            return buildList {
                src.str("details").nonBlank()?.let(::add)
                src.str("overUnder").nonBlank()?.let { add("O/U $it") }
                src.str("spread").nonBlank()?.let { add("Spread $it") }
            }.joinToString(" · ").ifBlank { null }
        }

        /** News headline from the summary article block. */
        private fun newsHeadline(root: JsonObject): String? =
            root.obj("article").str("headline").nonBlank()
                ?: root.obj("news").str("header").nonBlank()

        /** Returns this string if it is not blank, null otherwise. */
        private fun String?.nonBlank(): String? = this?.takeIf { it.isNotBlank() }

        private fun player(
            entry: JsonObject,
            number: String?,
        ): Player? {
            val athlete = entry.obj("athlete")
            val name = athlete.str("displayName") ?: return null
            val position = entry.obj("position") ?: athlete.obj("position")
            return Player(
                number ?: athlete.str("jersey").orEmpty(),
                name,
                position.str("abbreviation").orEmpty(),
                entry.str("starter") == "true",
            )
        }

        private fun players(
            root: JsonObject,
            side: String,
            teamId: String?,
        ): List<Player> {
            val roster = root.list("rosters").firstOrNull { it.str("homeAway") == side }.list("roster")
            val listed = roster.mapNotNull { player(it, it.str("jersey")) }
            // Rugby league and AFL flag no starters: show the whole squad as named, in shirt order.
            if (listed.isNotEmpty()) {
                return if (listed.any { it.starter }) {
                    listed.sortedByDescending { it.starter }
                } else {
                    listed.map { it.copy(starter = true) }.sortedBy { it.number.toIntOrNull() ?: Int.MAX_VALUE }
                }
            }
            // Basketball has no roster block; its box score marks who started.
            val box = root.obj("boxscore").list("players").firstOrNull { it.obj("team").str("id") == teamId }
            return box
                .list("statistics")
                .flatMap { it.list("athletes") }
                .filter { "starter" in it }
                .mapNotNull { player(it, null) }
                .distinctBy { it.name }
                .sortedByDescending { it.starter }
        }

        private const val MAX_UNFLAGGED_PLAYS = 150

        private fun events(
            root: JsonObject,
            awayId: String?,
            homeId: String?,
        ): List<Event> {
            val plays = root.list("plays")
            // Soccer names its key moments, football its scoring plays; the rest flag scoring plays in the full list.
            // AFL flags nothing but lists only scores, short enough to show whole.
            val source =
                root.list("keyEvents").ifEmpty {
                    root.list("scoringPlays").ifEmpty {
                        plays.filter { it.str("scoringPlay") == "true" }.ifEmpty {
                            plays.takeIf { it.size <= MAX_UNFLAGGED_PLAYS && it.all { p -> p.obj("team") != null } }.orEmpty()
                        }
                    }
                }
            return source
                .mapNotNull { play ->
                    // Baseball types every scoring play the same, which says nothing; its sentence is the title.
                    val kind = play.obj("type").str("text")?.takeIf { it != "Play Result" }
                    val text = play.str("text") ?: play.str("shortText")
                    val title = kind ?: text ?: return@mapNotNull null
                    val teamId = play.obj("team").str("id")
                    val period = play.obj("period")
                    val time =
                        play.obj("clock").str("displayValue")?.takeIf { it.isNotBlank() }
                            ?: period.str("displayValue").orEmpty()
                    val periodName = period.str("displayValue") ?: period.str("number")?.let { "Q$it" }
                    val score =
                        play.str("awayScore")?.let { a -> play.str("homeScore")?.let { h -> "$a–$h" } }
                    Event(
                        time = listOfNotNull(periodName.takeIf { score != null && it != time }, time.ifBlank { null }).joinToString(" "),
                        awaySide =
                            when (teamId) {
                                null -> null
                                awayId -> true
                                homeId -> false
                                else -> null
                            },
                        title = title,
                        detail = listOfNotNull(text?.takeIf { it != title }, score).joinToString(" · "),
                    )
                }.asReversed()
        }

        private fun JsonObject?.list(key: String): List<JsonObject> = arr(key).filterIsInstance<JsonObject>()
    }
}
