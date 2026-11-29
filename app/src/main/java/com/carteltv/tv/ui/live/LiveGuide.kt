package com.carteltv.tv.ui.live

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.carteltv.tv.AppScope
import com.carteltv.tv.MultiViewActivity
import com.carteltv.tv.R
import com.carteltv.tv.alert.KickoffAlertScheduler
import com.carteltv.tv.core.suspendRunCatching
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.xtream.ChannelLogos
import com.carteltv.tv.data.xtream.EpgIndexDatabase
import com.carteltv.tv.data.xtream.GuideModel
import com.carteltv.tv.data.xtream.LiveChannels
import com.carteltv.tv.data.xtream.ProviderSession
import com.carteltv.tv.data.xtream.XtreamClient
import com.carteltv.tv.nav.AppLauncher
import com.carteltv.tv.recording.RecordingScheduler
import com.carteltv.tv.recording.RecordingService
import com.carteltv.tv.ui.catalog.NeedProviderNotice
import com.carteltv.tv.ui.components.ClockFormat
import com.carteltv.tv.ui.components.EmptyState
import com.carteltv.tv.ui.components.FilterChip
import com.carteltv.tv.ui.components.FocusMemoryStore
import com.carteltv.tv.ui.components.PageError
import com.carteltv.tv.ui.components.PageLoading
import com.carteltv.tv.ui.components.StagedScreen
import com.carteltv.tv.ui.components.TransientStatus
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.nav.PageChipRow
import com.carteltv.tv.ui.nav.ScreenPage
import com.carteltv.tv.ui.nav.ShellInsetStart
import com.carteltv.tv.ui.nav.ShellTop
import com.carteltv.tv.ui.nav.tuckedAbove
import com.carteltv.tv.ui.sports.DialogButton
import com.carteltv.tv.ui.sports.DialogFrame
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

internal fun hhmm(ms: Long): String = ClockFormat.time(ms, AppPreferences.clock24)

/** Programme listings per channel, fetched lazily as rows scroll into view, a few at a time. */
internal object GuideData {
    private const val FRESH_MS = 15 * 60_000L
    val slots = mutableStateMapOf<Long, List<GuideModel.Slot>>()
    private val stamp = ConcurrentHashMap<Long, Long>()
    private val gate = Semaphore(4)
    private val inFlight = ConcurrentHashMap<Long, Job>()

    /** Row loads outlive the grid item that started them, so scrolling cannot cancel a fetch mid-way. */
    fun loadDetached(
        ctx: android.content.Context,
        client: XtreamClient,
        id: Long,
    ) {
        if (inFlight[id]?.isActive == true) return
        inFlight[id] =
            AppScope.io.launch(com.carteltv.tv.engine.stability.BackgroundWorkScheduler.quiet) {
                try {
                    load(ctx, client, id)
                } finally {
                    inFlight.remove(id)
                }
            }
    }

    /** Makes the row for [id] read its schedule again. */
    fun forget(id: Long) {
        stamp.remove(id)
        slots.remove(id)
    }

    fun cancelLoads() {
        inFlight.values.forEach { it.cancel() }
        inFlight.clear()
    }

    suspend fun load(
        ctx: android.content.Context,
        client: XtreamClient,
        id: Long,
    ) {
        val now = System.currentTimeMillis()
        if (slots.containsKey(id) && now - (stamp[id] ?: 0L) < FRESH_MS) return
        val stored =
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { EpgIndexDatabase.get(ctx).programsFor(id, now - 24 * 60 * 60_000L) }.getOrDefault(emptyList())
            }
        if (stored.any { (it.stopTs?.toLongOrNull() ?: 0L) * 1000L > now }) {
            slots[id] = GuideModel.slots(stored)
            stamp[id] = now
            return
        }
        // Prefill with a cheap short-EPG pull so the row paints now/next immediately;
        // the full table replaces it and is the only copy persisted.
        if (!slots.containsKey(id)) {
            val quick =
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    suspendRunCatching { client.shortEpg(id, 12) }.getOrNull()
                }
            quick?.takeIf { it.isNotEmpty() }?.let { slots[id] = GuideModel.slots(it) }
        }
        gate.withPermit {
            val entries =
                kotlinx.coroutines
                    .withContext(kotlinx.coroutines.Dispatchers.IO) {
                        try {
                            client.epgTable(id)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }.orEmpty()
            slots[id] = GuideModel.slots(entries)
            stamp[id] = System.currentTimeMillis()
            if (entries.isNotEmpty()) {
                AppScope.io.launch(com.carteltv.tv.engine.stability.BackgroundWorkScheduler.quiet) {
                    runCatching { EpgIndexDatabase.get(ctx).replaceProgramsForStream(id, entries) }
                }
            }
        }
    }
}

