package com.carteltv.tv.ui.weather

import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.carteltv.tv.R
import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.weather.Hillshade
import com.carteltv.tv.data.weather.Lightning
import com.carteltv.tv.data.weather.Place
import com.carteltv.tv.data.weather.RadarFeed
import com.carteltv.tv.data.weather.SatelliteFeed
import com.carteltv.tv.data.weather.StormTracker
import com.carteltv.tv.data.weather.TileCache
import com.carteltv.tv.data.weather.WeatherUnits
import com.carteltv.tv.ui.components.awaitFocus
import com.carteltv.tv.ui.components.clickableTv
import com.carteltv.tv.ui.nav.ShellStart
import com.carteltv.tv.ui.nav.ShellTop
import com.carteltv.tv.ui.theme.PhosphorIcon
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import com.carteltv.tv.ui.theme.controlSurface
import com.carteltv.tv.ui.theme.floatingPane
import com.carteltv.tv.ui.theme.focusRing
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

/** Everything the radar needs, hoisted so the forecast preview and the full page share one timeline and viewport. */
@Stable
class RadarState {
    var manifest by mutableStateOf<RadarFeed.Manifest?>(null)
    var loading by mutableStateOf(true)
    var failed by mutableStateOf(false)
    var index by mutableIntStateOf(0)
    var playing by mutableStateOf(AppPreferences.weather.radarAutoPlay)
    var zoom by mutableIntStateOf(AppPreferences.weather.radarZoom)
    var centerLat by mutableDoubleStateOf(0.0)
    var centerLon by mutableDoubleStateOf(0.0)
    var panning by mutableStateOf(false)
    var opacity by mutableIntStateOf(AppPreferences.weather.radarOpacity)
    var frameMs by mutableIntStateOf(AppPreferences.weather.radarFrameMs)

    /** Echo shift per frame from [RadarNowcast]; null when the provider forecasts itself or there is no echo. */
    var nowcast by mutableStateOf<RadarMotion?>(null)
        private set

    val frames get() = manifest?.frames.orEmpty()
    val latestIndex get() = manifest?.latestIndex ?: 0
    val hasNowcast get() = manifest?.hasNowcast ?: false
    val supportsFlow get() = manifest?.provider == RadarFeed.Provider.LIBREWXR

    /** Extrapolated frames shown after the last observation, from [nowcast]. */
    val syntheticFrames get() = if (manifest?.hasNowcast == false && nowcast != null && frames.isNotEmpty()) RadarNowcast.STEPS else 0

    /** The timeline's length: observed and server-forecast frames, then the extrapolated ones. */
    val displayCount get() = frames.size + syntheticFrames

    /** [i]'s timestamp on the display timeline; extrapolated frames sit [FRAME_SEC] apart after the newest one. */
    fun displayTimeSec(i: Int): Long =
        if (i < frames.size) {
            frames[i].timeSec
        } else {
            frames.last().timeSec + (i - frames.lastIndex) * FRAME_SEC
        }

    fun recenter(p: Place) {
        centerLat = p.lat
        centerLon = p.lon
    }

    fun zoomBy(delta: Int) {
        zoom = (zoom + delta).coerceIn(RadarFeed.MIN_ZOOM, manifest?.provider?.maxZoom ?: RadarFeed.Provider.RAINVIEWER.maxZoom)
        AppPreferences.weather.radarZoom = zoom
    }

    fun step(delta: Int) {
        val n = displayCount
        if (n == 0) return
        playing = false
        index = ((index + delta) % n + n) % n
    }

    /** The loop's one action: play or pause, or one frame at a time when motion is off. */
    fun togglePlayback(reduceMotion: Boolean) {
        if (reduceMotion) step(1) else playing = !playing
    }

    /** Pan by fractions of a tile; the view stays inside the world. */
    fun pan(
        dxTiles: Double,
        dyTiles: Double,
    ) {
        val n = (1 shl zoom).toDouble()
        val x = worldX(centerLon, zoom) + dxTiles
        val y = (worldY(centerLat, zoom) + dyTiles).coerceIn(0.02 * n, 0.98 * n)
        centerLon = ((lonOf(x, zoom) + 540) % 360) - 180
        centerLat = latOf(y, zoom)
    }

    suspend fun load(
        lat: Double,
        lon: Double,
        force: Boolean = false,
    ) {
        val first = manifest == null
        if (first) loading = true
        val m = RadarFeed.manifest(force, RadarFeed.providerFor(lat, lon))
        if (m != null) {
            val changedProvider = manifest?.provider != m.provider
            if (changedProvider) zoom = zoom.coerceAtMost(m.provider.maxZoom)
            manifest = m
            failed = false
            nowcast = null
            // Keep the frame the viewer chose on an ordinary refresh; otherwise open on the newest observation,
            // never on a nowcast frame (those are stamped in the future and would read as "Latest").
            if (first || changedProvider || index !in m.frames.indices) index = m.latestIndex
        } else if (first) {
            failed = true
        }
        loading = false
    }

    /** Tracks the echoes between the two newest frames; cheap, and only needed where the server sends no nowcast. */
    suspend fun computeNowcast() {
        val m = manifest
        nowcast =
            if (m != null && !m.hasNowcast) {
                RadarNowcast.motion(m, zoom.coerceAtMost(m.provider.maxZoom), centerLat, centerLon)
            } else {
                null
            }
        if (index >= displayCount) index = frames.lastIndex.coerceAtLeast(0)
    }
}

/** Radar frames are ten minutes apart, provider-side; extrapolated frames follow the same cadence. */
private const val FRAME_SEC = 600L

internal fun worldX(
    lon: Double,
    z: Int,
) = (lon + 180.0) / 360.0 * (1 shl z)

