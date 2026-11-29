package com.carteltv.tv.data.xtream

/**
 * Other names a channel is known by, from iptv-org (`assets/epg_aliases.tsv`, one channel per line:
 * `country<TAB>name<TAB>other name...`). A name shared by two channels answers only when the country tells them apart.
 */
class EpgAliases private constructor(
    private val byKey: Map<String, List<Group>>,
) {
    class Group(val country: String, val keys: List<String>)

    /** The one channel known as [key] (an [EpgMatcher.nameKey]), or null when unknown or ambiguous. */
    fun find(key: String, country: String?): Group? =
        byKey[key]?.filter { country == null || it.country == country }?.singleOrNull()

    companion object {
        const val ASSET = "epg_aliases.tsv"
        val NONE = EpgAliases(emptyMap())

        fun parse(lines: Sequence<String>): EpgAliases {
            val byKey = HashMap<String, MutableList<Group>>()
            for (line in lines) {
                val cells = line.split('\t')
                if (cells.size < 3) continue
                val keys = cells.drop(1).map(EpgMatcher::nameKey).filter { it.isNotEmpty() }.distinct()
                val group = Group(cells[0], keys)
                keys.forEach { byKey.getOrPut(it) { ArrayList(1) } += group }
            }
            return EpgAliases(byKey)
        }
    }
}
