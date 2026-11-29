package com.carteltv.tv.data.espn

import com.carteltv.tv.data.network.HttpSupport
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Professional boxing, from TheSportsDB (its "Boxing" league, 4445), because ESPN has no boxing scoreboard. Each
 * event is one fight night under its headline bout ("Agit Kabayel vs Nelson Hysa"). The feed keeps no running score
 * and rarely a result, so a night is upcoming before its start, under way for [CARD_MS] after it, and over after
 * that unless the feed marks it finished sooner. Checked against the live API, November 2026.
 */
class BoxingClient : ScoreboardSource {
    override suspend fun scoreboard(sportPath: String, date: String?): List<EspnScoreboardClient.Score> =
        scoreboardOrNull(sportPath, date) ?: emptyList()

    /**
     * [date] is an ESPN date (yyyyMMdd, Eastern), which spans two UTC days, and TheSportsDB files events by UTC day:
     * both are asked, and the board keeps the fights inside its own window. Null when either could not be read.
     */
    override suspend fun scoreboardOrNull(sportPath: String, date: String?): List<EspnScoreboardClient.Score>? {
        if (sportPath != BOXING) return emptyList()
        val day = date?.let { LocalDate.parse(it, ESPN_DATE) } ?: LocalDate.now(ZoneOffset.UTC)
        return try {
            listOf(day, day.plusDays(1)).flatMap { d ->
                parse(HttpSupport.get("$URL?d=${d.format(DateTimeFormatter.ISO_LOCAL_DATE)}&l=$LEAGUE_ID"), System.currentTimeMillis())
            }.distinctBy { it.name to it.startMs }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val BOXING = "boxing/thesportsdb"

        /** The paths this client answers; ESPN's scoreboard has no such league and is not asked. */
        val PATHS: Set<String> = setOf(BOXING)

        // TheSportsDB's published free key; the v1 day lookup needs no account.
        private const val URL = "https://www.thesportsdb.com/api/v1/json/123/eventsday.php"
        private const val LEAGUE_ID = "4445"
        private val ESPN_DATE = DateTimeFormatter.BASIC_ISO_DATE

        /** A fight night from first bell to main event: undercards run five to six hours. */
        const val CARD_MS = 6 * 60 * 60_000L

        private val FINISHED = setOf("FT", "AOT", "AET", "MATCH FINISHED", "FINISHED")
        private val VS = Regex("""\s+vs\.?\s+""",RegexOption.IGNORE_CASE)

        /** Pure parse of an eventsday document, for tests: fights that name both boxers and were not postponed. */
        fun parse(json: String, nowMs: Long): List<EspnScoreboardClient.Score> {
            val events = HttpSupport.lenientJson.parseToJsonElement(json) as? JsonObject ?: return emptyList()
            return (events["events"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { ev -> fight(ev, nowMs) } }
        }

        private fun fight(ev: JsonObject, nowMs: Long): EspnScoreboardClient.Score? {
            val name = ev.text("strEvent") ?: return null
            if (ev.text("strPostponed").equals("yes", ignoreCase = true)) return null
            // "Kabayel vs Hysa": the first-named boxer is on the left of the bug, as the bill reads.
            val boxers = name.split(VS).map { it.trim() }.takeIf { it.size == 2 && it.all(String::isNotEmpty) } ?: return null
            val startMs = ev.text("strTimestamp")?.let { raw ->
                runCatching { LocalDateTime.parse(raw).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
            } ?: 0L
            val finished = ev.text("strStatus")?.uppercase()?.trim() in FINISHED
            val state = when {
                finished -> "post"
                startMs <= 0L || nowMs < startMs -> "pre"
                nowMs < startMs + CARD_MS -> "in"
                else -> "post"
            }
            val city = ev.text("strCity")?.substringBefore(',')?.trim()
            return EspnScoreboardClient.Score(
                name = name,
                detail = if (state == "in") "Fight night" else "",
                state = state,
                logoA = null, abbrA = shortName(boxers[1]), scoreA = null,
                logoB = null, abbrB = shortName(boxers[0]), scoreB = null,
                nameA = boxers[1], nameB = boxers[0],
                startMs = startMs,
                leagueLogo = ev.text("strLeagueBadge"),
                venue = ev.text("strVenue"),
                location = listOfNotNull(city, ev.text("strCountry")).filter { it.isNotEmpty() }.distinct().joinToString(", ").ifEmpty { null },
                leaguePath = BOXING,
                image = ev.text("strThumb"),
            )
        }

        /** "Agit Kabayel" is "A. Kabayel", as ESPN shortens a fighter. */
        private fun shortName(full: String): String {
            val parts = full.split(' ').filter { it.isNotEmpty() }
            return if (parts.size < 2) full else "${parts.first().first()}. ${parts.drop(1).joinToString(" ")}"
        }

        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    }
}
