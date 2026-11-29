package com.carteltv.tv.data.espn

import com.carteltv.tv.data.network.HttpSupport
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull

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
            parse(HttpSupport.get(URL + date?.let { "?dates=$it" }.orEmpty()), nation)
        } catch (e: kotlinx.coroutines.CancellationException) {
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
         * Pure parse of a scorepanel document, for tests: the senior national sides only ("Australia",
         * "Australia Women"), so A sides and under-19s stay out. Each game keeps its tour's own league path.
         */
        fun parse(json: String, nation: String): List<EspnScoreboardClient.Score> {
            val sides = setOf(nation, "$nation Women")
            val sections = HttpSupport.lenientJson.parseToJsonElement(json).obj()?.get("scores") as? JsonArray ?: return emptyList()
            return sections.mapNotNull { it.obj() }.flatMap { section ->
                val league = (section["leagues"] as? JsonArray)?.firstOrNull()?.obj()
                val leagueId = league?.text("id")
                val events = (section["events"] as? JsonArray).orEmpty().filter { ev -> teams(ev.obj()).any { it in sides } }
                if (events.isEmpty() || leagueId == null) return@flatMap emptyList()
                val board = buildJsonObject {
                    put("leagues", JsonArray(listOfNotNull(league)))
                    put("events", JsonArray(events))
                }
                EspnScoreboardMapper.toScores(board.toString(), MAX_EVENTS).map { it.copy(leaguePath = "cricket/$leagueId") }
            }.take(MAX_EVENTS)
        }

        private fun teams(event: JsonObject?): List<String> =
            ((event?.get("competitions") as? JsonArray)?.firstOrNull()?.obj()?.get("competitors") as? JsonArray).orEmpty()
                .mapNotNull { it.obj()?.get("team")?.obj()?.text("displayName") }

        private fun JsonElement.obj(): JsonObject? = this as? JsonObject

        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    }
}
