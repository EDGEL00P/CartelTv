package com.carteltv.tv.data.espn

import com.carteltv.tv.data.network.HttpSupport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap

/**
 * A real photograph for a game: ESPN's editorial photo of one of its teams, taken from the league's news feed, or
 * else the ground it is played at. The feed tags each article with the teams it is about, so a game finds its
 * picture by team id. Soccer and other feeds that tag no team and photograph no ground have none, and callers fall
 * back to the team marks.
 */
object GamePhotos {
    private class Entry(val atMs: Long, val byTeam: Map<String, String>)

    private val cache = ConcurrentHashMap<String, Entry>()

    /** League path and venue id to the ground's photo; blank where ESPN has none. A ground does not change. */
    private val venues = ConcurrentHashMap<String, String>()

    // One lock per key, so a cold deck asking for twenty games in one league fetches that league's news once.
    private val teamLocks = ConcurrentHashMap<String, Mutex>()
    private val venueLocks = ConcurrentHashMap<String, Mutex>()
    private const val TTL_MS = 20 * 60_000L
    private const val ARTICLES = 50
    private const val BASE_URL = "https://site.api.espn.com/apis/site/v2/sports"
    private const val CORE_URL = "https://sports.core.api.espn.com/v2/sports"

    /** The photo already fetched for [game], with no network, or null. [stills] as in [forGame]. */
    fun cached(game: EspnScoreboardClient.Score, stills: Boolean): String? =
        pick(game, cache[game.leaguePath]?.byTeam.orEmpty())
            ?: venueKey(game)?.let { venues[it] }?.ifEmpty { null }
            ?: game.image.takeIf { stills }

    /**
     * The photo for [game]: the home side's first, then the visitors', then the ground. A broadcast still is the
     * last resort and only where [stills] allows it, because it carries the score in its corner.
     */
    suspend fun forGame(game: EspnScoreboardClient.Score, stills: Boolean): String? {
        game.leaguePath?.let { path -> pick(game, teams(path)) }?.let { return it }
        return venue(game) ?: game.image.takeIf { stills }
    }

    private fun pick(game: EspnScoreboardClient.Score, byTeam: Map<String, String>): String? =
        listOfNotNull(game.idA, game.idB).firstNotNullOfOrNull { byTeam[it] }

    /** "hockey/nhl" and a venue id as the core API names the ground; null for a game it cannot name. */
    private fun venueKey(game: EspnScoreboardClient.Score): String? {
        val id = game.venueId ?: return null
        val league = game.leaguePath?.split('/')?.takeIf { it.size == 2 } ?: return null
        return "${league[0]}/leagues/${league[1]}/venues/$id"
    }

    private suspend fun venue(game: EspnScoreboardClient.Score): String? = withContext(Dispatchers.IO) {
        val key = venueKey(game) ?: return@withContext null
        venues[key]?.let { return@withContext it.ifEmpty { null } }
        venueLocks.getOrPut(key) { Mutex() }.withLock {
            venues[key]?.let { return@withLock it.ifEmpty { null } }
            val photo = try {
                parseVenue(EspnApi.get("$CORE_URL/$key"))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Not remembered: the next game there asks again.
                return@withLock null
            }
            venues[key] = photo.orEmpty()
            photo
        }
    }

    /** The ground's lead photograph, as ESPN's venue record gives it. */
    internal fun parseVenue(json: String): String? =
        (HttpSupport.lenientJson.parseToJsonElement(json).jsonObject["images"] as? JsonArray).orEmpty()
            .firstNotNullOfOrNull { (it as? JsonObject)?.get("href")?.jsonPrimitive?.contentOrNull }

    private suspend fun teams(path: String): Map<String, String> {
        freshTeams(path)?.let { return it }
        return teamLocks.getOrPut(path) { Mutex() }.withLock {
            freshTeams(path) ?: fetchTeams(path)
        }
    }

    private fun freshTeams(path: String): Map<String, String>? =
        cache[path]?.takeIf { System.currentTimeMillis() - it.atMs < TTL_MS }?.byTeam

    private suspend fun fetchTeams(path: String): Map<String, String> = withContext(Dispatchers.IO) {
        val fresh = try {
            parse(EspnApi.get("$BASE_URL/$path/news?limit=$ARTICLES"))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A failed fetch keeps the last good map: a dropped connection must not strip the pictures already on screen.
            return@withContext cache[path]?.byTeam.orEmpty()
        }
        cache[path] = Entry(System.currentTimeMillis(), fresh)
        fresh
    }

    /**
     * Team id to the widest editorial photo of an article about that team, the newest among equals. The photo fills
     * a screen, so video stills, score graphics and square crops are passed over, and so is a round-up that tags
     * half the league: its one picture is of no team in particular.
     */
    internal fun parse(json: String): Map<String, String> {
        val articles = HttpSupport.lenientJson.parseToJsonElement(json).jsonObject["articles"] as? JsonArray ?: return emptyMap()
        val byTeam = LinkedHashMap<String, Pair<String, Int>>()
        for (article in articles) {
            val a = article as? JsonObject ?: continue
            val teams = (a["categories"] as? JsonArray).orEmpty().mapNotNull { category ->
                (category as? JsonObject)
                    ?.takeIf { it["type"]?.jsonPrimitive?.contentOrNull == "team" }
                    ?.get("teamId")?.jsonPrimitive?.contentOrNull
            }.distinct()
            if (teams.isEmpty() || teams.size > MAX_TEAMS) continue
            val (url, width) = (a["images"] as? JsonArray).orEmpty()
                .mapNotNull { image ->
                    val i = image as? JsonObject ?: return@mapNotNull null
                    val w = i["width"]?.jsonPrimitive?.intOrNull ?: 0
                    val h = i["height"]?.jsonPrimitive?.intOrNull ?: 0
                    val src = i["url"]?.jsonPrimitive?.contentOrNull
                    if (src == null || i["type"]?.jsonPrimitive?.contentOrNull != "header" || w < MIN_WIDTH || w <= h) null else src to w
                }.maxByOrNull { it.second }
                ?: continue
            for (team in teams) {
                if (width > (byTeam[team]?.second ?: 0)) byTeam[team] = url to width
            }
        }
        return byTeam.mapValues { it.value.first }
    }

    private const val MIN_WIDTH = 500

    /** A game story is about two teams at most. */
    private const val MAX_TEAMS = 2
}