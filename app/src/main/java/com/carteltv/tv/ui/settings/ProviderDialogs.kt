package com.carteltv.tv.ui.settings

import android.content.Context
import android.content.res.Resources
import com.carteltv.tv.R
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.network.isHttpUrl
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.provider.Provider
import com.carteltv.tv.data.provider.ProviderEdit
import com.carteltv.tv.data.provider.ProviderType
import com.carteltv.tv.data.xtream.ChannelGroupConfig
import com.carteltv.tv.data.xtream.ChannelGroups
import com.carteltv.tv.data.xtream.EpgPresets
import com.carteltv.tv.data.xtream.EpgSync
import com.carteltv.tv.data.xtream.LiveChannels
import com.carteltv.tv.data.xtream.M3uClient
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.data.xtream.normalizeOutputFormats
import com.carteltv.tv.nav.Nav
import com.carteltv.tv.nav.Route
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.TvDialogs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit

/** Wording the account and provider rows share, so the two never drift apart. */
internal val NEED_PROVIDER = R.string.settings_add_a_provider_first
internal val NEED_HTTP_URL = R.string.settings_need_http_url
internal val SUGGESTED_GUIDES = R.string.settings_suggested_guides

/** Opens the login form to add a provider. */
internal fun addProvider(ctx: Context) {
    val types = ProviderType.entries
    TvDialogs.menu(ctx.getString(R.string.settings_add_provider), types.map { it.label }) { i ->
        ProviderEdit.add(types[i])
        Nav.resetTo(Route.Home)
        Nav.push(Route.Login)
    }
}

private fun editProvider(p: Provider) {
    ProviderEdit.edit(p.id)
    Nav.resetTo(Route.Home)
    Nav.push(Route.Login)
}

/** Everything you can do to one provider; [onChanged] fires after anything that alters the list or the active one. */
internal fun showProviderMenu(
    ctx: Context,
    scope: CoroutineScope,
    p: Provider,
    onChanged: () -> Unit,
) {
    val active = AppPreferences.provider.activeProvider()?.id == p.id
    val pos = AppPreferences.provider.providers().indexOfFirst { it.id == p.id }
    val label = AppPreferences.provider.displayName(p, pos.coerceAtLeast(0))
    val labels =
        listOfNotNull(
            if (active) null else ctx.getString(R.string.settings_set_as_active),
            ctx.getString(R.string.settings_edit_login),
            ctx.getString(R.string.settings_rename),
            ctx.getString(R.string.settings_check_account),
            if (pos > 0) ctx.getString(R.string.settings_move_up_tried_earlier_on_failover) else null,
            if (pos <
                AppPreferences.provider.providers().size - 1
            ) {
                ctx.getString(R.string.settings_move_down_tried_later_on_failover)
            } else {
                null
            },
            ctx.getString(R.string.settings_remove_2),
        )
    TvDialogs.menu(label, labels) { i ->
        when (labels[i]) {
            ctx.getString(R.string.settings_set_as_active) -> {
                AppPreferences.provider.activeProviderId = p.id
                ProviderSession.reload()
                onChanged()
                TransientStatus.show(ctx.getString(R.string.settings_is_now_the_active_provider, label))
            }

            ctx.getString(R.string.settings_edit_login) -> {
                editProvider(p)
            }

            ctx.getString(R.string.settings_rename) -> {
                rename(ctx, p, onChanged)
            }

            ctx.getString(R.string.settings_check_account) -> {
                checkAccount(ctx, scope, p)
            }

            ctx.getString(R.string.settings_move_up_tried_earlier_on_failover) -> {
                AppPreferences.provider.moveProvider(p.id, -1)
                onChanged()
            }

            ctx.getString(R.string.settings_move_down_tried_later_on_failover) -> {
                AppPreferences.provider.moveProvider(p.id, 1)
                onChanged()
            }

            ctx.getString(R.string.settings_remove_2) -> {
                confirmRemove(ctx, p, onChanged)
            }
        }
    }
}

private fun rename(
    ctx: Context,
    p: Provider,
    onChanged: () -> Unit,
) {
    TvDialogs.input(ctx.getString(R.string.settings_rename_provider), initial = p.name) { value ->
        val n = value.trim()
        if (n.isNotEmpty()) {
            AppPreferences.provider.upsertProvider(p.copy(name = n))
            onChanged()
        }
    }
}

private fun confirmRemove(
    ctx: Context,
    p: Provider,
    onChanged: () -> Unit,
) {
    TvDialogs.confirm(
        ctx.getString(R.string.settings_remove, p.name),
        message = ctx.getString(R.string.settings_the_sign_in_details_for_at, p.user, p.host),
        confirmLabel = ctx.getString(R.string.settings_remove_2),
        destructive = true,
    ) {
        val wasActive = AppPreferences.provider.activeProvider()?.id == p.id
        AppPreferences.provider.removeProvider(p.id)
        if (wasActive) ProviderSession.reload()
        onChanged()
    }
}