internal fun channelsFor(
    pick: String,
    all: List<XtreamClient.LiveStream>,
    groups: List<XtreamClient.Category> = emptyList(),
    groupsUnlocked: Boolean = false,
): List<XtreamClient.LiveStream> {
    // PIN-locked groups stay out of the browsing lists until the session unlocked them; a direct
    // saved link (LiveChannels.byId) still plays, same rule as hidden groups.
    val locked =
        com.carteltv.tv.data.preferences.AppPreferences
            .channelGroupConfig()
            .locked
    val visible = { s: XtreamClient.LiveStream -> groupsUnlocked || s.categoryId !in locked }
    return when {
        // Channels that carry a guide come first: a grid that opens on rows of "No guide data" reads as broken.
        pick == "all" -> {
            all
                .filter {
                    visible(it) &&
                        !com.carteltv.tv.data.xtream.EventSlots
                            .isEmpty(it.name) &&
                        !com.carteltv.tv.data.xtream.NoticeChannels
                            .isNotice(it.name)
                }.sortedByDescending { !it.epgId.isNullOrBlank() }
        }

        pick == "fav" -> {
            AppPreferences.favIds().let { favs -> all.filter { "live:${it.streamId}" in favs && visible(it) } }
        }

        pick == "events" -> {
            com.carteltv.tv.data.xtream.EventSlots
                .schedule(all, System.currentTimeMillis())
                .filter { visible(it) }
        }

        pick == "recent" -> {
            AppPreferences.recentLive().let { ids ->
                if (ids.isEmpty()) {
                    emptyList()
                } else {
                    val byId = all.associateBy { it.streamId }
                    ids.mapNotNull { byId[it] }
                }
            }
        }

        pick.startsWith("cat:") -> {
            val ids = GuideCategories.parsePick(pick)?.let { (key, region) -> GuideCategories.idsFor(key, groups, region) }
            if (ids == null) {
                emptyList()
            } else {
                all
                    .filter {
                        it.categoryId in ids && visible(it) &&
                            !com.carteltv.tv.data.xtream.EventSlots
                                .isEmpty(it.name) &&
                            !com.carteltv.tv.data.xtream.NoticeChannels
                                .isNotice(it.name)
                    }.sortedByDescending { !it.epgId.isNullOrBlank() }
            }
        }

        else -> {
            all.filter {
                it.categoryId == pick && visible(it) &&
                    !com.carteltv.tv.data.xtream.EventSlots
                        .isEmpty(it.name) &&
                    !com.carteltv.tv.data.xtream.NoticeChannels
                        .isNotice(it.name)
            }
        }
    }
}

