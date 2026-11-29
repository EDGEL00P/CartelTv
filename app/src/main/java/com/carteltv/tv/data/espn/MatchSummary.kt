package com.carteltv.tv.data.espn

import com.carteltv.tv.data.network.HttpSupport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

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
) {
    data class Period(val away: String, val home: String)

    data class Stat(val label: String, val away: String, val home: String)

    data class Player(val number: String, val name: String, val position: String, val starter: Boolean)

    /** [awaySide] is null for a moment that belongs to neither team, such as half time. */
    data class Event(val time: String, val awaySide: Boolean?, val title: String, val detail: String)

    companion object {
        private const val BASE_URL = "https://site.api.espn.com/apis/site/v2/sports"

        /** Null when the request or the document failed. */
        suspend fun load(
            leaguePath: String,
            eventId: String,
        ): MatchSummary? =
            try {
                val body = HttpSupport.get("$BASE_URL/$leaguePath/summary?event=$eventId")
                withContext(Dispatchers.Default) { parse(body) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

        fun parse(json: String): MatchSummary {
            val root = HttpSupport.lenientJson.parseToJsonElement(json) as JsonObject
            val competitors =
                root.obj("header").list("competitions").firstOrNull().list("competitors")
            val away = competitors.firstOrNull { it.text("homeAway") == "away" }
            val home = competitors.firstOrNull { it.text("homeAway") == "home" }
            // The header names the team by id at the top level; plays and stats refer to it the same way.
            val awayId = away.text("id")
            val homeId = home.text("id")
            val awayLines = away.list("linescores")
            val homeLines = home.list("linescores")
            val periods =
                (0 until maxOf(awayLines.size, homeLines.size)).map { i ->
                    Period(
                        awayLines.getOrNull(i).text("displayValue") ?: "–",
                        homeLines.getOrNull(i).text("displayValue") ?: "–",
                    )
                }
            return MatchSummary(
                periods = periods,
                stats = stats(root),
                away = players(root, "away", awayId),
                home = players(root, "home", homeId),
                events = events(root, awayId, homeId),
            )
        }

        private val SOCCER_ORDER =
            listOf("possessionPct", "totalShots", "shotsOnTarget", "wonCorners", "saves", "foulsCommitted", "offsides", "yellowCards", "redCards")

        /** Baseball publishes well over a hundred figures; these are the ones on a line score. */
        private val BATTING = listOf("runs", "hits", "homeRuns", "RBIs", "walks", "strikeouts", "stolenBases")

        private const val MAX_GROUP = 30

        private class Figure(val name: String, val label: String, val value: String)

        private fun figures(team: JsonObject?): List<Figure> =
            team.list("statistics").flatMap { entry ->
                val group = entry.list("stats")
                val items =
                    when {
                        group.isEmpty() -> listOf(entry)
                        entry.text("name") == "batting" -> group.filter { it.text("name") in BATTING }
                        group.size <= MAX_GROUP && entry.text("name") != "fielding" -> group
                        else -> emptyList()
                    }
                items.mapNotNull { item ->
                    val name = item.text("name") ?: return@mapNotNull null
                    val value = item.text("displayValue") ?: return@mapNotNull null
                    val label = item.text("label") ?: item.text("displayName") ?: return@mapNotNull null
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
            val away = figures(teams.firstOrNull { it.text("homeAway") == "away" })
            val home = figures(teams.firstOrNull { it.text("homeAway") == "home" }).associateBy { it.name }
            return away
                .distinctBy { it.name }
                .sortedBy { SOCCER_ORDER.indexOf(it.name).takeIf { i -> i >= 0 } ?: SOCCER_ORDER.size }
                .mapNotNull { a -> home[a.name]?.let { h -> Stat(a.label, a.value, h.value) } }
        }

        private fun player(
            entry: JsonObject,
            number: String?,
        ): Player? {
            val athlete = entry.obj("athlete")
            val name = athlete.text("displayName") ?: return null
            val position = entry.obj("position") ?: athlete.obj("position")
            return Player(
                number ?: athlete.text("jersey").orEmpty(),
                name,
                position.text("abbreviation").orEmpty(),
                entry.text("starter") == "true",
            )
        }

        private fun players(
            root: JsonObject,
            side: String,
            teamId: String?,
        ): List<Player> {
            val roster = root.list("rosters").firstOrNull { it.text("homeAway") == side }.list("roster")
            val listed = roster.mapNotNull { player(it, it.text("jersey")) }
            // Rugby league and AFL flag no starters: show the whole squad as named, in shirt order.
            if (listed.isNotEmpty()) {
                return if (listed.any { it.starter }) {
                    listed.sortedByDescending { it.starter }
                } else {
                    listed.map { it.copy(starter = true) }.sortedBy { it.number.toIntOrNull() ?: Int.MAX_VALUE }
                }
            }
            // Basketball has no roster block; its box score marks who started.
            val box = root.obj("boxscore").list("players").firstOrNull { it.obj("team").text("id") == teamId }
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
                        plays.filter { it.text("scoringPlay") == "true" }.ifEmpty {
                            plays.takeIf { it.size <= MAX_UNFLAGGED_PLAYS && it.all { p -> p.obj("team") != null } }.orEmpty()
                        }
                    }
                }
            return source
                .mapNotNull { play ->
                    // Baseball types every scoring play the same, which says nothing; its sentence is the title.
                    val kind = play.obj("type").text("text")?.takeIf { it != "Play Result" }
                    val text = play.text("text") ?: play.text("shortText")
                    val title = kind ?: text ?: return@mapNotNull null
                    val teamId = play.obj("team").text("id")
                    val period = play.obj("period")
                    val time =
                        play.obj("clock").text("displayValue")?.takeIf { it.isNotBlank() }
                            ?: period.text("displayValue").orEmpty()
                    val periodName = period.text("displayValue") ?: period.text("number")?.let { "Q$it" }
                    val score =
                        play.text("awayScore")?.let { a -> play.text("homeScore")?.let { h -> "$a–$h" } }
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

        private fun JsonObject?.obj(key: String): JsonObject? = this?.get(key) as? JsonObject

        private fun JsonObject?.list(key: String): List<JsonObject> = (this?.get(key) as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()

        private fun JsonObject?.text(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull
    }
}
