package com.carteltv.tv.data.espn

import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.network.arr
import com.carteltv.tv.data.network.obj
import com.carteltv.tv.data.network.str
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlin.math.roundToInt

/**
 * Tests, ODIs and T20Is that Australia or New Zealand (men or women) play. ESPN files every tour under its own
 * league id ("New Zealand tour of Australia 2026/27" is 24270, "India tour of New Zealand 2026/27" is 24469), so no
 * fixed league path follows a national side. The cricket scorepanel lists every competition on a day, with each
 * section shaped like a scoreboard; this keeps the games the side plays. Checked against the live API, November 2026.
 */
class CricketInternationalsClient : ScoreboardSource {
    override suspend fun scoreboard(sportPath: String, date: String?): List<EspnScoreboardClient.Score> =
        scoreboardOrNull(sportPath, date) ?: emptyList()

    /** An empty list for any other path (nothing to ask), null when the scorepanel could not be read. */
    override suspend fun scoreboardOrNull(sportPath: String, date: String?): List<EspnScoreboardClient.Score>? {
        val nation = NATIONS[sportPath] ?: return emptyList()
        return try {
            parse(EspnApi.get(URL + date?.let { "?dates=$it" }.orEmpty()), nation)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val AUSTRALIA = "cricket/internationals.aus"
        const val NEW_ZEALAND = "cricket/internationals.nz"

        /** The paths this client answers; ESPN's scoreboard has no such league and is not asked. */
        val PATHS: Set<String> get() = NATIONS.keys

        private val NATIONS = mapOf(AUSTRALIA to "Australia", NEW_ZEALAND to "New Zealand")
        private const val URL = "https://site.api.espn.com/apis/site/v2/sports/cricket/scorepanel"
        private const val MAX_EVENTS = 30

        /**
         * Games in a scorepanel document for the senior national sides only ("Australia",
         * "Australia Women"), so A sides and under-19s stay out. Each game keeps its tour's own league path.
         */
        private fun parse(json: String, nation: String): List<EspnScoreboardClient.Score> {
            val sides = setOf(nation, "$nation Women")
            val sections = (HttpSupport.lenientJson.parseToJsonElement(json) as? JsonObject).arr("scores")
            return sections.filterIsInstance<JsonObject>().flatMap { section ->
                val league = section.arr("leagues").firstOrNull() as? JsonObject
                val leagueId = league.str("id")
                val events = section.arr("events").filter { ev -> teams(ev as? JsonObject).any { it in sides } }
                if (events.isEmpty() || leagueId == null) return@flatMap emptyList()
                val board = buildJsonObject {
                    put("leagues", JsonArray(listOfNotNull(league)))
                    put("events", JsonArray(events))
                }
                EspnScoreboardMapper.toScores(board.toString(), MAX_EVENTS).map { it.copy(leaguePath = "cricket/$leagueId") }
            }.take(MAX_EVENTS)
        }

        private fun teams(event: JsonObject?): List<String> =
            (event.arr("competitions").firstOrNull() as? JsonObject).arr("competitors")
                .mapNotNull { (it as? JsonObject).obj("team").str("displayName") }
    }
}

/**
 * A cricket innings as the feed writes it: "161/5 (18/20 ov, target 156)". Runs, wickets, overs and the target are
 * the numbers a scorebug and a closeness rule need. Anything that is not an innings — a plain "5", a tennis set
 * line, a two-innings Test score — parses to null, so the caller keeps the string it was sent.
 */
internal object CricketScore {
    data class Innings(
        val runs: Int,
        /** Wickets down; null when the feed leaves it off. */
        val wickets: Int?,
        /** Overs bowled in the feed's notation: 18.2 is 18 overs and 2 balls. */
        val overs: Double?,
        /** The innings limit of a limited-overs game; null in Tests. */
        val oversMax: Double?,
        /** Runs needed to win, on the side that is chasing; null on the side that batted first. */
        val target: Int?,
    )

    /** The whole innings summary, not a prefix of one: a tennis set line must not read as a cricket score. */
    private val MAIN = Regex("""^(\d+)(?:\s*/\s*(\d+|all\s*out))?(?:d)?$""", RegexOption.IGNORE_CASE)
    private val PARENS = Regex("""\(([^)]*)\)""")
    private val OVERS = Regex("""(\d+(?:\.\d+)?)\s*/\s*(\d+(?:\.\d+)?)\s*ov""", RegexOption.IGNORE_CASE)
    private val TARGET = Regex("""target\s+(\d+)""", RegexOption.IGNORE_CASE)

    fun parse(text: String?): Innings? {
        val trimmed = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val head = trimmed.substringBefore('(').trim()
        val main = MAIN.find(head) ?: return null
        val runs = main.groupValues[1].toIntOrNull() ?: return null
        val wickets =
            when (val down = main.groupValues[2]) {
                "" -> null
                else -> if (down.startsWith("all", ignoreCase = true)) 10 else down.toIntOrNull()
            }
        val inside = PARENS.find(trimmed)?.groupValues?.get(1).orEmpty()
        val overs = OVERS.find(inside)
        return Innings(
            runs = runs,
            wickets = wickets,
            overs = overs?.groupValues?.get(1)?.toDoubleOrNull(),
            oversMax = overs?.groupValues?.get(2)?.toDoubleOrNull(),
            target = TARGET.find(inside)?.groupValues?.get(1)?.toIntOrNull(),
        )
    }

    /** "161/5": the innings as a scorebug has room for, or null when the string is not an innings. */
    fun short(text: String?): String? =
        parse(text)?.let { innings -> innings.wickets?.let { "${innings.runs}/$it" } ?: "${innings.runs}" }

    /**
     * The innings as a bug has room for: "161/5", or "246 & 112/1" when the side has batted twice. The
     * parenthetical — overs, innings limit, target — never reaches the bug; [parse] reads it first.
     */
    fun display(text: String?): String? {
        val head = text?.trim()?.substringBefore('(')?.trim().orEmpty()
        return head.takeIf { it.isNotEmpty() }?.let { short(it) ?: it }
    }

    /** Overs as balls, so 18.2 counts as 110 and not as 18.2 overs of twelve balls. */
    fun balls(overs: Double): Int {
        val whole = overs.toInt()
        return whole * 6 + ((overs - whole) * 10).roundToInt()
    }
}