internal fun worldY(
    lat: Double,
    z: Int,
): Double {
    val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
    return (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * (1 shl z)
}

internal fun lonOf(
    x: Double,
    z: Int,
) = x / (1 shl z) * 360.0 - 180.0

internal fun latOf(
    y: Double,
    z: Int,
) = Math.toDegrees(atan(sinh(PI * (1 - 2 * y / (1 shl z)))))

private const val TILT_OVERSCAN = 1.35f

/** Frame times the loop rests on its newest frame before going round again. */
private const val LOOP_END_HOLD_FRAMES = 3L

/** Frame times the loop waits for a frame's tiles before passing over it this round. */
private const val LOOP_FRAME_WAITS = 8
private val radarDecode = TileCache.png(sample = 2)

private suspend fun loadShade(
    z: Int,
    t: MapTile,
) {
    val url = RadarFeed.terrainUrl(z, t.x, t.ty)
    TileCache.load(url, key = "hs|$url", decode = Hillshade.render(z, t.ty))
}

private class MapTile(
    val tx: Int,
    val ty: Int,
    val x: Int,
)

private fun visibleTiles(
    w: Float,
    h: Float,
    tilePx: Float,
    z: Int,
    cx: Double,
    cy: Double,
): List<MapTile> {
    if (w <= 0f || h <= 0f) return emptyList()
    val n = 1 shl z
    val hw = w / 2 / tilePx
    val hh = h / 2 / tilePx
    val y0 = max(0, floor(cy - hh).toInt())
    val y1 = min(n - 1, floor(cy + hh).toInt())
    val out = ArrayList<MapTile>()
    for (tx in floor(cx - hw).toInt()..floor(cx + hw).toInt()) for (ty in y0..y1) out += MapTile(tx, ty, ((tx % n) + n) % n)
    return out
}

/**
 * Slippy map: street basemap, the RainViewer composite for the current frame, optional place names, lightning
 * strikes coloured by age, range rings and the home pin. Tiles are painted straight from [TileCache].
 */
@Composable
fun RadarMap(
    state: RadarState,
    place: Place,
    modifier: Modifier = Modifier,
    lightning: Boolean = false,
    lightningWindowMin: Int = 30,
    rings: Boolean = false,
    animate: Boolean = true,
    zoomOverride: Int? = null,
    staticLatest: Boolean = false,
    tilt: Float = 0f,
    arrows: Boolean = false,
    reduceMotion: Boolean = false,
    satellite: Boolean = false,
) {
    val density = LocalDensity.current.density
    var size by remember { mutableStateOf(IntSize.Zero) }
    val tilePx = 256f * density
    val m = state.manifest
    val z = (zoomOverride ?: state.zoom).coerceAtMost(m?.provider?.maxZoom ?: RadarFeed.Provider.RAINVIEWER.maxZoom)
    val cLat = if (staticLatest) place.lat else state.centerLat
    val cLon = if (staticLatest) place.lon else state.centerLon
    val tiles =
        remember(size, z, cLat, cLon, density) {
            visibleTiles(size.width.toFloat(), size.height.toFloat(), tilePx, z, worldX(cLon, z), worldY(cLat, z))
        }

    // Satellite tiles live on a shallower pyramid; a deeper map view scales the z6 tile up.
    val satZ = min(z, SatelliteFeed.MAX_ZOOM)
    val satPx = tilePx * (1 shl (z - satZ))
    var satTime by remember { mutableLongStateOf(SatelliteFeed.timeSec()) }
    val satTiles =
        remember(size, z, cLat, cLon, density, satellite) {
            if (!satellite) {
                emptyList()
            } else {
                visibleTiles(size.width.toFloat(), size.height.toFloat(), satPx, satZ, worldX(cLon, satZ), worldY(cLat, satZ))
            }
        }
    LaunchedEffect(satellite) {
        if (!satellite) return@LaunchedEffect
        while (true) {
            satTime = SatelliteFeed.timeSec()
            delay(5 * 60_000L)
        }
    }
    LaunchedEffect(satTiles, satTime, satellite) {
        if (!satellite || satTiles.isEmpty()) return@LaunchedEffect
        coroutineScope { satTiles.forEach { t -> launch { TileCache.load(SatelliteFeed.url(satZ, t.x, t.ty, satTime)) } } }
    }

    LaunchedEffect(tiles, m, arrows) {
        if (tiles.isEmpty()) return@LaunchedEffect
        coroutineScope {
            tiles.forEach { t -> launch { TileCache.load(RadarFeed.baseUrl(z, t.x, t.ty)) } }
            if (tilt > 0f) tiles.forEach { t -> launch { loadShade(z, t) } }
            if (m != null) {
                (if (staticLatest) listOf(m.frames[m.latestIndex]) else m.frames.asReversed()).forEach { f ->
                    tiles.forEach { t -> launch { TileCache.load(RadarFeed.radarUrl(m, f, z, t.x, t.ty, arrows), decode = radarDecode) } }
                }
            }
        }
    }

    LaunchedEffect(state.playing, m, tiles, state.frameMs, animate, arrows, reduceMotion, state.syntheticFrames) {
        val frames = m?.frames ?: return@LaunchedEffect
        if (!state.playing || !animate || reduceMotion || staticLatest || state.displayCount < 2) return@LaunchedEffect

        fun ready(i: Int) =
            i >= frames.size ||
                (tiles.isNotEmpty() && tiles.all { TileCache.peek(RadarFeed.radarUrl(m, frames[i], z, it.x, it.ty, arrows)) != null })
        // Runs round the timeline like a broadcast radar loop, resting on its last frame before starting over. A frame
        // whose tiles are still on the way (the first round after opening) is passed over rather than stopping the loop.
        var next = state.index
        while (isActive) {
            val n = state.displayCount
            if (n < 2) return@LaunchedEffect
            next = (next + 1) % n
            var loaded = ready(next)
            var waits = 0
            while (!loaded && waits < LOOP_FRAME_WAITS) {
                delay(state.frameMs.toLong())
                loaded = ready(next)
                waits++
            }
            if (!loaded) continue
            state.index = next
            delay(state.frameMs.toLong() * if (next == n - 1) LOOP_END_HOLD_FRAMES else 1)
        }
    }

    // Dissolve between frames instead of snapping, so the loop reads as moving weather rather than a slideshow.
    val fade = remember { Animatable(1f) }
    var shownIndex by remember { mutableIntStateOf(state.index) }
    var prevIndex by remember { mutableIntStateOf(state.index) }
    LaunchedEffect(state.index, reduceMotion) {
        if (state.index == shownIndex) {
            // A restart mid-dissolve cancels the animation, leaving the old frame half-mixed in.
            if (reduceMotion) fade.snapTo(1f)
            return@LaunchedEffect
        }
        prevIndex = shownIndex
        shownIndex = state.index
        if (reduceMotion) {
            fade.snapTo(1f)
            return@LaunchedEffect
        }
        fade.snapTo(0f)
        fade.animateTo(1f, tween((state.frameMs * 0.85f).toInt().coerceIn(120, 900), easing = LinearEasing))
    }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lightning) {
        while (lightning) {
            nowMs = System.currentTimeMillis()
            delay(5_000)
        }
    }
    val strikes =
        remember(Lightning.version, nowMs, lightning, lightningWindowMin) {
            if (!lightning) emptyList() else Lightning.snapshot().filter { nowMs - it.tMs <= lightningWindowMin * 60_000L }
        }

    val measurer = rememberTextMeasurer()
    val ringLabel = TextStyle(fontSize = ThemeSpec.Type.label, color = ThemeSemantics.textSecondary, fontWeight = FontWeight.Medium)
    val homeRim = ThemeSemantics.onMedia
    val homeGlare = ThemeSemantics.accentBright
    val ringColor = ThemeSemantics.textEmphatic.copy(alpha = 0.34f)
    val recent = ThemeSemantics.textEmphatic
    val glare = ThemeSemantics.accentBright
    val mid = ThemeSemantics.accent
    val old = ThemeSemantics.accent.copy(alpha = 0.5f)
    val stage = ThemeSemantics.stage

    // Map geometry is computed once per state change, not per pulse frame: the pulse lives in a small
    // overlay below, so painting all the tiles is not invalidated on every animation tick.
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    val cx = worldX(cLon, z)
    val cy = worldY(cLat, z)

    fun px(wx: Double) = ((wx - cx) * tilePx + w / 2).toFloat()

    fun py(wy: Double) = ((wy - cy) * tilePx + h / 2).toFloat()
    val hx = px(worldX(place.lon, z))
    val hy = py(worldY(place.lat, z))
    val pulseStrikes =
        if (lightning && !reduceMotion) {
            strikes.mapNotNull { s ->
                val age = (nowMs - s.tMs) / 60_000.0
                if (age >= 3) return@mapNotNull null
                val sx = px(worldX(s.lon, z))
                val sy = py(worldY(s.lat, z))
                if (sx < -20f || sy < -20f || sx > w + 20f || sy > h + 20f) return@mapNotNull null
                val c = if (age < 2) recent else glare
                PulseStrike(Offset(sx, sy), c, (if (age < 2) 4.5f else 3.2f) * density)
            }
        } else {
            emptyList()
        }

    val tilted =
        if (tilt > 0f) {
            Modifier
                .clipToBounds()
                .layout { measurable, c ->
                    val p =
                        measurable.measure(
                            Constraints.fixed((c.maxWidth * TILT_OVERSCAN).roundToInt(), (c.maxHeight * TILT_OVERSCAN).roundToInt()),
                        )
                    layout(c.maxWidth, c.maxHeight) { p.place((c.maxWidth - p.width) / 2, (c.maxHeight - p.height) / 2) }
                }.graphicsLayer {
                    rotationX = tilt
                    cameraDistance = 9f * density
                    transformOrigin = TransformOrigin(0.5f, 0.55f)
                }
        } else {
            Modifier
        }
    Box(modifier.then(tilted).onSizeChanged { size = it }) {
        Canvas(Modifier.fillMaxSize()) {
            TileCache.version
            drawRect(stage)

            fun paint(
                url: String,
                t: MapTile,
                alpha: Float,
                filter: ColorFilter? = null,
                shiftX: Float = 0f,
                shiftY: Float = 0f,
            ) {
                val bmp = TileCache.peek(url) ?: return
                val l = px(t.tx.toDouble()).roundToInt() + shiftX.roundToInt()
                val tp = py(t.ty.toDouble()).roundToInt() + shiftY.roundToInt()
                val r = px(t.tx + 1.0).roundToInt() + shiftX.roundToInt()
                val b = py(t.ty + 1.0).roundToInt() + shiftY.roundToInt()
                drawImage(
                    bmp,
                    dstOffset = IntOffset(l, tp),
                    dstSize = IntSize(r - l, b - tp),
                    alpha = alpha,
                    colorFilter = filter,
                    filterQuality = FilterQuality.Medium,
                )
            }
            tiles.forEach { paint(RadarFeed.baseUrl(z, it.x, it.ty), it, 1f) }
            if (satellite) {
                val scx = worldX(cLon, satZ)
                val scy = worldY(cLat, satZ)
                satTiles.forEach { t ->
                    val bmp = TileCache.peek(SatelliteFeed.url(satZ, t.x, t.ty, satTime)) ?: return@forEach
                    val l = ((t.tx - scx) * satPx + w / 2).roundToInt()
                    val tp = ((t.ty - scy) * satPx + h / 2).roundToInt()
                    drawImage(
                        bmp,
                        dstOffset = IntOffset(l, tp),
                        dstSize = IntSize(satPx.roundToInt(), satPx.roundToInt()),
                        alpha = 0.55f,
                        filterQuality = FilterQuality.Medium,
                    )
                }
            }
            if (tilt > 0f) tiles.forEach { paint("hs|" + RadarFeed.terrainUrl(z, it.x, it.ty), it, 0.8f) }
            val display = if (staticLatest) m?.latestIndex ?: 0 else state.index
            val extrapolated = (display - state.frames.lastIndex).coerceAtLeast(0)
            val shift = if (staticLatest) 0f to 0f else state.nowcast?.at(extrapolated) ?: (0f to 0f)
            val frame = m?.frames?.getOrNull(min(display, m.frames.lastIndex))
            val op = state.opacity / 100f
            val b = fade.value
            val before = if (b < 1f && !staticLatest && extrapolated == 0) m?.frames?.getOrNull(prevIndex) else null
            if (m != null && before != null && before !== frame) {
                tiles.forEach { paint(RadarFeed.radarUrl(m, before, z, it.x, it.ty, arrows), it, op) }
            }
            if (m != null && frame != null) {
                tiles.forEach {
                    paint(
                        RadarFeed.radarUrl(m, frame, z, it.x, it.ty, arrows),
                        it,
                        op * (if (before != null) b else 1f),
                        shiftX = shift.first * tilePx,
                        shiftY = shift.second * tilePx,
                    )
                }
            }

            if (rings) {
                val kmPerPx = 156.54303392 * cos(Math.toRadians(place.lat)) / (1 shl z) / density
                StormTracker.rings.forEach { km ->
                    val r = (km / kmPerPx).toFloat()
                    if (r < 14f || r > w * 2) return@forEach
                    drawCircle(
                        ringColor,
                        r,
                        Offset(hx, hy),
                        style =
                            Stroke(
                                1.2f * density,
                                pathEffect =
                                    PathEffect.dashPathEffect(floatArrayOf(6f * density, 6f * density)),
                            ),
                    )
                    val label = measurer.measure(WeatherUnits.distance(km.toDouble()), ringLabel)
                    drawText(label, topLeft = Offset(hx - label.size.width / 2f, hy - r - label.size.height - 2f * density))
                }
            }

            strikes.forEach { s ->
                val sx = px(worldX(s.lon, z))
                val sy = py(worldY(s.lat, z))
                if (sx < -20f || sy < -20f || sx > w + 20f || sy > h + 20f) return@forEach
                val age = (nowMs - s.tMs) / 60_000.0
                val c =
                    when {
                        age < 2 -> recent
                        age < 10 -> glare
                        age < 30 -> mid
                        else -> old
                    }
                val r = (if (age < 2) 4.5f else 3.2f) * density
                drawCircle(c.copy(alpha = 0.16f), r * 2.8f, Offset(sx, sy))
                drawCircle(c, r, Offset(sx, sy))
            }

            val hc = Offset(hx, hy)
            drawCircle(homeRim.copy(alpha = 0.35f), 10f * density, hc)
            drawCircle(homeRim, 8f * density, hc)
            drawCircle(homeGlare, 5.5f * density, hc)
        }
        if (pulseStrikes.isNotEmpty()) RadarPulseOverlay(pulseStrikes, density, Modifier.fillMaxSize())
    }
}

