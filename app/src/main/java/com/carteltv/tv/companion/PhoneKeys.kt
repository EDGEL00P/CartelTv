package com.carteltv.tv.companion

import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import com.carteltv.tv.AppScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Phone-to-TV typing. The companion page sends text and key names; the activity replays them as
 * hardware key events, so whichever field has focus receives them exactly like a USB keyboard.
 */
object PhoneKeys {
    private const val MAX_CHARS = 200
    private const val MAX_DELETES = 200

    /**
     * A held phone button that goes quiet (the phone slept or lost Wi-Fi before sending "up") is released after this.
     * Longer than the page's 400 ms wait before its first repeat.
     */
    private const val HOLD_TIMEOUT_MS = 1_000L

    /** Set by the activity while it is on screen; receives events on any thread. */
    @Volatile var sink: ((KeyEvent) -> Unit)? = null

    /** What the phone did with a button. */
    enum class Action {
        /** Tapped: down and up together. */
        PRESS,

        /** Pressed, or still held: the first sends a key down, each repeat a down with a rising repeat count. */
        DOWN,

        /** Let go of the held button. */
        UP,
        ;

        companion object {
            fun of(name: String): Action =
                entries.firstOrNull { it.name.equals(name.ifBlank { "press" }, ignoreCase = true) }
                    ?: error("Unknown action")
        }
    }

    /** The button being held: one key down that later events repeat and release, like a remote's held key. */
    private class Held(
        val code: Int,
        val downTime: Long,
        var repeats: Int = 0,
    )

    private var held: Held? = null
    private var holdTimeout: Job? = null

    /** Deletes [del] characters, then types [text]. Returns how many characters were typed. */
    @Synchronized
    fun type(
        text: String,
        del: Int = 0,
    ): Int {
        val out = sink ?: error("TV app is not in the foreground")
        release(out)
        repeat(del.coerceIn(0, MAX_DELETES)) { press(out, KeyEvent.KEYCODE_DEL) }
        val events =
            KeyCharacterMap
                .load(KeyCharacterMap.VIRTUAL_KEYBOARD)
                .getEvents(text.take(MAX_CHARS).toCharArray()) ?: return 0
        events.forEach(out)
        return events.size / 2
    }

    /**
     * Every name the phone page can send. Physical remotes differ wildly, so the phone pad also
     * exposes the keys a minimal remote lacks — guide, channel and transport keys.
     */
    internal fun keyCodeOf(name: String): Int? {
        val key = name.trim().lowercase()
        return when (key) {
            "backspace", "delete", "del" -> KeyEvent.KEYCODE_DEL
            "enter", "done" -> KeyEvent.KEYCODE_ENTER
            "up" -> KeyEvent.KEYCODE_DPAD_UP
            "down" -> KeyEvent.KEYCODE_DPAD_DOWN
            "left" -> KeyEvent.KEYCODE_DPAD_LEFT
            "right" -> KeyEvent.KEYCODE_DPAD_RIGHT
            "ok", "center", "select" -> KeyEvent.KEYCODE_DPAD_CENTER
            "back" -> KeyEvent.KEYCODE_BACK
            "home" -> KeyEvent.KEYCODE_HOME
            "menu" -> KeyEvent.KEYCODE_MENU
            "mute" -> KeyEvent.KEYCODE_MUTE
            "volume up", "vol up" -> KeyEvent.KEYCODE_VOLUME_UP
            "volume down", "vol down" -> KeyEvent.KEYCODE_VOLUME_DOWN
            "channel up", "ch up" -> KeyEvent.KEYCODE_CHANNEL_UP
            "channel down", "ch down" -> KeyEvent.KEYCODE_CHANNEL_DOWN
            "last channel" -> KeyEvent.KEYCODE_LAST_CHANNEL
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "play pause", "play/pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "guide" -> KeyEvent.KEYCODE_GUIDE
            in "0".."9" -> KeyEvent.KEYCODE_0 + (key.single() - '0')
            else -> null
        }
    }

    @Synchronized
    fun key(
        name: String,
        action: Action,
    ) {
        val out = sink ?: error("TV app is not in the foreground")
        val code = keyCodeOf(name) ?: error("Unknown key: $name")
        when (action) {
            Action.PRESS -> {
                release(out)
                press(out, code)
            }
            Action.DOWN -> hold(out, code)
            // An up for a key that is no longer held (already timed out, or another key took over) has nothing to end.
            Action.UP -> if (held?.code == code) release(out)
        }
    }

    private fun hold(
        out: (KeyEvent) -> Unit,
        code: Int,
    ) {
        val now = SystemClock.uptimeMillis()
        val current = held
        val h: Held
        if (current != null && current.code == code) {
            current.repeats++
            h = current
        } else {
            release(out)
            h = Held(code, now)
            held = h
        }
        out(KeyEvent(h.downTime, now, KeyEvent.ACTION_DOWN, code, h.repeats))
        holdTimeout?.cancel()
        // A cancelled timeout may already be waiting on the lock, so it only releases the hold it was armed for.
        val armedAt = h.repeats
        holdTimeout =
            AppScope.io.launch {
                delay(HOLD_TIMEOUT_MS)
                synchronized(this@PhoneKeys) {
                    if (held === h && h.repeats == armedAt) sink?.let(::release)
                }
            }
    }

    /** Ends the held key, if any, with its key up. */
    private fun release(out: (KeyEvent) -> Unit) {
        holdTimeout?.cancel()
        holdTimeout = null
        val h = held ?: return
        held = null
        out(KeyEvent(h.downTime, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, h.code, 0))
    }

    private fun press(
        out: (KeyEvent) -> Unit,
        code: Int,
    ) {
        val t = SystemClock.uptimeMillis()
        out(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        out(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
    }
}