@Composable
internal fun GroupChips(
    groups: List<XtreamClient.Category>,
    pick: String,
    trailing: @Composable () -> Unit = {},
    onPick: (String) -> Unit,
) {
    // A chip whose every group carries the parent PIN asks for it first (XCIPTV-style group lock);
    // unlocking once opens all locked groups for the session.
    val lockedIds =
        com.carteltv.tv.data.preferences.AppPreferences
            .channelGroupConfig()
            .locked
    val unlocked =
        com.carteltv.tv.ui.settings.PinLatch
            .isOpen("groups")
    var pendingLock by remember { mutableStateOf<Pair<String, String>?>(null) } // pick to label

    fun request(
        p: String,
        label: String,
    ) {
        if (p == "all" || p == "fav" || p == "events" || p == "recent") {
            onPick(p)
            return
        }
        val ids = GuideCategories.parsePick(p)?.let { (key, region) -> GuideCategories.idsFor(key, groups, region) } ?: setOf(p)
        if (!unlocked && ids.isNotEmpty() && ids.all { it in lockedIds }) {
            pendingLock = p to label
        } else {
            onPick(p)
        }
    }
    pendingLock?.let { (p, label) ->
        com.carteltv.tv.ui.settings.PinGate(
            title = label,
            onOk = { pin ->
                if (com.carteltv.tv.data.preferences.AppPreferences
                        .settingsPinVerify(pin)
                ) {
                    com.carteltv.tv.ui.settings.PinLatch
                        .open("groups")
                    pendingLock = null
                    onPick(p)
                    true
                } else {
                    false
                }
            },
            onCancel = { pendingLock = null },
        )
        return
    }
    // The standard chip row, so the guide's filters sit at the same gutter and gap as every other page's.
    PageChipRow {
        item {
            FilterChip(
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.filter_all),
                pick == "all",
                icon = R.drawable.ph_squares_four,
            ) {
                request("all", "")
            }
        }
        item {
            FilterChip(
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.filter_favourites),
                pick == "fav",
                icon = R.drawable.ph_bookmark_simple,
            ) {
                request("fav", "")
            }
        }
        item {
            FilterChip(
                androidx.compose.ui.res
                    .stringResource(com.carteltv.tv.R.string.filter_live_events),
                pick == "events",
                icon = R.drawable.ph_basketball,
            ) {
                request("events", "")
            }
        }
        GuideCategories.present(groups).forEach { b ->
            item(key = b.key) {
                val gated = !unlocked && GuideCategories.idsFor(b.key, groups).let { it.isNotEmpty() && it.all { id -> id in lockedIds } }
                FilterChip(
                    if (gated) stringResource(R.string.guide_pinned_category, b.label) else b.label,
                    GuideCategories.parsePick(pick)?.first == b.key,
                    icon = bucketIcon(b.key),
                ) {
                    request("cat:${b.key}", b.label)
                }
            }
        }
        item { trailing() }
    }
    // Second row: when the chosen category spans several regions (US / UK ...), they get their own sub-nav.
    val (bucket, region) = GuideCategories.parsePick(pick) ?: return
    val regions = GuideCategories.regionsFor(bucket, groups)
    if (regions.isEmpty()) return
    val label = GuideCategories.all.first { it.key == bucket }.label
    PageChipRow {
        item {
            FilterChip(stringResource(R.string.guide_all_category, label), region == null, icon = R.drawable.ph_squares_four) {
                request("cat:$bucket", label)
            }
        }
        regions.forEach { r ->
            item(key = "$bucket:$r") {
                val gated =
                    !unlocked && GuideCategories.idsFor(bucket, groups, r).let { it.isNotEmpty() && it.all { id -> id in lockedIds } }
                FilterChip(
                    if (gated) stringResource(R.string.guide_pinned_category, r) else r,
                    region == r,
                    icon = R.drawable.ph_navigation_arrow,
                ) { request("cat:$bucket:$r", "$label $r") }
            }
        }
    }
}

/** The Phosphor mark for a category chip; every bucket gets one so no chip relies on text alone. */
private fun bucketIcon(key: String): Int =
    when (key) {
        "kids" -> R.drawable.ph_game_controller
        "sports" -> R.drawable.ph_basketball
        "news" -> R.drawable.ph_broadcast
        "movies" -> R.drawable.ph_film_strip
        "docs" -> R.drawable.ph_clock
        "music" -> R.drawable.ph_music_notes
        else -> R.drawable.ph_play_circle
    }

@Composable
internal fun QualityBadge(name: String) {
    val q = GuideModel.quality(name) ?: return
    Text(
        q,
        fontSize = ThemeSpec.Type.label,
        fontWeight = FontWeight.Bold,
        color = if (q == "4K" || q == "8K") ThemeSemantics.accent else ThemeSemantics.textSecondary,
        modifier =
            Modifier
                .clip(RoundedCornerShape(ThemeSpec.Card.cornerSm))
                .background(ThemeSemantics.surfaceRest)
                .padding(horizontal = ThemeSpec.Space.sm, vertical = 1.dp),
        maxLines = 1,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
    )
}

@Composable
internal fun ChannelLogo(
    stream: XtreamClient.LiveStream,
    size: Dp,
) = NameLogo(stream.name, size, stream.icon)