private fun checkAccount(
    ctx: Context,
    scope: CoroutineScope,
    p: Provider,
) {
    TransientStatus.show(ctx.getString(R.string.settings_checking_2, p.name))
    scope.launch {
        val result =
            suspendRunCatching {
                val client = ProviderSession.clientFor(p)
                val info = client.authenticate().first
                val channels = if (p.kind == ProviderType.XTREAM) null else client.liveStreams(null).size
                info to channels
            }
        val msg =
            result.fold(
                onSuccess = { (info, channels) ->
                    // Persist the freshly checked health so the banner reflects it.
                    AppPreferences.provider.setProviderHealth(p.id, ProviderSession.healthOf(info))
                    listOfNotNull(
                        "${p.kind.label}",
                        accountSummary(ctx, info),
                        channels?.let { ctx.getString(R.string.settings_live_channels, it) },
                    ).joinToString("\n")
                },
                onFailure = { signInFailure(ctx.resources, it) },
            )
        TvDialogs.info(p.name, msg)
    }
}

/**
 * A failed provider sign-in in the viewer's words. The Stalker and M3U clients throw their own failures
 * as sentences (a malformed MAC, a link that is not a playlist), so those are shown as written.
 */
internal fun signInFailure(
    resources: Resources,
    t: Throwable,
): String =
    when (t) {
        is XtreamClient.LineRefusedException -> {
            resources.getString(
                when (t.status?.trim()?.lowercase()) {
                    "expired" -> R.string.settings_sign_in_line_expired
                    "banned", "disabled" -> R.string.settings_sign_in_line_disabled
                    else -> R.string.settings_sign_in_refused
                },
            )
        }

        is XtreamClient.NotAProviderException, is SerializationException -> {
            resources.getString(R.string.settings_sign_in_not_a_provider)
        }

        is M3uClient.PlaylistRefusedException -> {
            resources.getString(R.string.settings_sign_in_playlist_refused)
        }

        is IOException -> {
            resources.getString(R.string.settings_sign_in_unreachable)
        }

        is IllegalStateException -> {
            t.message ?: resources.getString(R.string.settings_could_not_sign_in)
        }

        else -> {
            resources.getString(R.string.settings_could_not_sign_in)
        }
    }

/** Expiry, connection counts and the line's stream formats as the server reports them; an absent or zero expiry means no end date. */
internal fun accountSummary(
    ctx: Context,
    u: XtreamClient.UserInfo?,
    now: Long = System.currentTimeMillis(),
): String {
    if (u == null) return ctx.getString(R.string.settings_signed_in)
    val expiryMs =
        u.expiryDate
            ?.toLongOrNull()
            ?.takeIf { it > 0 }
            ?.times(1000)
    val expiry =
        when {
            expiryMs == null -> {
                ctx.getString(R.string.settings_no_expiry_date)
            }

            expiryMs < now -> {
                ctx.getString(R.string.settings_expired) + DateFormat.getDateInstance().format(Date(expiryMs))
            }

            else -> {
                ctx.getString(R.string.settings_expires) + DateFormat.getDateInstance().format(Date(expiryMs)) +
                    ctx.getString(R.string.settings_days_left, TimeUnit.MILLISECONDS.toDays(expiryMs - now))
            }
        }
    val conns =
        if (u.maxConnections !=
            null
        ) {
            ctx.getString(R.string.settings_connections_of_in_use, u.activeCons ?: 0, u.maxConnections)
        } else {
            null
        }
    val formats =
        normalizeOutputFormats(u.allowedOutputFormats)
            ?.joinToString(" · ") {
                formatLabel(it)
            }?.let { ctx.getString(R.string.settings_formats, it) }
    return listOfNotNull(ctx.getString(R.string.settings_signed_in_as, u.username ?: "—"), expiry, conns, formats).joinToString("\n")
}

/** The line's declared outputs in viewer-facing spelling; unknown names keep their raw shape. */
private fun formatLabel(f: String) =
    when (f) {
        "ts" -> "TS"
        "m3u8" -> "HLS"
        "hls" -> "HLS"
        "rtmp" -> "RTMP"
        else -> f.uppercase()
    }