private fun frameClock(timeSec: Long): String = clockText(timeSec * 1000)

internal data class PulseStrike(
    val at: Offset,
    val color: Color,
    val radius: Float,
)

internal fun strikePulseAlpha(phase: Float): Float = (1f - phase) * 0.7f

internal fun strikePulseRadius(
    base: Float,
    phase: Float,
): Float = base * (1f + phase * 3f)

/**
 * The only composable that reads the pulse clock, and only while a fresh strike is on the map. Keeping it separate
 * means the tile Canvas underneath is not recomposed and redrawn on every animation frame.
 */
@Composable
private fun RadarPulseOverlay(
    strikes: List<PulseStrike>,
    density: Float,
    modifier: Modifier = Modifier,
) {
    val phase by rememberInfiniteTransition(label = "radarPulse").animateFloat(
        0f,
        1f,
        infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse",
    )
    Canvas(modifier.fillMaxSize()) {
        strikes.forEach { s ->
            drawCircle(
                s.color.copy(alpha = strikePulseAlpha(phase)),
                strikePulseRadius(s.radius, phase),
                s.at,
                style = Stroke(1.5f * density),
            )
        }
    }
}

/** The live HUD panels' corner: the house panel radius, not a softer one. */
private val HudShape = RoundedCornerShape(ThemeSpec.Card.cornerLg)