/** A real logo for a channel or network by name (bundled catalogue first, [fallbackIcon] if there is none); [plain] drops the panel behind it. */
@Composable
internal fun NameLogo(
    name: String,
    size: Dp,
    fallbackIcon: String? = null,
    plain: Boolean = false,
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { ChannelLogos.ensureLoaded(ctx) }
    val logoValue = if (ChannelLogos.loaded) ChannelLogos.urlFor(name) else null
    val packedId = logoValue?.takeIf { it.startsWith("#") }?.drop(1)?.toIntOrNull()
    val packedBitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, packedId) {
        value = packedId?.let { id -> withContext(Dispatchers.IO) { ChannelLogos.packed(ctx, id) } }
    }
    val catalogue = if (packedId == null) logoValue else null
    var catalogueFailed by remember(catalogue) { mutableStateOf(false) }
    val url = if (catalogue != null && !catalogueFailed) catalogue else fallbackIcon
    Box(
        Modifier
            .size(
                size,
            ).clip(RoundedCornerShape(ThemeSpec.Card.cornerSm))
            .background(if (plain) Color.Transparent else ThemeSemantics.surfaceRest),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = packedBitmap
        if (bmp != null) {
            androidx.compose.foundation.Image(
                bitmap = bmp,
                contentDescription = null,
                modifier = Modifier.size(size - 6.dp),
            )
        } else if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.size(size - 6.dp),
                onError = { if (url == catalogue) catalogueFailed = true },
            )
        }
    }
}