/** Add an extra guide: a link typed in, or one of the suggested lists. */
internal fun showAddGuide(
    ctx: Context,
    scope: CoroutineScope,
    onChanged: () -> Unit,
) {
    if (AppPreferences.epg.extraGuideUrls.size >= EpgSync.MAX_SOURCES - 1) {
        TransientStatus.show(ctx.getString(R.string.settings_you_can_add_up_to_extra, EpgSync.MAX_SOURCES - 1))
        return
    }
    TvDialogs.menu(
        ctx.getString(R.string.settings_add_guide),
        listOf(ctx.getString(R.string.settings_type_a_url), ctx.getString(R.string.settings_pick_a_suggested_guide)),
    ) { i ->
        if (i == 0) editGuide(ctx, scope, null, onChanged) else pickSuggested(ctx, onChanged)
    }
}

private fun pickSuggested(
    ctx: Context,
    onChanged: () -> Unit,
) {
    val presets = (EpgPresets.extras + EpgPresets.all).distinctBy { it.url.lowercase() }
    TvDialogs.menu(ctx.getString(SUGGESTED_GUIDES), presets.map { it.label }) { i ->
        if (saveGuides(AppPreferences.epg.extraGuideUrls + presets[i].url)) onChanged()
    }
}

/** Edit [old] in place, or add a new link when it is null. */
internal fun editGuide(
    ctx: Context,
    scope: CoroutineScope,
    old: String?,
    onChanged: () -> Unit,
) {
    TvDialogs.input(
        if (old == null) ctx.getString(R.string.settings_add_guide_url) else ctx.getString(R.string.settings_edit_guide_url),
        initial = old.orEmpty(),
        hint = "https://…/guide.xml",
    ) { value ->
        val v = value.trim()
        if (!v.isHttpUrl()) {
            TransientStatus.show(ctx.getString(NEED_HTTP_URL))
            return@input
        }
        val cur = AppPreferences.epg.extraGuideUrls
        val next = if (old == null) cur + v else cur.map { if (it == old) v else it }
        if (saveGuides(next)) {
            onChanged()
            scope.launch { probe(ctx, v) }
        }
    }
}

/** Actions for one saved extra guide. */
internal fun showGuideMenu(
    ctx: Context,
    scope: CoroutineScope,
    url: String,
    onChanged: () -> Unit,
) {
    val list = AppPreferences.epg.extraGuideUrls
    val idx = list.indexOfFirst { it == url }
    val labels =
        listOfNotNull(
            ctx.getString(R.string.settings_edit_url),
            if (idx >
                0
            ) {
                ctx.getString(R.string.settings_move_up_read_earlier)
            } else {
                null
            },
            ctx.getString(R.string.settings_remove_2),
        )
    TvDialogs.menu(guideLabel(url), labels, message = url) { i ->
        when (labels[i]) {
            ctx.getString(R.string.settings_edit_url) -> {
                editGuide(ctx, scope, url, onChanged)
            }

            ctx.getString(R.string.settings_remove_2) -> {
                saveGuides(list - url, remove = true)
                onChanged()
            }

            else -> {
                val moved =
                    list.toMutableList().apply {
                        removeAt(idx)
                        add(idx - 1, url)
                    }
                saveGuides(moved)
                onChanged()
            }
        }
    }
}

internal fun guideLabel(url: String): String =
    (EpgPresets.extras + EpgPresets.all).firstOrNull { it.url.equals(url, true) }?.label
        ?: url.substringAfter("://").substringBefore('/')

/** Saves the list, reading it back through the same rules the sync uses. Returns false when nothing changed. */
private fun saveGuides(
    next: List<String>,
    remove: Boolean = false,
): Boolean {
    val clean =
        next
            .map { it.trim() }
            .filter(String::isHttpUrl)
            .distinctBy { it.lowercase() }
            .take(EpgSync.MAX_SOURCES - 1)
    if (!remove && clean == AppPreferences.epg.extraGuideUrls) return false
    AppPreferences.epg.extraGuideUrls = clean
    AppPreferences.epg.epgSyncOkMs = 0L
    return true
}

/** Tells the user right away whether a freshly saved guide link answers. */
private suspend fun probe(
    ctx: Context,
    url: String,
) {
    val code =
        withContext(Dispatchers.IO) {
            suspendRunCatching {
                (URL(url).openConnection() as HttpURLConnection).run {
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    requestMethod = "GET"
                    try {
                        responseCode
                    } finally {
                        disconnect()
                    }
                }
            }.getOrNull()
        }
    val msg =
        when {
            code == null -> ctx.getString(R.string.settings_saved_but_did_not_respond_check, guideLabel(url))
            code in 200..299 -> ctx.getString(R.string.settings_guide_saved_is_reachable, guideLabel(url))
            else -> ctx.getString(R.string.settings_saved_but_returned_http, guideLabel(url), code)
        }
    TransientStatus.show(msg)
}

