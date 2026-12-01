// Derived from NuvioPlusIPTV app/src/main/java/com/nuvio/tv/livetv/sports/SportsStandings.kt
// (https://github.com/homelessbrian/NuvioPlusIPTV), GPL-3.0. See NOTICE.
package com.carteltv.tv.data.espn

import android.os.SystemClock
import androidx.annotation.StringRes
import com.carteltv.tv.R
import com.carteltv.tv.data.network.HttpSupport
import com.carteltv.tv.data.network.arr
import com.carteltv.tv.data.network.num
import com.carteltv.tv.data.network.obj
import com.carteltv.tv.data.network.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** A league's table as ESPN publishes it: one group per table the feed splits it into (a conference, a group). */
data class LeagueStandings(
    val columns: List<Column>,
    val groups: List<Group>,
) {
    /** A figure the table shows, read from the first of [stats] the feed fills in. */
    enum class Column(
        @StringRes val label: Int,
        val stats: List<String>,
    ) {
        PLAYED(R.string.standings_played, listOf("gamesPlayed")),
        WON(R.string.standings_won, listOf("wins", "gamesWon")),
        DRAWN(R.string.standings_drawn, listOf("ties", "gamesDrawn")),
        TIED(R.string.standings_tied, listOf("ties")),
        LOST(R.string.standings_lost, listOf("losses", "gamesLost")),
        OVERTIME_LOST(R.string.standings_overtime_lost, listOf("otLosses")),
        PERCENT(R.string.standings_percent, listOf("winPercent")),
        BEHIND(R.string.standings_behind, listOf("gamesBehind")),
        DIFFERENCE(R.string.standings_difference, listOf("pointDifferential", "pointsDifference")),
        POINTS(R.string.standings_points, listOf("points")),
        STREAK(R.string.standings_streak, listOf("streak")),
    }

    data class Group(
        val name: String,
        val rows: List<Row>,
    )

    data class Row(
        val teamId: String,
        val name: String,
        val abbr: String,
        val logo: String?,
        val place: Int,
        val values: Map<Column, String>,
    )

    /** The groups any of [teamIds] is in, in the feed's order. */
    fun groupsWith(teamIds: Set<String>): List<Group> = groups.filter { g -> g.rows.any { it.teamId in teamIds } }

    /** How a sport keeps its table: points earned, or a win-loss record ranked by percentage. */
    private enum class Kind(
        val columns: List<Column>,
    ) {
        TABLE(listOf(Column.PLAYED, Column.WON, Column.DRAWN, Column.LOST, Column.DIFFERENCE, Column.POINTS)),
        HOCKEY(listOf(Column.PLAYED, Column.WON, Column.LOST, Column.OVERTIME_LOST, Column.POINTS, Column.STREAK)),
        RECORD(listOf(Column.WON, Column.LOST, Column.TIED, Column.PERCENT, Column.BEHIND, Column.STREAK)),
    }

    companion object {
        private const val BASE_URL = "https://site.api.espn.com/apis/v2/sports"

        /** A table changes once a game ends, not while it is watched: one fetch an hour per league is enough. */
        private const val LIFETIME_MS = 60 * 60_000L

        /** Keyed by league path, so it holds at most one table per league in the catalogue. Failures are not kept. */
        private val held = ConcurrentHashMap<String, Pair<Long, LeagueStandings>>()

        /** One lock per league, so two match centres opening at once fetch a table once. */
        private val locks = ConcurrentHashMap<String, Mutex>()

        /** Drops a cached table: a result moved, so the one built from it is out of date. */
        fun invalidate(path: String) {
            held.remove(path)
        }

        /** Null when the league has no table, or the request or the document failed. */
        suspend fun load(path: String): LeagueStandings? {
            fresh(path)?.let { return it }
            return locks.getOrPut(path) { Mutex() }.withLock {
                fresh(path) ?: fetch(path)
            }
        }

        private fun fresh(path: String): LeagueStandings? =
            held[path]?.takeIf { SystemClock.elapsedRealtime() - it.first < LIFETIME_MS }?.second

        private suspend fun fetch(path: String): LeagueStandings? =
            try {
                val body = EspnApi.get("$BASE_URL/$path/standings")
                withContext(Dispatchers.Default) { parse(path, body) }
                    ?.also { held[path] = SystemClock.elapsedRealtime() to it }
            } catch (_: IOException) {
                null
            } catch (_: SerializationException) {
                null
            }

        fun parse(
            path: String,
            json: String,
        ): LeagueStandings? {
            val root = HttpSupport.lenientJson.parseToJsonElement(json) as? JsonObject ?: return null
            val kind =
                when (path.substringBefore('/')) {
                    "soccer", "rugby", "rugby-league", "australian-football" -> Kind.TABLE
                    "hockey" -> Kind.HOCKEY
                    else -> Kind.RECORD
                }
            val groups =
                leaves(root).mapNotNull { node ->
                    val rows = ordered(node.obj("standings").list("entries").mapNotNull { row(it, kind) })
                    val name = node.str("name") ?: node.str("abbreviation") ?: return@mapNotNull null
                    rows.takeIf { it.isNotEmpty() }?.let { Group(name, it) }
                }
            if (groups.isEmpty()) return null
            val rows = groups.flatMap { it.rows }
            // A column no row fills is left out; so is ties in a record table until someone has one.
            val columns =
                kind.columns.filter { c ->
                    rows.any { r -> r.values[c]?.let { c != Column.TIED || it != "0" } == true }
                }
            return LeagueStandings(columns, groups)
        }

        /** The nodes that carry a table. Conferences hold their divisions as children; a table is a node with entries. */
        private fun leaves(node: JsonObject): List<JsonObject> {
            val own = if (node.obj("standings").list("entries").isNotEmpty()) listOf(node) else emptyList()
            return own + node.list("children").flatMap(::leaves)
        }

        /** Places as the feed ranks them; else by playoff seed, since US conferences come worst first; else as given. */
        private fun ordered(rows: List<Pair<Row, Int?>>): List<Row> {
            val sorted =
                when {
                    rows.all { it.first.place > 0 } -> rows.sortedBy { it.first.place }
                    rows.all { it.second != null } -> rows.sortedBy { it.second }
                    else -> rows
                }
            return sorted.mapIndexed { i, (r, _) -> if (r.place > 0) r else r.copy(place = i + 1) }
        }

        /** One team's row and its playoff seed. */
        private fun row(
            entry: JsonObject,
            kind: Kind,
        ): Pair<Row, Int?>? {
            val team = entry.obj("team") ?: return null
            val id = team.str("id") ?: return null
            val name = team.str("shortDisplayName") ?: team.str("displayName") ?: return null
            // College feeds repeat each figure for home, away and conference games under the same name; the first is
            // the team's overall one.
            val stats = entry.list("stats").filter { it.str("name") != null }.distinctBy { it.str("name") }
            val byName = stats.associateBy { it.str("name") }
            val values = HashMap<Column, String>()
            for (c in kind.columns) {
                c.stats.firstNotNullOfOrNull { byName[it].str("displayValue") }?.let { values[c] = if (it == "-") "–" else it }
            }
            if (kind == Kind.RECORD) fillFromRecord(values, stats.firstOrNull { it.str("type") == "total" })
            return Row(
                teamId = id,
                name = name,
                abbr = team.str("abbreviation") ?: name.take(3).uppercase(Locale.ROOT),
                logo = team.list("logos").firstOrNull().str("href"),
                place = byName["rank"].num("value")?.toInt() ?: 0,
                values = values,
            ) to byName["playoffSeed"].num("value")?.toInt()?.takeIf { it > 0 }
        }

        /** College football gives only the overall record ("9-1"): wins, losses, ties and the percentage come from it. */
        private fun fillFromRecord(
            values: MutableMap<Column, String>,
            total: JsonObject?,
        ) {
            val parts = (total.str("summary") ?: total.str("displayValue"))?.split('-') ?: return
            val counts = parts.mapNotNull { it.trim().toIntOrNull() }
            if (counts.size != parts.size || counts.size !in 2..3) return
            val won = counts[0]
            val lost = counts[1]
            val tied = counts.getOrElse(2) { 0 }
            values.getOrPut(Column.WON) { won.toString() }
            values.getOrPut(Column.LOST) { lost.toString() }
            if (counts.size == 3) values.getOrPut(Column.TIED) { tied.toString() }
            val games = won + lost + tied
            if (games > 0) values.getOrPut(Column.PERCENT) { percentText((won + tied / 2.0) / games) }
        }

        /** A win percentage the way ESPN writes it: ".750", "1.000". */
        private fun percentText(p: Double): String {
            val thousandths = (p * 1000).roundToInt().coerceIn(0, 1000)
            return if (thousandths == 1000) "1.000" else "." + thousandths.toString().padStart(3, '0')
        }

        private fun JsonObject?.list(key: String): List<JsonObject> = arr(key).filterIsInstance<JsonObject>()
    }
}
