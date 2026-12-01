package com.carteltv.tv.ui.browser

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Patterns
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.carteltv.tv.R
import com.carteltv.tv.ui.components.ActionButton
import com.carteltv.tv.ui.components.EmptyState
import com.carteltv.tv.ui.components.TvTextField
import com.carteltv.tv.ui.components.tryFocus
import com.carteltv.tv.ui.nav.HideBarWhile
import com.carteltv.tv.ui.theme.ThemeSemantics
import com.carteltv.tv.ui.theme.ThemeSpec
import kotlin.math.roundToInt

private const val SEARCH_URL = "https://www.google.com/search?q="

private val ProgressHeight = 2.dp

/** The cursor ring, around a square centre dot: small enough to aim, wide enough to see. */
private val CursorSize = 18.dp
private val CursorDot = 4.dp

/** First arrow press moves this far, a held arrow this much further. */
private val CursorStep = 24.dp
private val CursorHeldStep = 60.dp

/** The D-pad keys the virtual cursor answers; the page's own key navigation never sees them. */
private fun isPointerKey(code: Int): Boolean =
    code in
        setOf(
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_MEDIA_REWIND,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            KeyEvent.KEYCODE_CHANNEL_UP,
            KeyEvent.KEYCODE_CHANNEL_DOWN,
        )

/** A WebView whose D-pad goes to the screen's virtual cursor instead of the page's link navigation. */
private class PointerWebView(
    context: Context,
    val onKey: (KeyEvent) -> Boolean,
) : WebView(context) {
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (isPointerKey(event.keyCode) && onKey(event)) return true
        return super.dispatchKeyEvent(event)
    }
}

/** A web address as typed, given https when it names no scheme; anything that is not an address is searched. */
private fun addressOf(input: String): String? {
    val text = input.trim()
    if (text.isEmpty()) return null
    val scheme = Uri.parse(text).scheme?.lowercase()
    return when {
        scheme == "http" || scheme == "https" -> text
        ' ' !in text && Patterns.WEB_URL.matcher(text).matches() -> "https://$text"
        else -> SEARCH_URL + Uri.encode(text)
    }
}

/**
 * A web browser filling the screen under its address field. The remote's Back goes back a page, and from the
 * first page leaves the browser. The page and its history outlive a trip to another section.
 */