/** The radar page's control glyphs. */
private enum class Glyph { PLAY, PAUSE, PREV, NEXT, PLUS, MINUS, PAN, HOME, BOLT, ARROWS, TOOLS, CUBE, GLOBE }

private fun radarIcon(g: Glyph): Int =
    when (g) {
        Glyph.PLAY -> R.drawable.ph_play
        Glyph.PAUSE -> R.drawable.ph_pause
        Glyph.PREV -> R.drawable.ph_skip_back
        Glyph.NEXT -> R.drawable.ph_skip_forward
        Glyph.PLUS -> R.drawable.ph_plus
        Glyph.MINUS -> R.drawable.ph_minus
        Glyph.PAN -> R.drawable.ph_hand_grabbing
        Glyph.HOME -> R.drawable.ph_house
        Glyph.BOLT -> R.drawable.ph_lightning
        Glyph.ARROWS -> R.drawable.ph_arrows_out
        Glyph.TOOLS -> R.drawable.ph_wrench
        Glyph.CUBE -> R.drawable.ph_cube
        Glyph.GLOBE -> R.drawable.ph_globe
    }

/**
 * One map control in the house control language ([controlSurface]) on the map's scrim. A [label] shows whenever it is
 * given, so the control's width follows its state, never its focus.
 */
