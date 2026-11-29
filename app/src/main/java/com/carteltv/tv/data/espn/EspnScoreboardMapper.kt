package com.carteltv.tv.data.espn

import com.carteltv.tv.data.network.HttpSupport
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Maps ESPN's scoreboard JSON to [EspnScoreboardClient.Score]. The feed is undocumented and varies by sport, so every
 * field is read defensively; one malformed event drops itself, never the whole league.
 */
internal object EspnScoreboardMapper {
    /** The whole `scoreboard` document. Throws if the document is not JSON, so the caller can tell failure from "no games". */
    fun toScores(
        json: String,
        maxEvents: Int,
    ): List<EspnScoreboardClient.Score> {
        val root = HttpSupport.lenientJson.parseToJsonElement(json).jsonObject
        val events = root["events"]?.jsonArray ?: JsonArray(emptyList())
        val leagueLogo = logoForDark(((root["leagues"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("logos") as? JsonArray)
        return events.take(maxEvents).mapNotNull { ev -> runCatching { toScore(ev, leagueLogo) }.getOrNull() }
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
            java.time.Instant
                .parse(full)
                .toEpochMilli()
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

    private fun JsonObject?.text(key: String): String? = this?.get(key)?.jsonPrimitive?.contentOrNull

    private fun toScore(
        element: JsonElement,
        leagueLogo: String?,
    ): EspnScoreboardClient.Score? {
        val event = element.jsonObject
        val name = event.text("name") ?: return null
        val status = event["status"] as? JsonObject
        val type = status?.get("type") as? JsonObject
        val detail = type.text("shortDetail") ?: type.text("detail") ?: status.text("displayClock") ?: ""
        val state = type.text("state") ?: ""
        // A fight card (UFC, PFL) lists every bout as a competition in running order, so the last is the main event
        // the card is named for; every other event has the one competition.
        val competitions = event["competitions"]?.jsonArray?.mapNotNull { it as? JsonObject }.orEmpty()
        val card = competitions.size > 1 && competitions.all { c -> (c["competitors"] as? JsonArray).orEmpty().all { (it as? JsonObject)?.get("athlete") != null } }
        val competition = (if (card) competitions.lastOrNull() else competitions.firstOrNull()) ?: return null
        val competitors = competition["competitors"]?.jsonArray?.mapNotNull { it as? JsonObject } ?: return null
        if (competitors.size < 2) return null
        val fight = competitors.all { it["athlete"] != null && it["team"] == null }
        val final = state == "post"
        // Fighters have no home or away: the bill reads "Adesanya vs Magomedov" in their order, left to right.
        val left = if (fight) competitors.minBy { it["order"]?.jsonPrimitive?.intOrNull ?: Int.MAX_VALUE } else null
        val home = side(left?.let { l -> competitors.first { it !== l } } ?: competitors.firstOrNull { it.text("homeAway") == "home" } ?: competitors[0], final)
        val away = side(left ?: competitors.firstOrNull { it.text("homeAway") == "away" } ?: competitors[1], final)

        val broadcasts = competition["broadcasts"] as? JsonArray
        val geoBroadcasts = competition["geoBroadcasts"] as? JsonArray
        val network =
            ((broadcasts?.firstOrNull() as? JsonObject)?.get("names") as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull
                ?: ((geoBroadcasts?.firstOrNull() as? JsonObject)?.get("media") as? JsonObject).text("shortName")
        val networks =
            buildList {
                broadcasts?.forEach { bc ->
                    ((bc as? JsonObject)?.get("names") as? JsonArray)?.forEach { n -> n.jsonPrimitive.contentOrNull?.let(::add) }
                }
                geoBroadcasts?.forEach { bc -> (((bc as? JsonObject)?.get("media")) as? JsonObject).text("shortName")?.let(::add) }
            }.filter { it.isNotBlank() }.distinct()

        val gameImage = gameImage(competition)
        val venue = competition["venue"] as? JsonObject
        val address = venue?.get("address") as? JsonObject
        val location =
            listOfNotNull(address.text("city"), address.text("state") ?: address.text("country"))
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(", ")
                .ifBlank { null }

        return EspnScoreboardClient.Score(
            name,
            detail,
            state,
            home.logo,
            home.abbr,
            home.score,
            away.logo,
            away.abbr,
            away.score,
            nameA = home.name,
            nameB = away.name,
            recordA = home.record,
            recordB = away.record,
            startMs = parseStartMs(event.text("date")),
            network = network,
            leagueLogo = leagueLogo,
            networks = networks,
            venue = venue.text("fullName").nonBlank(),
            location = location,
            indoor = venue.text("indoor")?.toBooleanStrictOrNull(),
            period = status?.get("period")?.jsonPrimitive?.intOrNull ?: 0,
            clock = status.text("displayClock").nonBlank().takeIf { state == "in" },
            shortDetail = type.text("shortDetail").nonBlank(),
            colorA = home.color,
            altColorA = home.altColor,
            colorB = away.color,
            altColorB = away.altColor,
            odds = oddsLine(competition),
            idA = home.id,
            idB = away.id,
            image = gameImage,
            eventId = event.text("id"),
            venueId = venue.text("id"),
        )
    }

    /** A real highlight thumbnail from the event, before the slower league-news photo lookup. */
    private fun gameImage(competition: JsonObject): String? {
        val highlights = competition["highlights"] as? JsonArray
        highlights?.forEach { el ->
            val video = el as? JsonObject ?: return@forEach
            video.text("thumbnail")?.let { return it }
        }
        val headlines = competition["headlines"] as? JsonArray
        headlines?.forEach { el ->
            val headline = el as? JsonObject ?: return@forEach
            val videos = headline["video"] as? JsonArray ?: return@forEach
            videos.forEach { v ->
                (v as? JsonObject)?.text("thumbnail")?.let { return it }
            }
        }
        return null
    }

    /** [final]: a fighter with no score shows the result instead, "W" or "L", once the event is over. */
    private fun side(competitor: JsonObject, final: Boolean): Side {
        val team = competitor["team"] as? JsonObject
        val athlete = competitor["athlete"] as? JsonObject
        val abbr = team.text("abbreviation") ?: athlete.text("shortName") ?: athlete.text("displayName")
        val logo =
            team.text("logo")
                ?: (team?.get("logos") as? JsonArray)?.firstOrNull()?.jsonObject.text("href")
                ?: (athlete?.get("headshot") as? JsonObject).text("href")
                ?: (athlete?.get("flag") as? JsonObject).text("href")
        val name = team.text("shortDisplayName") ?: team.text("displayName") ?: athlete.text("displayName")
        val record = ((competitor["records"] as? JsonArray)?.firstOrNull() as? JsonObject).text("summary")
        return Side(
            abbr,
            logo,
            competitor.text("score").nonBlank()
                ?: competitor["winner"]?.jsonPrimitive?.booleanOrNull?.takeIf { final && athlete != null }?.let { if (it) "W" else "L" },
            name,
            record,
            color = team.text("color").nonBlank(),
            altColor = team.text("alternateColor").nonBlank(),
            id = team.text("id"),
        )
    }

    /** The first odds entry is the priority book; "details" is the broadcast-style line ("CIN -6"). */
    private fun oddsLine(competition: JsonObject): String? {
        val odds = (competition["odds"] as? JsonArray)?.firstOrNull() as? JsonObject
        return buildList {
            odds.text("details").nonBlank()?.let(::add)
            odds.text("overUnder").nonBlank()?.let { add("O/U $it") }
        }.joinToString(" \u00b7 ").ifBlank { null }
    }
}