/** Tune, catch up, record or set an alert for one programme on one channel. */
@Composable
internal fun ProgramSheet(
    stream: XtreamClient.LiveStream,
    slot: GuideModel.Slot,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val client =
        ProviderSession.current ?: run {
            onDismiss()
            return
        }
    val now = System.currentTimeMillis()
    val phase = GuideModel.phase(slot, now)
    val name = GuideModel.displayName(stream.name)
    val alertTitle = "$name \u00b7 ${slot.title}"
    val first = remember { FocusRequester() }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { suspendRunCatching { first.awaitFocus() } }

    fun toast(msg: String) = TransientStatus.show(msg)

    fun tune() {
        AppLauncher.player(ctx, client.liveUrl(stream.streamId), stream.name, "live:${stream.streamId}")
        onDismiss()
    }

    fun fromStart(end: Long) {
        AppLauncher.player(ctx, client.timeshiftUrl(stream.streamId, slot.startMs, end), stream.name, "live:${stream.streamId}")
        onDismiss()
    }
    // Replay works only on channels the server actually archives; outside the window the archive copy is gone too.
    val catchupDays = stream.catchupDays
    val inCatchupWindow = catchupDays > 0 && now - slot.stopMs <= catchupDays * 24 * 3600_000L

    val fav = remember(tick) { AppPreferences.isFav("live:${stream.streamId}") }
    val alerted = remember(tick) { KickoffAlertScheduler.hasAlert(ctx, "guide", alertTitle) }
    // The slot's time and channel are the sheet's plate line; the blurb is long-form copy under it.
    val slotLine = "${hhmm(slot.startMs)} \u2013 ${hhmm(slot.stopMs)} \u00b7 $name"
    val blurb = slot.description?.takeIf { it.isNotBlank() }?.take(160)

    DialogFrame(slot.title, slotLine, onDismiss, message = blurb) {
        var firstDone = false

        @Composable fun DialogAction(
            label: String,
            icon: Int,
            detail: String? = null,
            onClick: () -> Unit,
        ) {
            DialogButton(label, detail, if (!firstDone) Modifier.focusRequester(first) else Modifier, icon = icon, onClick = onClick)
            firstDone = true
        }
        when (phase) {
            GuideModel.Phase.LIVE -> {
                DialogAction(stringResource(R.string.guide_tune_in), R.drawable.ph_play, GuideModel.leftLabel(slot, now)) { tune() }
                if (catchupDays > 0 &&
                    now - slot.startMs >= 60_000L
                ) {
                    DialogAction(stringResource(R.string.guide_watch_from_start), R.drawable.ph_clock_counter_clockwise) { fromStart(now) }
                }
                DialogAction(stringResource(R.string.guide_record_rest), R.drawable.ph_record) {
                    val pad = AppPreferences.recPadAfterMin * 60_000L
                    RecordingService.start(
                        ctx.applicationContext,
                        client.liveUrl(stream.streamId),
                        alertTitle,
                        durationMs = (slot.stopMs - now + pad).coerceAtLeast(60_000L),
                    )
                    toast(resources.getString(R.string.guide_recording_started, slot.title))
                    onDismiss()
                }
            }

            GuideModel.Phase.PAST -> {
                if (inCatchupWindow) {
                    DialogAction(
                        stringResource(R.string.guide_watch_from_start),
                        R.drawable.ph_clock_counter_clockwise,
                        pluralStringResource(R.plurals.guide_catchup_days, catchupDays, catchupDays),
                    ) {
                        fromStart(slot.stopMs)
                    }
                } else {
                    DialogAction(
                        stringResource(R.string.guide_tune_channel),
                        R.drawable.ph_play,
                        stringResource(R.string.guide_no_catchup),
                    ) { tune() }
                }
            }

            GuideModel.Phase.FUTURE -> {
                DialogAction(
                    if (alerted) KickoffAlertScheduler.CANCEL_TEXT else KickoffAlertScheduler.ARM_TEXT,
                    if (alerted) R.drawable.ph_x else R.drawable.ph_lightning,
                ) {
                    if (alerted) {
                        KickoffAlertScheduler.cancelAlert(ctx, "guide", alertTitle)
                    } else if (!KickoffAlertScheduler.armAlert(
                            ctx,
                            "guide",
                            alertTitle,
                            slot.startMs,
                            null,
                            client.liveUrl(stream.streamId),
                            name,
                        )
                    ) {
                        toast(resources.getString(R.string.guide_alert_too_close))
                    }
                    tick++
                }
                DialogAction(stringResource(R.string.guide_record_programme), R.drawable.ph_record) {
                    RecordingScheduler.schedule(
                        ctx.applicationContext,
                        alertTitle,
                        client.liveUrl(stream.streamId),
                        slot.startMs,
                        (slot.stopMs - slot.startMs).coerceAtLeast(60_000L),
                    )
                    toast(resources.getString(R.string.guide_scheduled_for, hhmm(slot.startMs)))
                    onDismiss()
                }
                DialogAction(stringResource(R.string.guide_tune_channel), R.drawable.ph_play) { tune() }
            }
        }
        if (phase != GuideModel.Phase.PAST) {
            DialogAction(stringResource(R.string.guide_record_series), R.drawable.ph_record) {
                // Series link: schedule every future broadcast of this programme title on this channel.
                val channelName = name
                val needle = GuideModel.cleanTitle(slot.title).lowercase()
                val url = client.liveUrl(stream.streamId)
                com.carteltv.tv.AppScope.io.launch(com.carteltv.tv.engine.stability.BackgroundWorkScheduler.quiet) {
                    val now = System.currentTimeMillis()
                    val upcoming =
                        suspendRunCatching { client.epgTable(stream.streamId) }
                            .getOrNull()
                            .orEmpty()
                            .mapNotNull { e ->
                                val start = e.startTs?.toLongOrNull()?.let { it * 1000L } ?: return@mapNotNull null
                                val stop = (e.stopTs?.toLongOrNull() ?: 0L) * 1000L
                                Triple(e, start, stop)
                            }.filter { (e, start, stop) ->
                                start > now && stop > start &&
                                    GuideModel.cleanTitle(e.title?.trim().orEmpty()).lowercase() == needle
                            }.sortedBy { it.second }
                            .take(40) // a bound on runaway schedules from broad titles
                    for ((e, start, stop) in upcoming) {
                        RecordingScheduler.schedule(
                            ctx.applicationContext,
                            "$channelName \u00b7 ${e.title?.trim().orEmpty()}",
                            url,
                            start,
                            (stop - start).coerceAtLeast(60_000L),
                        )
                    }
                }
                toast(resources.getString(R.string.guide_series_recording_scheduled, slot.title))
                onDismiss()
            }
        }
        DialogAction(
            if (fav) stringResource(R.string.guide_remove_favourite) else stringResource(R.string.guide_add_favourite),
            if (fav) R.drawable.ph_bookmark_simple_fill else R.drawable.ph_bookmark_simple,
        ) {
            AppPreferences.toggleFav("live:${stream.streamId}")
            tick++
        }
    }
}