@Composable
private fun RadarControl(
    glyph: Glyph,
    modifier: Modifier = Modifier,
    label: String? = null,
    primary: Boolean = false,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val selected = primary || active
    val ink = ThemeSemantics.controlInk(focused, selected)
    Row(
        modifier
            .controlSurface(focused, selected, pressed, rest = ThemeSemantics.scrimChip)
            .onFocusChanged { focused = it.isFocused }
            .clickableTv(interaction, onClick = onClick)
            .padding(ThemeSpec.Space.cozy),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
    ) {
        if (label != null) Text(label, fontSize = ThemeSpec.Type.meta, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1)
        PhosphorIcon(radarIcon(glyph), ink, GlyphSize)
    }
}

private val GlyphSize = 24.dp

/** One entry of the map tools strip. */
private class MapTool(
    val glyph: Glyph,
    val label: String,
    val active: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * The map tools as one strip of glyphs under the tools button, with the focused tool's name as the caption beneath:
 * nothing changes width as focus moves, and the strip stays clear of the transport panel at the foot of the map.
 */
@Composable
private fun MapToolsPane(
    tools: List<MapTool>,
    firstFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    var focusedTool by remember { mutableIntStateOf(0) }
    // As wide as the strip: a long caption ellipsises instead of widening the pane.
    Column(
        modifier.floatingPane(HudShape).padding(ThemeSpec.Space.md).width(IntrinsicSize.Min),
        verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm)) {
            tools.forEachIndexed { i, tool ->
                RadarControl(
                    tool.glyph,
                    (if (i == 0) Modifier.focusRequester(firstFocus) else Modifier).onFocusChanged { if (it.isFocused) focusedTool = i },
                    active = tool.active,
                    onClick = tool.onClick,
                )
            }
        }
        Text(
            tools[focusedTool.coerceAtMost(tools.lastIndex)].label,
            fontSize = ThemeSpec.Type.meta,
            fontWeight = FontWeight.SemiBold,
            color = ThemeSemantics.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Echo level at the home pin for every loaded frame (-1 = frame not loaded yet); drives the timeline bars. */
private fun levelsAtHome(
    state: RadarState,
    place: Place,
    arrows: Boolean = false,
): List<Int> {
    val m = state.manifest ?: return emptyList()
    val z = state.zoom.coerceAtMost(m.provider.maxZoom)
    val n = 1 shl z
    val wx = worldX(place.lon, z)
    val wy = worldY(place.lat, z)
    val tx = ((floor(wx).toInt() % n) + n) % n
    val ty = floor(wy).toInt().coerceIn(0, n - 1)
    return m.frames.map { f ->
        val bmp = TileCache.peek(RadarFeed.radarUrl(m, f, z, tx, ty, arrows)) ?: return@map -1
        val px = ((wx - floor(wx)) * bmp.width).toInt().coerceIn(0, bmp.width - 1)
        val py = ((wy - floor(wy)) * bmp.height).toInt().coerceIn(0, bmp.height - 1)
        RadarFeed.level(bmp.asAndroidBitmap().getPixel(px, py), m.provider)
    }
}

private fun levelColor(
    level: Int,
    provider: RadarFeed.Provider,
): Color {
    val palette = RadarFeed.legend(provider)
    return Color(palette[(level - 1).coerceIn(0, palette.lastIndex)])
}

/** One bar per frame; height and colour both encode the echo at the home pin, so intensity never rests on colour alone. */
@Composable
private fun RadarTimeline(
    state: RadarState,
    levels: List<Int>,
    modifier: Modifier = Modifier,
) {
    val frames = state.frames
    if (frames.isEmpty()) return
    val provider = state.manifest?.provider ?: RadarFeed.Provider.LIBREWXR
    val count = state.displayCount
    val nowcastCount = state.manifest?.nowcast?.size ?: 0
    // Where the future starts: the server's nowcast frames, or our own extrapolated ones.
    val firstFuture =
        when {
            state.syntheticFrames > 0 -> frames.size
            nowcastCount > 0 -> frames.size - nowcastCount
            else -> -1
        }
    val tailLevel = levels.lastOrNull() ?: -1
    Column(modifier) {
        if (firstFuture >= 0) {
            // A forecast stamp is not live: red here would claim it is.
            Text(
                stringResource(R.string.weather_forecast),
                fontSize = ThemeSpec.Type.label,
                fontWeight = FontWeight.SemiBold,
                color = ThemeSemantics.accentBright,
                maxLines = 1,
                modifier = Modifier.align(Alignment.End),
            )
            Spacer(Modifier.height(ThemeSpec.Space.xs))
        }
        Box(Modifier.fillMaxWidth().height(40.dp)) {
            Row(
                Modifier.fillMaxWidth().height(40.dp),
                horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.xs),
                verticalAlignment = Alignment.Bottom,
            ) {
                repeat(count) { i ->
                    val cur = i == state.index
                    val future = firstFuture >= 0 && i >= firstFuture
                    val lv = if (i < frames.size) levels.getOrElse(i) { -1 } else tailLevel
                    // Thin bars keep straight ends.
                    val tint =
                        if (lv > 0) {
                            levelColor(lv, provider)
                        } else if (cur) {
                            ThemeSemantics.accent
                        } else {
                            ThemeSemantics.textEmphatic
                        }
                    val h =
                        if (lv > 0) {
                            (12 + lv * 3).dp
                        } else if (cur) {
                            12.dp
                        } else {
                            8.dp
                        }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(h)
                            .background(
                                tint.copy(
                                    alpha =
                                        if (cur) {
                                            1f
                                        } else if (future) {
                                            0.3f
                                        } else if (lv > 0) {
                                            0.6f
                                        } else {
                                            0.25f
                                        },
                                ),
                            ).then(
                                if (cur &&
                                    lv > 0
                                ) {
                                    Modifier.border(ThemeSpec.Focus.ringWidth, ThemeSemantics.textEmphatic)
                                } else {
                                    Modifier
                                },
                            ),
                    )
                }
            }
            // Non-colour cue: a dashed rule at the observed / forecast boundary.
            if (firstFuture >= 0) {
                Canvas(Modifier.matchParentSize()) {
                    val x = size.width * firstFuture / count.toFloat()
                    drawLine(
                        ThemeSemantics.textEmphatic.copy(alpha = 0.7f),
                        Offset(x, 0f),
                        Offset(x, size.height),
                        strokeWidth = 1.5f.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f.dp.toPx(), 4f.dp.toPx())),
                    )
                }
            }
        }
        Spacer(Modifier.height(ThemeSpec.Space.sm))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(frameClock(frames.first().timeSec), fontSize = ThemeSpec.Type.label, color = ThemeSemantics.textSecondary, maxLines = 1)
            Text(
                frameClock(state.displayTimeSec(count - 1)),
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.textSecondary,
                maxLines = 1,
            )
        }
    }
}

