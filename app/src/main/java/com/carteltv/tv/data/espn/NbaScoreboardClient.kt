package com.carteltv.tv.data.espn

import com.carteltv.tv.data.network.HttpSupport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant

/**
 * NBA live possession enrichment for `basketball/nba`. ESPN's NBA scoreboard often omits possession; NBA CDN can
 * expose it, and ESPN's per-game summary can expose competitor possession. Parsed defensively and merged by
 * [CompositeScoreboardSource]; failures never hide the ESPN board.
 */
class NbaScoreboardClient : ScoreboardSource {
    override suspend fun scoreboard(
        sportPath: String,
        date: String?,
    ): List<EspnScoreboardClient.Score> = scoreboardOrNull(sportPath, date) ?: emptyList()

    override suspend fun scoreboardOrNull(
        sportPath: String,
        date: String?,
    ): List<EspnScoreboardClient.Score>? {
        if (sportPath != PATH) return emptyList()
        // NBA CDN liveData scoreboard is a "today" feed; avoid polluting dated/historical queries.
        if (date != null) return emptyList()
        return try {
            val cdn = nbaCdn()
            val enriched = espnSummaryEnrichment()
            when {
                cdn.isNullOrEmpty() -> enriched
                enriched.isNullOrEmpty() -> cdn
                else -> mergeBoards(cdn, enriched)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val PATH = "basketball/nba"
        private const val SCOREBOARD_URL = "https://cdn.nba.com/static/json/liveData/scoreboard/todaysScoreboard_00.json"
        private const val ESPN_BASE = "https://site.api.espn.com/apis/site/v2/sports"
        private val summaryGate = Semaphore(4)

        private suspend fun nbaCdn(): List<EspnScoreboardClient.Score>? =
            try {
                parseNbaCdn(
                    HttpSupport.get(
                        SCOREBOARD_URL,
                        headers =
                            mapOf(
                                "User-Agent" to
                                    "Mozilla/5.0 (Linux; Android 11; SHIELD Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
                                "Accept" to "application/json, text/plain, */*",
                                "Referer" to "https://www.nba.com/",
                                "Origin" to "https://www.nba.com",
                            ),
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

        private fun parseNbaCdn(json: String): List<EspnScoreboardClient.Score> {
            val root = HttpSupport.lenientJson.parseToJsonElement(json).jsonObject
            val games = root["scoreboard"]?.jsonObject?.get("games")?.jsonArray ?: return emptyList()
            return games.mapNotNull { g -> runCatching { parseNbaGame(g) }.getOrNull() }
        }

        private fun startMs(raw: String?): Long {
            if (raw.isNullOrBlank()) return 0L
            return runCatching { Instant.parse(raw).toEpochMilli() }.getOrDefault(0L)
        }

        private fun nbaState(status: Int?): String =
            when (status) {
                2 -> "in"
                3 -> "post"
                else -> "pre"
            }

        /** The status text of a game the league has called off; it keeps its scheduled tip-off in this feed. */
        private val CALLED_OFF = setOf("PPD", "CANC")

        private fun parseNbaGame(el: JsonElement): EspnScoreboardClient.Score? {
            val g = el.jsonObject
            val home = g["homeTeam"] as? JsonObject ?: return null
            val away = g["awayTeam"] as? JsonObject ?: return null
            val homeName = home.str("teamName") ?: home.str("teamCity") ?: return null
            val awayName = away.str("teamName") ?: away.str("teamCity") ?: return null
            val statusText = g.str("gameStatusText")?.takeIf { it.isNotBlank() }
            val calledOff = statusText?.uppercase() in CALLED_OFF
            val st = if (calledOff) "post" else nbaState(g["gameStatus"]?.jsonPrimitive?.intOrNull)
            val gameClock = g.str("gameClock")?.takeIf { it.isNotBlank() }
            val period = g["period"]?.jsonPrimitive?.intOrNull ?: 0
            val detail = statusText ?: gameClock.orEmpty()
            val possession = possessionFromNba(g, home, away)
            return EspnScoreboardClient.Score(
                name = "$awayName at $homeName",
                detail = detail,
                state = st,
                logoA = null,
                abbrA = home.str("teamTricode"),
                scoreA = home["score"]?.jsonPrimitive?.contentOrNull?.takeUnless { calledOff },
                logoB = null,
                abbrB = away.str("teamTricode"),
                scoreB = away["score"]?.jsonPrimitive?.contentOrNull?.takeUnless { calledOff },
                nameA = homeName,
                nameB = awayName,
                startMs = startMs(g.str("gameTimeUTC")),
                period = period,
                clock = gameClock,
                shortDetail = statusText,
                leaguePath = PATH,
                situation = possession?.let { EspnScoreboardClient.Situation(possession = it) },
                calledOff = calledOff,
            )
        }

        private fun possessionFromNba(
            g: JsonObject,
            home: JsonObject,
            away: JsonObject,
        ): String? {
            val direct = g.str("possession") ?: g.str("possessionTeamId")
            if (!direct.isNullOrBlank()) return normalizeTeamId(direct, home, away)
            val homePoss =
                home["possession"]?.jsonPrimitive?.booleanOrNull
                    ?: home["hasPossession"]?.jsonPrimitive?.booleanOrNull
            val awayPoss =
                away["possession"]?.jsonPrimitive?.booleanOrNull
                    ?: away["hasPossession"]?.jsonPrimitive?.booleanOrNull
            return when {
                homePoss == true -> side(home)
                awayPoss == true -> side(away)
                else -> null
            }
        }

        /** The league's own team ids are not ESPN's, so a side is named by the tricode both feeds share. */
        private fun side(team: JsonObject): String? = team.str("teamTricode") ?: team.str("teamId")

        private fun normalizeTeamId(
            raw: String,
            home: JsonObject,
            away: JsonObject,
        ): String? =
            when (raw) {
                home.str("teamId"), home.str("teamTricode") -> side(home)
                away.str("teamId"), away.str("teamTricode") -> side(away)
                else -> raw.takeIf { it.isNotBlank() }
            }

        /**
         * Fallback when NBA CDN is unavailable: read ESPN NBA scoreboard and enrich live games with competitor possession
         * from the ESPN summary endpoint. Only live games are enriched to keep requests bounded.
         */
        private suspend fun espnSummaryEnrichment(): List<EspnScoreboardClient.Score>? {
            val body =
                try {
                    HttpSupport.get("$ESPN_BASE/$PATH/scoreboard")
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    return null
                }
            val games = EspnScoreboardMapper.toScores(body, maxEvents = 30).map { it.copy(leaguePath = PATH) }
            if (games.none { it.state == "in" && !it.eventId.isNullOrBlank() }) return games
            return coroutineScope {
                games
                    .map { g ->
                        async {
                            if (g.state == "in" && !g.eventId.isNullOrBlank()) enrichFromSummary(g) else g
                        }
                    }.awaitAll()
            }
        }

        private suspend fun enrichFromSummary(game: EspnScoreboardClient.Score): EspnScoreboardClient.Score {
            val eventId = game.eventId ?: return game
            val possession = summaryPossession(eventId, game) ?: return game
            val situation = (game.situation ?: EspnScoreboardClient.Situation()).copy(possession = possession)
            return game.copy(situation = situation)
        }

        private suspend fun summaryPossession(
            eventId: String,
            game: EspnScoreboardClient.Score,
        ): String? =
            summaryGate.withPermit {
                try {
                    val body = HttpSupport.get("$ESPN_BASE/$PATH/summary?event=$eventId")
                    val root = HttpSupport.lenientJson.parseToJsonElement(body).jsonObject
                    val comp =
                        root["header"]
                            ?.jsonObject
                            ?.get("competitions")
                            ?.jsonArray
                            ?.firstOrNull()
                            ?.jsonObject ?: return@withPermit null
                    val competitors = comp["competitors"]?.jsonArray?.mapNotNull { it as? JsonObject }.orEmpty()
                    val home = competitors.firstOrNull { it.str("homeAway") == "home" } ?: return@withPermit null
                    val away = competitors.firstOrNull { it.str("homeAway") == "away" } ?: return@withPermit null
                    val homePoss = home["possession"]?.jsonPrimitive?.booleanOrNull == true
                    val awayPoss = away["possession"]?.jsonPrimitive?.booleanOrNull == true
                    when {
                        homePoss -> game.idA ?: home.str("id")
                        awayPoss -> game.idB ?: away.str("id")
                        else -> null
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }

        private fun mergeBoards(
            primary: List<EspnScoreboardClient.Score>,
            extra: List<EspnScoreboardClient.Score>,
        ): List<EspnScoreboardClient.Score> {
            val out = primary.toMutableList()
            for (game in extra) {
                val i = out.indexOfFirst { sameGame(it, game) }
                if (i < 0) {
                    out += game
                    continue
                }
                val p = out[i]
                val possession = p.situation?.possession ?: game.situation?.possession
                val situation =
                    when {
                        possession == null -> p.situation ?: game.situation
                        else -> (p.situation ?: game.situation ?: EspnScoreboardClient.Situation()).copy(possession = possession)
                    }
                out[i] =
                    p.copy(situation = situation, eventId = p.eventId ?: game.eventId, idA = p.idA ?: game.idA, idB = p.idB ?: game.idB)
            }
            return out
        }

        private fun sameGame(
            x: EspnScoreboardClient.Score,
            y: EspnScoreboardClient.Score,
        ): Boolean {
            val xa =
                x.nameA
                    ?.lowercase()
                    ?.trim()
                    .orEmpty()
            val xb =
                x.nameB
                    ?.lowercase()
                    ?.trim()
                    .orEmpty()
            val ya =
                y.nameA
                    ?.lowercase()
                    ?.trim()
                    .orEmpty()
            val yb =
                y.nameB
                    ?.lowercase()
                    ?.trim()
                    .orEmpty()
            if (xa.isEmpty() || xb.isEmpty() || xa != ya || xb != yb) return false
            return x.startMs == 0L || y.startMs == 0L || kotlin.math.abs(x.startMs - y.startMs) <= 3 * 60 * 60_000L
        }

        private fun JsonObject?.str(key: String): String? = this?.get(key)?.jsonPrimitive?.contentOrNull
    }
}