/** Lists the active provider's live groups so they can be hidden, renamed and put in order. */
internal fun showGroupManager(
    ctx: Context,
    scope: CoroutineScope,
) {
    val client = ProviderSession.current
    if (client == null) {
        TransientStatus.show(ctx.getString(NEED_PROVIDER))
        return
    }

    scope.launch {
        val raw = LiveChannels.rawGroups(client)
        if (raw.isEmpty()) {
            TransientStatus.show(ctx.getString(R.string.settings_no_groups_loaded_yet_open_live))
        } else {
            renderGroupList(ctx, raw)
        }
    }
}

private fun renderGroupList(
    ctx: Context,
    raw: List<XtreamClient.Category>,
) {
    val config = AppPreferences.provider.channelGroupConfig()
    val ordered = ChannelGroups.apply(raw, config.copy(hidden = emptySet()))
    val originals = raw.associate { it.category_id to it.category_name }
    val rows =
        ordered.map { g ->
            val hidden = g.category_id in config.hidden
            val renamed = config.names.containsKey(g.category_id)
            val locked = g.category_id in config.locked
            (if (hidden) ctx.getString(R.string.settings_hidden) else "") + (if (locked) ctx.getString(R.string.settings_pin) else "") +
                g.category_name +
                if (renamed) ctx.getString(R.string.settings_was, originals[g.category_id].orEmpty()) else ""
        }
    val reset = ctx.getString(R.string.settings_reset_all_groups)
    TvDialogs.menu(
        ctx.getString(R.string.settings_channel_groups_hidden, config.hidden.count { it in originals }),
        rows + reset,
        cancelLabel = ctx.getString(R.string.settings_done),
    ) { i ->
        if (i == rows.size) {
            AppPreferences.provider.setChannelGroupConfig(ChannelGroupConfig())
            renderGroupList(ctx, raw)
        } else {
            showGroupMenu(ctx, raw, ordered.map { it.category_id }, ordered[i].category_id, originals[ordered[i].category_id].orEmpty())
        }
    }
}

private fun showGroupMenu(
    ctx: Context,
    raw: List<XtreamClient.Category>,
    shown: List<String>,
    id: String,
    original: String,
) {
    val config = AppPreferences.provider.channelGroupConfig()
    val hidden = id in config.hidden
    val locked = id in config.locked
    val labels =
        listOf(
            if (hidden) ctx.getString(R.string.settings_show) else ctx.getString(R.string.settings_hide),
            if (locked) ctx.getString(R.string.settings_remove_pin) else ctx.getString(R.string.settings_lock_with_a_pin),
            ctx.getString(R.string.settings_rename),
            ctx.getString(R.string.settings_move_up),
            ctx.getString(R.string.settings_move_down),
        )
    TvDialogs.menu(
        config.names[id] ?: original,
        labels,
        cancelLabel = ctx.getString(R.string.common_back),
        onCancel = { renderGroupList(ctx, raw) },
    ) { i ->
        when (labels[i]) {
            ctx.getString(R.string.settings_show), ctx.getString(R.string.settings_hide) -> {
                AppPreferences.provider.setChannelGroupConfig(ChannelGroups.toggleHidden(config, id))
                renderGroupList(ctx, raw)
            }

            ctx.getString(R.string.settings_lock_with_a_pin), ctx.getString(R.string.settings_remove_pin) -> {
                if (!locked && !AppPreferences.pin.settingsPinIsSet()) {
                    // The lock is meaningless without a PIN; send the user to set one first.
                    PinRequests.requestSet?.invoke()
                } else {
                    AppPreferences.provider.setChannelGroupConfig(ChannelGroups.toggleLocked(config, id))
                }
                renderGroupList(ctx, raw)
            }

            ctx.getString(R.string.settings_move_up) -> {
                AppPreferences.provider.setChannelGroupConfig(ChannelGroups.move(config, shown, id, -1))
                renderGroupList(ctx, raw)
            }

            ctx.getString(R.string.settings_move_down) -> {
                AppPreferences.provider.setChannelGroupConfig(ChannelGroups.move(config, shown, id, 1))
                renderGroupList(ctx, raw)
            }

            else -> {
                TvDialogs.input(
                    ctx.getString(R.string.settings_rename_group),
                    initial = config.names[id] ?: original,
                    message = ctx.getString(R.string.settings_leave_it_empty_to_go_back, original),
                    onCancel = { renderGroupList(ctx, raw) },
                ) { value ->
                    AppPreferences.provider.setChannelGroupConfig(
                        ChannelGroups.rename(AppPreferences.provider.channelGroupConfig(), id, original, value),
                    )
                    renderGroupList(ctx, raw)
                }
            }
        }
    }
}