/** The legend's colour ramp and the readout's swatch share one height, so the swatch reads as a cut of the ramp. */
private val LegendBar = 8.dp

@Composable
private fun RadarLegend(
    provider: RadarFeed.Provider,
    modifier: Modifier = Modifier,
) {
    Column(modifier.width(220.dp)) {
        Box(
            Modifier.fillMaxWidth().height(LegendBar).background(
                Brush.horizontalGradient(
                    RadarFeed.legend(provider).map {
                        Color(it)
                    },
                ),
            ),
        )
        Spacer(Modifier.height(ThemeSpec.Space.sm))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                stringResource(R.string.radar_dbz_min),
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.textSecondary,
                maxLines = 1,
            )
            Text(
                stringResource(R.string.radar_dbz_max),
                fontSize = ThemeSpec.Type.label,
                color = ThemeSemantics.textSecondary,
                maxLines = 1,
            )
        }
    }
}

/** The map's scale on its own badge, so it reads over a light basemap as well as a dark one. */
@Composable
private fun ScaleBar(
    zoom: Int,
    lat: Double,
    modifier: Modifier = Modifier,
) {
    val kmPerDp = 156.54303392 * cos(Math.toRadians(lat)) / (1 shl zoom)
    val unitPerDp = WeatherUnits.distanceIn(kmPerDp)
    val raw = 90 * unitPerDp
    val mag = 10.0.pow(floor(log10(raw)))
    val nice = listOf(5.0, 2.0, 1.0).map { it * mag }.first { it <= raw }
    val widthDp = (nice / unitPerDp).toFloat()
    val label =
        stringResource(
            R.string.radar_scale_label,
            if (nice >=
                1
            ) {
                nice.roundToInt().toString()
            } else {
                "%.1f".format(nice)
            },
            WeatherUnits.distanceSymbol,
        )
    Column(modifier.mapBadgeSurface(), horizontalAlignment = Alignment.End) {
        Text(label, fontSize = ThemeSpec.Type.label, fontWeight = FontWeight.SemiBold, color = ThemeSemantics.textEmphatic, maxLines = 1)
        Spacer(Modifier.height(ThemeSpec.Space.xs))
        // The scale rule is a thin bar: straight ends.
        Box(Modifier.width(widthDp.dp).height(5.dp).border(width = ThemeSpec.Focus.ringWidth, color = ThemeSemantics.textEmphatic))
    }
}

private val MapBadgeShape = ThemeSpec.Card.tagShape

/** The scrim a label stands on over a map, so it reads on any basemap. */
private fun Modifier.mapBadgeSurface(): Modifier =
    clip(MapBadgeShape)
        .background(ThemeSemantics.scrimChip)
        .padding(horizontal = ThemeSpec.Space.cozy, vertical = ThemeSpec.Space.sm)

/** A label that sits on top of a map; [dot] marks a status (loading, unavailable) in its colour. */
@Composable
internal fun MapBadge(
    text: String,
    modifier: Modifier = Modifier,
    dot: Color? = null,
) {
    Row(
        modifier.mapBadgeSurface(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(ThemeSpec.Space.sm))
        }
        Text(text, fontSize = ThemeSpec.Type.meta, color = ThemeSemantics.textEmphatic, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Layer name, place and the one time that matters; rain over the pin only appears when there is some. */
@Composable
private fun RadarReadout(
    state: RadarState,
    place: Place,
    levels: List<Int>,
    strikes: Int?,
    modifier: Modifier = Modifier,
) {
    val synthetic = state.index >= state.frames.size
    val timeSec = if (state.frames.isEmpty()) 0L else state.displayTimeSec(min(state.index, state.displayCount - 1))
    val latest = state.index == state.latestIndex
    val deltaMin = if (state.frames.isEmpty()) 0 else ((System.currentTimeMillis() / 1000 - timeSec) / 60).toInt()
    val future = deltaMin < -1
    val here = (if (synthetic) levels.lastOrNull() else levels.getOrNull(state.index))?.takeIf { it > 0 }
    val provider = state.manifest?.provider ?: RadarFeed.Provider.LIBREWXR
    Column(modifier.floatingPane(HudShape).padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.cozy)) {
        Row {
            Text(
                stringResource(R.string.radar_title),
                fontSize = ThemeSpec.Type.title,
                fontWeight = FontWeight.Bold,
                color = ThemeSemantics.textEmphatic,
                maxLines = 1,
                modifier = Modifier.alignByBaseline(),
            )
            Spacer(Modifier.width(ThemeSpec.Space.sm))
            Text(
                place.shortLabel,
                fontSize = ThemeSpec.Type.body,
                color = ThemeSemantics.textSecondary,
                maxLines = 1,
                modifier = Modifier.alignByBaseline(),
            )
        }
        if (state.frames.isNotEmpty()) {
            Spacer(Modifier.height(ThemeSpec.Space.xs))
            Row {
                Text(
                    frameClock(timeSec),
                    fontSize = ThemeSpec.Type.titleL,
                    fontWeight = FontWeight.SemiBold,
                    color = ThemeSemantics.textEmphatic,
                    maxLines = 1,
                    modifier = Modifier.alignByBaseline(),
                )
                Spacer(Modifier.width(ThemeSpec.Space.sm))
                Text(
                    when {
                        latest -> stringResource(R.string.radar_latest)
                        future -> stringResource(R.string.radar_forecast_in, -deltaMin)
                        else -> stringResource(R.string.radar_min_ago, deltaMin.coerceAtLeast(0))
                    },
                    fontSize = ThemeSpec.Type.meta,
                    // Only "Latest" is live; a forecast stamp reads as a forecast, in the bright accent.
                    color =
                        if (latest) {
                            ThemeSemantics.live
                        } else if (future) {
                            ThemeSemantics.accentBright
                        } else {
                            ThemeSemantics.textSecondary
                        },
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.alignByBaseline(),
                )
            }
        }
        if (here != null) {
            Spacer(Modifier.height(ThemeSpec.Space.sm))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(LegendBar).background(levelColor(here, provider)))
                Spacer(Modifier.width(ThemeSpec.Space.sm))
                Text(
                    stringResource(
                        if (future) R.string.radar_here_forecast else R.string.radar_here_at,
                        stringResource(RadarFeed.intensityRes(here)),
                        RadarFeed.dbz(here),
                    ),
                    fontSize = ThemeSpec.Type.meta,
                    color = ThemeSemantics.textPrimary,
                    maxLines = 1,
                )
            }
        }
        if (strikes != null) {
            Spacer(Modifier.height(ThemeSpec.Space.xs))
            Text(
                stringResource(R.string.radar_strikes, strikes),
                fontSize = ThemeSpec.Type.meta,
                color = ThemeSemantics.textSecondary,
                maxLines = 1,
            )
        }
    }
}

