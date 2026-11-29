package com.carteltv.tv.data.preferences

import android.content.SharedPreferences

/**
 * Home screen preferences: row order and visibility, hidden apps, launch counts, section visits, onboarding.
 *
 * Extracted from [AppPreferences] — home UI state has its own responsibility.
 */
class HomePreferences(private val sp: SharedPreferences) {

    /** Home's row ids in their default order. */
    private val homeRowDefaults =
        listOf(
            "sports", "continue", "mylist", "episodes", "sports:upcoming", "sports:results",
            "live", "yt-trending", "streaming-services", "catalog", "recommended",
        )

    /** Every row id, hidden ones included, in the viewer's order. Unknown ids are dropped, new ones go last. */
    fun homeRows(): List<String> {
        val stored = sp.getString("home_row_order", null)?.split(",").orEmpty().filter { it in homeRowDefaults }.distinct()
        return stored + homeRowDefaults.filterNot { it in stored }
    }

    fun setHomeRows(order: List<String>) {
        sp.edit().putString("home_row_order", order.joinToString(",")).apply()
    }

    fun hiddenHomeRows(): Set<String> = sp.getStringSet("home_rows_hidden", null)?.toSet().orEmpty()

    fun setHiddenHomeRows(ids: Set<String>) {
        sp.edit().putStringSet("home_rows_hidden", ids).apply()
    }

    fun hiddenApps(): MutableSet<String> =
        sp.getStringSet("hidden_apps", null)?.toMutableSet() ?: mutableSetOf()

    fun setHiddenApps(pkgs: Set<String>) {
        sp.edit().putStringSet("hidden_apps", pkgs).apply()
    }

    /** Pinned apps in the viewer's own order. */
    fun favouriteApps(): List<String> =
        sp.getString("favourite_apps", null)?.split(",").orEmpty().filter { it.isNotBlank() }

    fun setFavouriteApps(order: List<String>) {
        sp.edit().putString("favourite_apps", order.distinct().joinToString(",")).apply()
    }

    fun bumpLaunchCount(pkg: String) {
        val cur = launchCounts().toMutableMap()
        cur[pkg] = (cur[pkg] ?: 0) + 1
        sp.edit().putString("app_launch_counts",
            cur.entries.joinToString(",") { "${it.key}:${it.value}" }).apply()
    }

    fun launchCounts(): Map<String, Int> =
        sp.getString("app_launch_counts", null)?.split(",")?.mapNotNull {
            val p = it.split(":")
            if (p.size == 2) p[0] to (p[1].toIntOrNull() ?: 0) else null
        }?.toMap() ?: emptyMap()

    fun bumpSectionVisit(section: String) {
        val cur = sectionVisits().toMutableMap()
        cur[section] = (cur[section] ?: 0) + 1
        sp.edit().putString("section_visits", cur.entries.joinToString(",") { "${it.key}:${it.value}" }).apply()
    }

    fun sectionVisits(): Map<String, Int> =
        sp.getString("section_visits", null)?.split(",")?.mapNotNull {
            val p = it.split(":")
            if (p.size == 2) p[0] to (p[1].toIntOrNull() ?: 0) else null
        }?.toMap() ?: emptyMap()

    fun onboardingDone(): Boolean = sp.getBoolean("onboarded", false)
    fun setOnboardingDone() { sp.edit().putBoolean("onboarded", true).apply() }
}
