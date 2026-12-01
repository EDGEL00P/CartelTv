package com.carteltv.tv.data.espn

import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.network.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant

/**
 * Maps ESPN's scoreboard JSON to [EspnScoreboardClient.Score]. The feed is undocumented and varies by sport, so every
 * field is read defensively; one malformed event drops itself, never the whole league.
 */
internal object EspnScoreboardMapper {
    /** The whole `scoreboard` document. Throws if the document is not JSON, so the caller can tell failure from "no games". */
    fun toScores(
        json: String,
        maxEvents: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): List<EspnScoreboardClient.Score> {
        val root = HttpSupport.lenientJson.parseToJsonElement(json).jsonObject
        val events = root["events"]?.jsonArray ?: JsonArray(emptyList())
        val leagueLogo = logoForDark(((root["leagues"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("logos") as? JsonArray)
        return events.take(maxEvents).mapNotNull { ev -> runCatching { toScore(ev, leagueLogo, nowMs) }.getOrNull() }
    }

    /**
     * The league mark drawn for a dark ground: ESPN lists a `"dark"` rel beside the default for marks such as the
     * Premier League lion, whose default ink disappears on the board. Falls back to the first logo.
     */
    fun logoForDark(logos: JsonArray?): String? {
        val all = logos.orEmpty().mapNotNull { it as? JsonObject }
        val dark = all.firstOrNull { logo -> (logo["rel"] as? JsonArray).orEmpty().any { (it as? JsonPrimitive)?.contentOrNull == "dark" } }
        return (dark ?: all.firstOrNull())?.get("href")?.jsonPrimitive?.contentOrNull
    }

    /** ESPN dates are ISO-8601 UTC ("2026-11-22T03:00Z"); epoch ms, 0 when unparseable. */
    fun parseStartMs(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        // ESPN drops the seconds ("...T03:00Z"), which Instant.parse rejects.
        val full = if (raw.length == MINUTE_PRECISION_LENGTH && raw.endsWith("Z")) raw.dropLast(1) + ":00Z" else raw
        return runCatching {
            Instant.parse(full).toEpochMilli()
        }.getOrDefault(0L)
    }

    private const val MINUTE_PRECISION_LENGTH = 17

    private class Side(
        val abbr: String?,
        val logo: String?,
        val score: String?,
        val name: String?,
        val record: String?,
        val color: String?,
        val altColor: String?,
        val id: String?,
    )

    private fun String?.nonBlank() = this?.takeIf { it.isNotBlank() }

    private fun toScore(
        element: JsonElement,
        leagueLogo: String?,
        nowMs: Long,
    ): EspnScoreboardClient.Score? {
        val event = element.jsonObject
        val name = event.str("name") ?: return null
        val status = event["status"] as? JsonObject
        val type = status?.get("type") as? JsonObject
        val detail = type.str("shortDetail") ?: type.str("detail") ?: status.str("displayClock") ?: ""
        val state = type.str("state") ?: ""
        // What the feed says the game is, from its own completion bit and status name rather than `state` alone.
        // A postponed or cancelled game arrives as "post" without ever being completed, and a game whose final
        // whistle has gone can still carry "in" for a poll. A suspended game stays "in": it is stopped, not over.
        val statusName = type.str("name") ?: ""
        val completed = type?.get("completed")?.jsonPrimitive?.booleanOrNull
        val calledOff =
            statusName.endsWith("_POSTPONED") ||
                statusName.endsWith("_CANCELED") ||
                statusName.endsWith("_CANCELLED") ||
                (completed == false && state == "post")
        val final = !calledOff && (completed == true || (completed == null && state == "post"))
        val phase = if (final || calledOff) "post" else state
        // A fight card (UFC, PFL) lists every bout as a competition in running order, so the last is the main event
        // the card is named for; every other event has the one competition.
        val competitions = event["competitions"]?.jsonArray?.mapNotNull { it as? JsonObject }.orEmpty()
        val card =
            competitions.size > 1 &&
                competitions.all { c -> (c["competitors"] as? JsonArray).orEmpty().all { (it as? JsonObject)?.get("athlete") != null } }
        val competition = (if (card) competitions.lastOrNull() else competitions.firstOrNull()) ?: return null
        val competitors = competition["competitors"]?.jsonArray?.mapNotNull { it as? JsonObject } ?: return null
        if (competitors.size < 2) return null
        val fight = competitors.all { it["athlete"] != null && it["team"] == null }
        // A bout can end with neither side marked the winner: a draw, or a no-contest.
        val drawn = final && competitors.none { it["winner"]?.jsonPrimitive?.booleanOrNull == true }
        // Fighters have no home or away: the bill reads "Adesanya vs Magomedov" in their order, left to right.
        val left = if (fight) competitors.minBy { it["order"]?.jsonPrimitive?.intOrNull ?: Int.MAX_VALUE } else null
        val home =
            side(
                left?.let { l ->
                    competitors.first { it !== l }
                } ?: competitors.firstOrNull { it.str("homeAway") == "home" } ?: competitors[0],
                final,
                drawn,
            )
        val away = side(left ?: competitors.firstOrNull { it.str("homeAway") == "away" } ?: competitors[1], final, drawn)

        val broadcasts = competition["broadcasts"] as? JsonArray
        val geoBroadcasts = competition["geoBroadcasts"] as? JsonArray
        val network =
            ((broadcasts?.firstOrNull() as? JsonObject)?.get("names") as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull
                ?: ((geoBroadcasts?.firstOrNull() as? JsonObject)?.get("media") as? JsonObject).str("shortName")
        val networks =
            buildList {
                broadcasts?.forEach { bc ->
                    ((bc as? JsonObject)?.get("names") as? JsonArray)?.forEach { n -> n.jsonPrimitive.contentOrNull?.let(::add) }
                }
                geoBroadcasts?.forEach { bc -> (((bc as? JsonObject)?.get("media")) as? JsonObject).str("shortName")?.let(::add) }
            }.filter { it.isNotBlank() }.distinct()

        val gameImage = gameImage(competition)
        val venue = competition["venue"] as? JsonObject
        val address = venue?.get("address") as? JsonObject
        val location =
            listOfNotNull(address.str("city"), address.str("state") ?: address.str("country"))
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(", ")
                .ifBlank { null }

        return EspnScoreboardClient.Score(
            name,
            detail,
            phase,
            home.logo,
            home.abbr,
            home.score.takeUnless { calledOff },
            away.logo,
            away.abbr,
            away.score.takeUnless { calledOff },
            nameA = home.name,
            nameB = away.name,
            recordA = home.record,
            recordB = away.record,
            startMs = parseStartMs(event.str("date")),
            network = network,
            leagueLogo = leagueLogo,
            networks = networks,
            venue = venue.str("fullName").nonBlank(),
            location = location,
            indoor = venue.str("indoor")?.toBooleanStrictOrNull(),
            period = status?.get("period")?.jsonPrimitive?.intOrNull ?: 0,
            clock = status.str("displayClock").nonBlank().takeIf { phase == "in" },
            shortDetail = type.str("shortDetail").nonBlank(),
            colorA = home.color,
            altColorA = home.altColor,
            colorB = away.color,
            altColorB = away.altColor,
            odds = odds(competition, nowMs),
            idA = home.id,
            idB = away.id,
            image = gameImage,
            eventId = event.str("id"),
            venueId = venue.str("id"),
            situation = (competition["situation"] as? JsonObject)?.takeIf { phase == "in" }?.let(::situation),
            calledOff = calledOff,
            clockSeconds = status?.get("clock")?.jsonPrimitive?.doubleOrNull?.takeIf { phase == "in" },
            notes =
                (competition["notes"] as? JsonArray)
                    ?.mapNotNull { n -> (n as? JsonObject)?.str("headline") }
                    .orEmpty(),
        )
    }

    /**
     * A live play state. Football carries down/distance/red zone; baseball carries count, outs and bases; hockey can
     * carry power play; other sports may only carry possession. Fields are read defensively because ESPN's shape varies.
     */
    private fun situation(s: JsonObject): EspnScoreboardClient.Situation? {
        val down = s["down"]?.jsonPrimitive?.intOrNull
        val possession = s.str("possession").nonBlank()
        val downDistance = s.str("shortDownDistanceText").nonBlank()
        val spot = s.str("possessionText").nonBlank()
        val yardsToEndZone = s["yardsToEndzone"]?.jsonPrimitive?.intOrNull
        val balls = s["balls"]?.jsonPrimitive?.intOrNull
        val strikes = s["strikes"]?.jsonPrimitive?.intOrNull
        val outs = s["outs"]?.jsonPrimitive?.intOrNull
        val onFirst = s.onBase("onFirst")
        val onSecond = s.onBase("onSecond")
        val onThird = s.onBase("onThird")
        val isPowerPlay =
            s["isPowerPlay"]?.jsonPrimitive?.booleanOrNull == true ||
                s["powerPlay"]?.jsonPrimitive?.booleanOrNull == true
        val hasBaseball = balls != null || strikes != null || outs != null || onFirst || onSecond || onThird
        if (down == null && possession == null && downDistance == null && !hasBaseball && !isPowerPlay) return null
        return EspnScoreboardClient.Situation(
            downDistance = downDistance,
            spot = spot,
            yardsToEndZone = yardsToEndZone,
            possession = possession,
            redZone = down in 1..4 && s["isRedZone"]?.jsonPrimitive?.booleanOrNull == true,
            balls = balls,
            strikes = strikes,
            outs = outs,
            onFirst = onFirst,
            onSecond = onSecond,
            onThird = onThird,
            isPowerPlay = isPowerPlay,
        )
    }

    private fun JsonObject.onBase(key: String): Boolean {
        val el = this[key] ?: return false
        val prim = el as? JsonPrimitive ?: return el is JsonObject
        return prim.booleanOrNull == true || prim.intOrNull == 1
    }

    /** A real highlight thumbnail from the event, before the slower league-news photo lookup. */
    private fun gameImage(competition: JsonObject): String? {
        val highlights = competition["highlights"] as? JsonArray
        highlights?.forEach { el ->
            val video = el as? JsonObject ?: return@forEach
            video.str("thumbnail")?.let { return it }
        }
        val headlines = competition["headlines"] as? JsonArray
        headlines?.forEach { el ->
            val headline = el as? JsonObject ?: return@forEach
            val videos = headline["video"] as? JsonArray ?: return@forEach
            videos.forEach { v ->
                (v as? JsonObject)?.str("thumbnail")?.let { return it }
            }
        }
        return null
    }

    /**
     * [final]: a fighter with no score shows the result instead, "W", "L" or "D", once the event is over.
     * [drawn]: no competitor won, which is a draw rather than two losers.
     */
    private fun side(
        competitor: JsonObject,
        final: Boolean,
        drawn: Boolean = false,
    ): Side {
        val team = competitor["team"] as? JsonObject
        val athlete = competitor["athlete"] as? JsonObject
        val abbr = team.str("abbreviation") ?: athlete.str("shortName") ?: athlete.str("displayName")
        val logo =
            team.str("logo")
                ?: (team?.get("logos") as? JsonArray)?.firstOrNull()?.jsonObject.str("href")
                ?: (athlete?.get("headshot") as? JsonObject).str("href")
                ?: (athlete?.get("flag") as? JsonObject).str("href")
        val name = team.str("shortDisplayName") ?: team.str("displayName") ?: athlete.str("displayName")
        val record = ((competitor["records"] as? JsonArray)?.firstOrNull() as? JsonObject).str("summary")
        return Side(
            abbr,
            logo,
            // Cricket appends the batting side's overs and target to its runs: "246 & 112/1 (47.4 ov, target 418)".
            // The whole string is kept: CricketScore reads the overs and the chase out of it, and the display path
            // trims it back to what a bug has room for.
            competitor.str("score").nonBlank()
                ?: competitor["winner"]
                    ?.jsonPrimitive
                    ?.booleanOrNull
                    ?.takeIf { final && athlete != null }
                    ?.let { if (it) "W" else if (drawn) "D" else "L" },
            name,
            record,
            color = team.str("color").nonBlank(),
            altColor = team.str("alternateColor").nonBlank(),
            id = team.str("id"),
        )
    }

    /** A line the book has not touched in half an hour is a stale price, not the market. */
    private const val ODDS_TTL_MS = 30 * 60_000L

    /**
     * The active book's line: "details" is the broadcast-style line ("CIN -6"). Every book may be closed at
     * kickoff or after late news, and a closed or stale line is not a price, so it is not shown at all.
     */
    /**
     * The one active book's line, kept in its parts: the name it trades under, the spread, the total and both
     * prices. A closed or stale book is no line at all, so nothing is shown rather than a price that has moved.
     */
    private fun odds(
        competition: JsonObject,
        nowMs: Long,
    ): EspnScoreboardClient.Odds? {
        val odds = (competition["odds"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
        val book =
            odds.firstOrNull {
                it["active"]?.jsonPrimitive?.booleanOrNull == true && !staleOdds(it, nowMs)
            } ?: return null
        val line =
            EspnScoreboardClient.Odds(
                book = (book["provider"] as? JsonObject).str("name").nonBlank(),
                spread = book.str("details").nonBlank(),
                total = book.str("overUnder").nonBlank()?.let { "O/U $it" },
                homeMoneyLine = (book["homeTeamOdds"] as? JsonObject).str("moneyLine").nonBlank(),
                awayMoneyLine = (book["awayTeamOdds"] as? JsonObject).str("moneyLine").nonBlank(),
            )
        return line.takeUnless { it.book == null && it.line == null && it.homeMoneyLine == null && it.awayMoneyLine == null }
    }

    /** Whether the book has left this line untouched for longer than [ODDS_TTL_MS]; an undated line is taken as it is. */
    private fun staleOdds(
        book: JsonObject,
        nowMs: Long,
    ): Boolean {
        val at = parseStartMs(book.str("lastUpdated"))
        return at > 0L && nowMs - at > ODDS_TTL_MS
    }
}