private fun coord(
    v: Double,
    pos: String,
    neg: String,
) = "%.2f°%s".format(abs(v), if (v >= 0) pos else neg)

@Composable
fun RadarPage(
    state: RadarState,
    place: Place,
    showLightning: Boolean,
    feedOn: Boolean,
    onToggleLightning: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val playFocus = remember { FocusRequester() }
    val mapFocus = remember { FocusRequester() }
    val toolsFocus = remember { FocusRequester() }
    val firstToolFocus = remember { FocusRequester() }
    var mapFocused by remember { mutableStateOf(false) }
    var showArrows by remember { mutableStateOf(false) }
    var satellite by remember { mutableStateOf(false) }
    var toolsOpen by remember { mutableStateOf(false) }
    var storm3d by remember { mutableStateOf(false) }
    var layerOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val reduceMotion =
        remember {
            Settings.Global
                .getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) ==
                0f
        }
    val strikeCount =
        if (showLightning) {
            remember(Lightning.version) {
                Lightning.snapshot().count {
                    System.currentTimeMillis() - it.tMs <=
                        30 * 60_000L
                }
            }
        } else {
            null
        }
    val levels =
        remember(TileCache.version, state.manifest, state.zoom, place.lat, place.lon, showArrows) { levelsAtHome(state, place, showArrows) }

    // The page opens on the loop's play control. A layer over the map (the tools, panning, Storm 3D) takes focus
    // while it is open and hands it back to the tools button that opened it.
    LaunchedEffect(Unit) { playFocus.awaitFocus() }
    LaunchedEffect(state.panning, toolsOpen, storm3d) {
        when {
            state.panning -> mapFocus.awaitFocus()
            toolsOpen -> firstToolFocus.awaitFocus()
            storm3d -> Unit
            layerOpen -> toolsFocus.awaitFocus()
        }
        layerOpen = state.panning || toolsOpen || storm3d
    }
    LaunchedEffect(reduceMotion) { if (reduceMotion) state.playing = false }
    BackHandler(enabled = state.panning) { state.panning = false }
    BackHandler(enabled = toolsOpen && !state.panning) { toolsOpen = false }

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .focusRing(mapFocused, RectangleShape)
                .focusRequester(mapFocus)
                .onFocusChanged { mapFocused = it.isFocused }
                .focusable(enabled = state.panning)
                .onPreviewKeyEvent { ev ->
                    if (!state.panning || ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.DirectionLeft -> {
                            state.pan(-0.22, 0.0)
                            true
                        }

                        Key.DirectionRight -> {
                            state.pan(0.22, 0.0)
                            true
                        }

                        Key.DirectionUp -> {
                            state.pan(0.0, -0.22)
                            true
                        }

                        Key.DirectionDown -> {
                            state.pan(0.0, 0.22)
                            true
                        }

                        Key.DirectionCenter, Key.Enter -> {
                            state.panning = false
                            true
                        }

                        else -> {
                            false
                        }
                    }
                },
        ) {
            RadarMap(
                state,
                place,
                Modifier.fillMaxSize(),
                lightning = showLightning,
                lightningWindowMin = 30,
                tilt = 0f,
                arrows = showArrows,
                reduceMotion = reduceMotion,
                satellite = satellite,
            )

            if (state.panning) {
                Canvas(Modifier.align(Alignment.Center).size(44.dp)) {
                    val c = ThemeSemantics.onMedia.copy(alpha = 0.85f)
                    val mid = Offset(size.width / 2, size.height / 2)
                    val gap = 8.dp.toPx()
                    val sw = 1.6.dp.toPx()
                    drawLine(c, Offset(0f, mid.y), Offset(mid.x - gap, mid.y), sw)
                    drawLine(c, Offset(mid.x + gap, mid.y), Offset(size.width, mid.y), sw)
                    drawLine(c, Offset(mid.x, 0f), Offset(mid.x, mid.y - gap), sw)
                    drawLine(c, Offset(mid.x, mid.y + gap), Offset(mid.x, size.height), sw)
                }
            }

            if (state.loading || state.failed || state.frames.isEmpty()) {
                MapBadge(
                    if (state.loading) stringResource(R.string.radar_loading) else stringResource(R.string.radar_unavailable),
                    Modifier.align(Alignment.Center),
                    dot = if (state.loading) ThemeSemantics.accent else ThemeSemantics.warning,
                )
            }
        }

        if (storm3d) {
            // RadarMap stays composed underneath: it keeps prefetching tiles and driving playback for the 3D scene.
            Storm3DView(state, place, reduceMotion, onDismiss = { storm3d = false })
        } else {
            // The map bleeds under the shell bar; the HUD keeps to the page's content edges.
            RadarReadout(
                state,
                place,
                levels,
                strikeCount,
                Modifier.align(Alignment.TopStart).padding(start = ShellStart, top = ShellTop),
            )

            Column(
                Modifier.align(Alignment.TopEnd).padding(end = ThemeSpec.Safe.horizontal, top = ShellTop),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(ThemeSpec.Space.sm),
            ) {
                RadarControl(
                    Glyph.TOOLS,
                    Modifier.focusRequester(toolsFocus),
                    label = stringResource(if (toolsOpen) R.string.radar_close_tools else R.string.radar_map_tools),
                    active = toolsOpen,
                ) { toolsOpen = !toolsOpen }
                if (toolsOpen) {
                    MapToolsPane(
                        buildList {
                            add(MapTool(Glyph.PLUS, stringResource(R.string.radar_zoom_in)) { state.zoomBy(1) })
                            add(MapTool(Glyph.MINUS, stringResource(R.string.radar_zoom_out)) { state.zoomBy(-1) })
                            add(
                                MapTool(Glyph.PAN, stringResource(R.string.radar_pan)) {
                                    state.panning = true
                                    toolsOpen = false
                                },
                            )
                            add(
                                MapTool(Glyph.CUBE, stringResource(R.string.radar_storm_3d)) {
                                    storm3d = true
                                    toolsOpen = false
                                },
                            )
                            add(MapTool(Glyph.HOME, stringResource(R.string.radar_recenter)) { state.recenter(place) })
                            add(
                                MapTool(
                                    Glyph.GLOBE,
                                    stringResource(if (satellite) R.string.radar_hide_satellite else R.string.radar_show_satellite),
                                    active = satellite,
                                ) { satellite = !satellite },
                            )
                            if (feedOn) {
                                add(
                                    MapTool(
                                        Glyph.BOLT,
                                        stringResource(if (showLightning) R.string.radar_hide_lightning else R.string.radar_show_lightning),
                                        active = showLightning,
                                        onClick = onToggleLightning,
                                    ),
                                )
                            }
                            if (state.supportsFlow) {
                                add(
                                    MapTool(
                                        Glyph.ARROWS,
                                        stringResource(if (showArrows) R.string.radar_hide_motion else R.string.radar_show_motion),
                                        active = showArrows,
                                    ) { showArrows = !showArrows },
                                )
                            }
                        },
                        firstToolFocus,
                    )
                }
                if (state.panning) {
                    MapBadge(stringResource(R.string.radar_pan_hint), dot = ThemeSemantics.accent)
                    MapBadge("${coord(state.centerLat, "N", "S")}  ${coord(state.centerLon, "E", "W")}")
                }
            }

            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = ShellStart, end = ThemeSpec.Safe.horizontal, bottom = ThemeSpec.Safe.vertical),
            ) {
                ScaleBar(
                    state.zoom.coerceAtMost(state.manifest?.provider?.maxZoom ?: RadarFeed.Provider.RAINVIEWER.maxZoom),
                    state.centerLat,
                )
                Spacer(Modifier.height(ThemeSpec.Space.md))
                RadarTransport(state, levels, showLightning, satellite, reduceMotion, playFocus)
            }
        }
    }
}