@Composable
internal fun GuideContent() {
    val ctx = LocalContext.current
    val currentClient by ProviderSession.currentFlow.collectAsStateWithLifecycle()
    val client = currentClient
    ScreenPage(bleedTop = true, bleedStart = true) {
        StagedScreen {
            // The frame draws the navigation; with no provider the notice is the one thing on the page.
            if (client == null) {
                Box(Modifier.fillMaxSize().padding(start = ShellInsetStart, top = ShellTop)) { NeedProviderNotice() }
                return@StagedScreen
            }
            androidx.compose.runtime.DisposableEffect(Unit) { onDispose { GuideData.cancelLoads() } }

            var all by remember { mutableStateOf(listOf<XtreamClient.LiveStream>()) }
            var channelsLoaded by remember { mutableStateOf(false) }
            var groups by remember { mutableStateOf(listOf<XtreamClient.Category>()) }
            var pick by remember { mutableStateOf("all") }
            var sheet by remember { mutableStateOf<Pair<XtreamClient.LiveStream, GuideModel.Slot>?>(null) }
            var selectedChannelId by remember { mutableStateOf<Long?>(null) }
            var guideRetryTick by remember { mutableIntStateOf(0) }
            val started =
                com.carteltv.tv.ui.components
                    .rememberAppStarted()
            LaunchedEffect(started, client, guideRetryTick) {
                all = emptyList()
                channelsLoaded = false
                groups = emptyList()
                pick = "all"
                sheet = null
                selectedChannelId = null
                if (!started) return@LaunchedEffect
                groups = LiveChannels.groups(client)
                var first = true
                while (true) {
                    // The screen is composed for one provider; when the viewer switches, stop
                    // refreshing the old one rather than mixing lists from two accounts.
                    if (com.carteltv.tv.data.xtream.ProviderSession.current != client) break
                    val fresh = LiveChannels.all(client, force = !first || guideRetryTick > 0)
                    if (ProviderSession.current !== client) break
                    all = fresh
                    channelsLoaded = true
                    first = false
                    if (all.isNotEmpty()) {
                        val snapshot = all
                        AppScope.io.launch(com.carteltv.tv.engine.stability.BackgroundWorkScheduler.quiet) {
                            runCatching { EpgIndexDatabase.get(ctx).upsertChannels(snapshot) }
                            runCatching { EpgIndexDatabase.get(ctx).replaceEventSlots(snapshot) }
                            suspendRunCatching {
                                com.carteltv.tv.data.xtream.EpgSync
                                    .refreshIfDue(ctx, client)
                            }
                        }
                    }
                    delay(10 * 60_000L)
                }
            }

            val groupsUnlocked =
                com.carteltv.tv.ui.settings.PinLatch
                    .isOpen("groups")
            val shown = remember(all, pick, groups, groupsUnlocked) { channelsFor(pick, all, groups, groupsUnlocked) }
            LaunchedEffect(shown, selectedChannelId) {
                if (shown.isEmpty()) {
                    selectedChannelId = null
                    return@LaunchedEffect
                }
                if (selectedChannelId == null || shown.none { it.streamId == selectedChannelId }) {
                    selectedChannelId = shown.first().streamId
                }
            }

            val selected =
                remember(shown, selectedChannelId) {
                    shown.firstOrNull { it.streamId == selectedChannelId }
                        ?: shown.firstOrNull()
                }
            val now by produceState(System.currentTimeMillis()) {
                while (true) {
                    delay(30_000L)
                    value = System.currentTimeMillis()
                }
            }

            fun watch(s: XtreamClient.LiveStream) {
                AppLauncher.player(ctx, client.liveUrl(s.streamId), s.name, "live:${s.streamId}")
            }

            // Live TV opens as a television does: on the last channel, full screen. The guide and channel
            // list come up over the picture; Back from the picture lands on this page, which stays put.
            var autoTuned by androidx.compose.runtime.saveable
                .rememberSaveable(client) { mutableStateOf(false) }
            LaunchedEffect(channelsLoaded) {
                if (autoTuned || !channelsLoaded) return@LaunchedEffect
                autoTuned = true
                val channel =
                    AppPreferences.recentLive().firstNotNullOfOrNull { id -> all.firstOrNull { it.streamId == id } }
                        ?: shown.firstOrNull()
                channel?.let(::watch)
            }

            fun openMultiview() {
                val s = selected ?: shown.firstOrNull() ?: return
                ctx.startActivity(
                    Intent(ctx, MultiViewActivity::class.java)
                        .putExtra("url", client.liveUrl(s.streamId))
                        .putExtra("title", s.name)
                        .putExtra("refId", "live:${s.streamId}")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }

            // The page is a stage, as the deck is: the programme in hand is the picture behind the guide.
            val stage = remember { HorizonStage() }
            Box(Modifier.fillMaxSize()) {
                if (shown.isNotEmpty()) HorizonBackdrop(stage)
                Column(Modifier.fillMaxSize().padding(start = ShellInsetStart, top = ShellTop)) {
                    ProviderStatusBanner()
                    // The groups stay out of sight above the listings until Up brings focus to them. With no listings
                    // they are the way out of an empty group, so they stay.
                    var chipsFocused by remember { mutableStateOf(false) }
                    Box(Modifier.onFocusChanged { chipsFocused = it.hasFocus }.tuckedAbove(shown.isNotEmpty() && !chipsFocused)) {
                        GroupChips(groups, pick, trailing = {
                            FilterChip(
                                stringResource(R.string.player_multiview),
                                selected = false,
                                icon = R.drawable.ph_monitor_play,
                            ) { openMultiview() }
                        }) { newPick ->
                            FocusMemoryStore.remember("live-guide:$pick", selectedChannelId?.toString())
                            pick = newPick
                            selectedChannelId = FocusMemoryStore.peek("live-guide:$newPick")?.toLongOrNull()
                        }
                    }

                    if (shown.isEmpty()) {
                        if (!channelsLoaded) {
                            PageLoading()
                        } else if (all.isEmpty() && LiveChannels.refreshFailed) {
                            // A dead provider must not read as an empty playlist; the loop retries on its own.
                            val providerName = AppPreferences.activeProvider()?.name ?: stringResource(R.string.guide_no_provider_title)
                            PageError(
                                stringResource(R.string.guide_provider_unreachable, providerName),
                                onRetry = { guideRetryTick++ },
                            )
                        } else {
                            when (pick) {
                                "fav" -> {
                                    EmptyState(
                                        stringResource(R.string.empty_no_favourites),
                                        hint = stringResource(R.string.guide_fav_hint),
                                        icon = R.drawable.ph_bookmark_simple,
                                    )
                                }

                                "events" -> {
                                    EmptyState(stringResource(R.string.guide_no_live_events), icon = R.drawable.ph_basketball)
                                }

                                "recent" -> {
                                    EmptyState(
                                        stringResource(R.string.empty_nothing_watched),
                                        hint = stringResource(R.string.empty_nothing_watched_hint),
                                        icon = R.drawable.ph_clock_counter_clockwise,
                                    )
                                }

                                else -> {
                                    EmptyState(
                                        stringResource(R.string.live_no_group),
                                        hint = stringResource(R.string.live_no_group_hint),
                                        icon = R.drawable.ph_broadcast,
                                    )
                                }
                            }
                        }
                    } else {
                        LiveHorizon(
                            channels = shown,
                            selectedId = selectedChannelId,
                            zone = "live-guide:$pick",
                            now = now,
                            client = client,
                            ctx = ctx,
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .padding(
                                        start = ThemeSpec.Space.margin,
                                        end = ThemeSpec.Safe.horizontal,
                                        top = ThemeSpec.Space.sm,
                                        bottom = ThemeSpec.Space.sm,
                                    ),
                            onSelect = { selectedChannelId = it.streamId },
                            onWatch = { watch(it) },
                            onTune = { s, slot ->
                                if (GuideModel.phase(slot, now) ==
                                    GuideModel.Phase.PAST
                                ) {
                                    sheet = s to slot
                                } else {
                                    watch(s)
                                }
                            },
                            onDetails = { s, slot -> sheet = s to slot },
                            onFixGuide = { showFixGuide(ctx, client, it) },
                            stage = stage,
                        )
                    }
                }
            }
            sheet?.let { (s, slot) -> ProgramSheet(s, slot, onDismiss = { sheet = null }) }
        }
    }
}
