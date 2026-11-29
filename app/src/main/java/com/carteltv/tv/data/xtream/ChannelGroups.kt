package com.carteltv.tv.data.xtream

import kotlinx.serialization.Serializable

/**
 * What the user did to one provider's live listing: group visibility/names/order/PIN, disabled channels,
 * and an optional provider-specific language selection. A null [languages] selection follows the global
 * content-language setting; an empty selection means all languages.
 */
@Serializable
data class ChannelGroupConfig(
    val hidden: Set<String> = emptySet(),
    val names: Map<String, String> = emptyMap(),
    val order: List<String> = emptyList(),
    val locked: Set<String> = emptySet(),
    val disabledChannels: Set<Long> = emptySet(),
    val languages: Set<LanguageFilter.Lang>? = null,
) {
    val isDefault: Boolean
        get() =
            hidden.isEmpty() && names.isEmpty() && order.isEmpty() && locked.isEmpty() &&
                disabledChannels.isEmpty() && languages == null
}

object ChannelGroups {
    /** Hidden groups dropped, renames applied, and the user's order first; unlisted groups keep their place after. */
    fun apply(
        groups: List<XtreamClient.Category>,
        cfg: ChannelGroupConfig,
    ): List<XtreamClient.Category> {
        if (cfg.isDefault) return groups
        val rank = cfg.order.withIndex().associate { it.value to it.index }
        return groups
            .filter { it.category_id !in cfg.hidden }
            .map { g -> cfg.names[g.category_id]?.let { g.copy(category_name = it) } ?: g }
            .sortedBy { rank[it.category_id] ?: Int.MAX_VALUE } // stable: unlisted groups keep provider order
    }

    /**
     * Applies every listing rule to the provider's raw channels. Provider presets are strict: a channel
     * with no detectable language is hidden. The inherited global filter keeps its historical behavior
     * and leaves unknown channels visible.
     */
    fun visible(
        streams: List<XtreamClient.LiveStream>,
        cfg: ChannelGroupConfig,
        categories: List<XtreamClient.Category> = emptyList(),
        inheritedLanguages: Set<LanguageFilter.Lang>? = null,
    ): List<XtreamClient.LiveStream> {
        val categoryNames = categories.associate { it.category_id to it.category_name }
        val providerLanguages = cfg.languages
        val inheritedBlocked =
            inheritedLanguages
                ?.takeIf { providerLanguages == null && it.isNotEmpty() }
                ?.let { LanguageFilter.blockedCategoryIds(categories, it) }
                .orEmpty()
        return streams.filter { stream ->
            val language =
                when {
                    providerLanguages != null -> {
                        val detected = LanguageFilter.detect(stream.name) ?: categoryNames[stream.categoryId]?.let(LanguageFilter::detect)
                        providerLanguages.isEmpty() || (detected != null && detected in providerLanguages)
                    }

                    inheritedLanguages.isNullOrEmpty() -> {
                        true
                    }

                    else -> {
                        stream.categoryId !in inheritedBlocked && LanguageFilter.keep(stream.name, inheritedLanguages)
                    }
                }
            stream.categoryId !in cfg.hidden &&
                stream.streamId !in cfg.disabledChannels &&
                language
        }
    }

    /** Counts every raw channel by its own language marker, falling back to its group's language. */
    fun languageCounts(
        streams: List<XtreamClient.LiveStream>,
        categories: List<XtreamClient.Category> = emptyList(),
    ): Map<LanguageFilter.Lang, Int> {
        val names = categories.associate { it.category_id to it.category_name }
        return streams
            .groupingBy { stream ->
                LanguageFilter.detect(stream.name) ?: names[stream.categoryId]?.let(LanguageFilter::detect)
            }.eachCount()
            .filterKeys { it != null }
            .mapKeys { it.key!! }
    }

    fun toggleHidden(
        cfg: ChannelGroupConfig,
        id: String,
    ): ChannelGroupConfig = cfg.copy(hidden = if (id in cfg.hidden) cfg.hidden - id else cfg.hidden + id)

    fun toggleDisabled(
        cfg: ChannelGroupConfig,
        id: Long,
    ): ChannelGroupConfig =
        cfg.copy(
            disabledChannels =
                if (id in
                    cfg.disabledChannels
                ) {
                    cfg.disabledChannels - id
                } else {
                    cfg.disabledChannels + id
                },
        )

    /** A locked group stays visible but its channels ask for the parent PIN first (XCIPTV-style parental lock). */
    fun toggleLocked(
        cfg: ChannelGroupConfig,
        id: String,
    ): ChannelGroupConfig = cfg.copy(locked = if (id in cfg.locked) cfg.locked - id else cfg.locked + id)

    /** An empty or unchanged name removes the rename. */
    fun rename(
        cfg: ChannelGroupConfig,
        id: String,
        original: String,
        name: String,
    ): ChannelGroupConfig {
        val n = name.trim()
        return cfg.copy(names = if (n.isEmpty() || n == original) cfg.names - id else cfg.names + (id to n))
    }

    /**
     * Moves [id] one place up or down within [shown] (the groups as the user currently sees them) and returns the
     * full order, so groups that are hidden keep a stable slot.
     */
    fun move(
        cfg: ChannelGroupConfig,
        shown: List<String>,
        id: String,
        delta: Int,
    ): ChannelGroupConfig {
        val i = shown.indexOf(id)
        val j = i + delta
        if (i < 0 || j !in shown.indices) return cfg
        val next =
            shown.toMutableList().apply {
                removeAt(i)
                add(j, id)
            }
        val rest = cfg.order.filter { it !in next }
        return cfg.copy(order = next + rest)
    }
}