/** The loop's controls beside its timeline and legend, with the feeds' attribution under them. */
@Composable
private fun RadarTransport(
    state: RadarState,
    levels: List<Int>,
    showLightning: Boolean,
    satellite: Boolean,
    reduceMotion: Boolean,
    playFocus: FocusRequester,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .floatingPane(HudShape)
            .padding(horizontal = ThemeSpec.Space.md, vertical = ThemeSpec.Space.cozy),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadarControl(
                when {
                    reduceMotion -> Glyph.NEXT
                    state.playing -> Glyph.PAUSE
                    else -> Glyph.PLAY
                },
                Modifier.focusRequester(playFocus),
                primary = true,
                label = if (reduceMotion) stringResource(R.string.radar_next_frame) else null,
            ) { state.togglePlayback(reduceMotion) }
            Spacer(Modifier.width(ThemeSpec.Space.sm))
            RadarControl(Glyph.PREV) { state.step(-1) }
            Spacer(Modifier.width(ThemeSpec.Space.sm))
            RadarControl(Glyph.NEXT) { state.step(1) }
            Spacer(Modifier.width(ThemeSpec.Space.lg))
            RadarTimeline(state, levels, Modifier.weight(1f))
            Spacer(Modifier.width(ThemeSpec.Space.lg))
            RadarLegend(state.manifest?.provider ?: RadarFeed.Provider.LIBREWXR)
        }
        Spacer(Modifier.height(ThemeSpec.Space.sm))
        Text(
            (state.manifest?.provider ?: RadarFeed.Provider.RAINVIEWER).attribution +
                (if (showLightning) stringResource(R.string.radar_lightning_credit) else "") +
                (if (satellite) stringResource(R.string.radar_satellite_credit) else ""),
            fontSize = ThemeSpec.Type.label,
            color = ThemeSemantics.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