@Composable
fun BrowserScreen() {
    HideBarWhile()
    val address = rememberTextFieldState()
    val fieldFocus = remember { FocusRequester() }
    val pageFocus = remember { FocusRequester() }
    // Bumped by each address sent from the field; the page then takes focus once it is laid out.
    var pageEntry by remember { mutableIntStateOf(0) }
    var fieldFocused by remember { mutableStateOf(false) }
    var url by rememberSaveable { mutableStateOf<String?>(null) }
    // Written as the page view is let go, read when it is built again: the open page and its back list.
    val history = rememberSaveable { Bundle() }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(100) }
    var crashed by remember { mutableStateOf(false) }
    // Bumped to build a fresh page view after the renderer has gone.
    var generation by remember { mutableIntStateOf(0) }
    var fullscreen by remember { mutableStateOf<Pair<View, WebChromeClient.CustomViewCallback>?>(null) }
    // The virtual cursor, in px local to the page view, and the page view's size.
    var cursor by remember { mutableStateOf(Offset.Zero) }
    var pageSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val resources = LocalContext.current.resources

    LaunchedEffect(url) {
        url?.let { address.setTextAndPlaceCursorAtEnd(it) }
    }
    LaunchedEffect(Unit) { fieldFocus.tryFocus() }
    LaunchedEffect(pageEntry) {
        if (pageEntry == 0) return@LaunchedEffect
        withFrameNanos {}
        cursor = Offset(pageSize.width / 2f, pageSize.height / 2f)
        pageFocus.tryFocus()
    }
    LifecycleResumeEffect(webView) {
        webView?.onResume()
        onPauseOrDispose {
            webView?.let {
                it.onPause()
                if (!crashed) it.saveState(history)
            }
        }
    }
    BackHandler(enabled = canGoBack && fullscreen == null) { webView?.goBack() }
    BackHandler(enabled = fullscreen != null) { fullscreen?.second?.onCustomViewHidden() }

    val open = { input: String ->
        addressOf(input)?.let { target ->
            url = target
            history.clear()
            webView?.loadUrl(target)
            pageEntry++
        }
    }
    // The cursor's answer to the page's D-pad: arrows move it (a held arrow moves it further), the
    // select and scroll keys are taken here so the page's own key navigation never runs.
    val handlePageKey = handler@{ event: KeyEvent ->
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (event.action != KeyEvent.ACTION_DOWN) return@handler true
                val step = with(density) { (if (event.repeatCount == 0) CursorStep else CursorHeldStep).toPx() }
                val dx =
                    when (event.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> -step
                        KeyEvent.KEYCODE_DPAD_RIGHT -> step
                        else -> 0f
                    }
                val dy =
                    when (event.keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP -> -step
                        KeyEvent.KEYCODE_DPAD_DOWN -> step
                        else -> 0f
                    }
                cursor =
                    Offset(
                        (cursor.x + dx).coerceIn(0f, pageSize.width.toFloat()),
                        (cursor.y + dy).coerceIn(0f, pageSize.height.toFloat()),
                    )
                // At the page's top edge, Up belongs to the address field above it.
                if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP && cursor.y == 0f) fieldFocus.tryFocus()
                true
            }

            KeyEvent.KEYCODE_DPAD_CENTER -> {
                if (event.action != KeyEvent.ACTION_DOWN) return@handler true
                // A real tap at the cursor: a touch, so links, buttons and fields all behave.
                webView?.let { view ->
                    val now = SystemClock.uptimeMillis()
                    val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, cursor.x, cursor.y, 0)
                    val up = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, cursor.x, cursor.y, 0)
                    view.dispatchTouchEvent(down)
                    view.dispatchTouchEvent(up)
                    down.recycle()
                    up.recycle()
                }
                true
            }

            KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                if (event.action != KeyEvent.ACTION_DOWN) return@handler true
                // Roughly a screenful at a time, in CSS px; the content scrolls under the cursor.
                webView?.let { view ->
                    val cssHeight = (view.height / resources.displayMetrics.density).toInt()
                    val forward =
                        event.keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ||
                            event.keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN
                    val dy = (cssHeight * 0.8f).roundToInt() * (if (forward) 1 else -1)
                    view.evaluateJavascript("window.scrollBy({top: $dy, behavior: 'smooth'})", null)
                }
                true
            }

            else -> {
                false
            }
        }
    }
    val shownProgress by animateFloatAsState(progress / 100f, ThemeSpec.Motion.tweenMid(), label = "pageProgress")
    val accent = ThemeSemantics.accent

    Column(Modifier.fillMaxSize().padding(top = ThemeSpec.Safe.vertical)) {
        Row(
            Modifier.padding(horizontal = ThemeSpec.Safe.horizontal),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ThemeSpec.Space.md),
        ) {
            // The field leads the row: Left and Right move its caret, and only leave it once the caret is at an end.
            TvTextField(
                state = address,
                modifier =
                    Modifier
                        .weight(1f)
                        .onFocusChanged { fieldFocused = it.hasFocus }
                        // Down leaves the field for the page; the cursor waits where it was.
                        .onPreviewKeyEvent { event ->
                            if (event.key == Key.DirectionDown && event.type == KeyEventType.KeyDown && fieldFocused) {
                                pageFocus.tryFocus()
                                true
                            } else {
                                false
                            }
                        },
                hint = stringResource(R.string.browser_address_hint),
                label = stringResource(R.string.browser_address_hint),
                keyboardOptions =
                    KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                onKeyboardAction = { open(address.text.toString()) },
                requester = fieldFocus,
            )
            if (url != null && !crashed) {
                ActionButton(stringResource(R.string.browser_reload), filled = false) { webView?.reload() }
            }
        }
        Box(
            Modifier
                .padding(top = ThemeSpec.Space.md)
                .fillMaxWidth()
                .height(ProgressHeight)
                .drawBehind {
                    if (progress < 100) drawRect(accent, size = Size(size.width * shownProgress, size.height))
                },
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val page = url
            when {
                crashed -> {
                    EmptyState(
                        title = stringResource(R.string.browser_crashed_title),
                        hint = stringResource(R.string.browser_crashed_body),
                        icon = R.drawable.ph_globe,
                        actionLabel = stringResource(R.string.browser_reload),
                        onAction = {
                            crashed = false
                            generation++
                        },
                    )
                }

                page != null -> {
                    key(generation) {
                        AndroidView(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .onSizeChanged { size ->
                                        pageSize = size
                                        if (cursor == Offset.Zero && size != IntSize.Zero) {
                                            cursor = Offset(size.width / 2f, size.height / 2f)
                                        }
                                    }.focusRequester(pageFocus),
                            factory = { ctx ->
                                PointerWebView(ctx) { handlePageKey(it) }.apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.allowContentAccess = false
                                    settings.useWideViewPort = true
                                    webViewClient =
                                        object : WebViewClient() {
                                            // Other schemes (intent:, market:, tel:) would hand the page's choice to another app.
                                            override fun shouldOverrideUrlLoading(
                                                view: WebView,
                                                request: WebResourceRequest,
                                            ): Boolean = request.url.scheme?.lowercase() !in setOf("http", "https")

                                            override fun onPageStarted(
                                                view: WebView,
                                                started: String?,
                                                favicon: Bitmap?,
                                            ) {
                                                progress = 0
                                            }

                                            // The page reports Up it had no use for at its top edge; the address field is above it.
                                            override fun onUnhandledKeyEvent(
                                                view: WebView,
                                                event: KeyEvent,
                                            ) {
                                                if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                                                    fieldFocus.tryFocus()
                                                } else {
                                                    super.onUnhandledKeyEvent(view, event)
                                                }
                                            }

                                            override fun doUpdateVisitedHistory(
                                                view: WebView,
                                                visited: String?,
                                                isReload: Boolean,
                                            ) {
                                                canGoBack = view.canGoBack()
                                                visited?.let {
                                                    url = it
                                                    if (!fieldFocused) address.setTextAndPlaceCursorAtEnd(it)
                                                }
                                            }

                                            override fun onRenderProcessGone(
                                                view: WebView,
                                                detail: RenderProcessGoneDetail,
                                            ): Boolean {
                                                // The view is dead with its renderer; leaving composition destroys it.
                                                crashed = true
                                                return true
                                            }
                                        }
                                    webChromeClient =
                                        object : WebChromeClient() {
                                            override fun onProgressChanged(
                                                view: WebView,
                                                newProgress: Int,
                                            ) {
                                                progress = newProgress
                                            }

                                            override fun onShowCustomView(
                                                view: View,
                                                callback: CustomViewCallback,
                                            ) {
                                                fullscreen = view to callback
                                            }

                                            override fun onHideCustomView() {
                                                fullscreen = null
                                            }
                                        }
                                    if (history.isEmpty || restoreState(history) == null) loadUrl(page)
                                    webView = this
                                }
                            },
                            onRelease = { view ->
                                if (!crashed) view.saveState(history)
                                webView = null
                                canGoBack = false
                                view.destroy()
                            },
                        )
                    }
                    if (!crashed && fullscreen == null) {
                        Box(
                            Modifier
                                .offset { IntOffset(cursor.x.roundToInt(), cursor.y.roundToInt()) }
                                .size(CursorSize)
                                .border(ThemeSpec.Focus.ringWidth, ThemeSemantics.accent, RoundedCornerShape(ThemeSpec.Card.cornerXs)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(CursorDot).background(ThemeSemantics.accentBright))
                        }
                    }
                }

                else -> {
                    EmptyState(
                        title = stringResource(R.string.browser_empty_title),
                        hint = stringResource(R.string.browser_empty_body),
                        icon = R.drawable.ph_globe,
                    )
                }
            }
        }
    }
    fullscreen?.let { (view, _) -> AndroidView(factory = { view }, modifier = Modifier.fillMaxSize()) }
}
