package com.carteltv.tv.voice

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.carteltv.tv.AppScope
import kotlinx.coroutines.launch

/** Microphone input for Cartel Assistant, through the system [SpeechRecognizer]. Main thread only for public API. */
object VoiceEngine {
    private const val REQ_AUDIO = 4711
    private const val LISTEN_TIMEOUT_MS = 12_000L
    private const val HARD_STOP_MS = 8_000L

    private val main = Handler(Looper.getMainLooper())
    private var systemRecognizer: SpeechRecognizer? = null
    private var appCtx: Context? = null

    @Volatile private var accepting = false

    @Volatile private var lastHeard: String = ""

    // If stopListening never produces a result or error, tear the recognizer down instead of leaving the mic open.
    private val hardStop =
        Runnable {
            if (systemRecognizer != null) {
                destroy()
                VoicePipeline.fail("Didn't catch that")
            }
        }

    // Listening has gone quiet: stop the recognizer, then hard-stop if it never produces a result.
    private val onListenTimeout =
        Runnable {
            systemRecognizer?.stopListening()
            main.postDelayed(hardStop, HARD_STOP_MS)
        }

    fun hasPermission(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Mic key handler: starts listening, or stops if already listening. Asks for the mic permission the first time. */
    fun toggle(activity: Activity) {
        if (VoicePipeline.phase == VoicePhase.LISTENING) {
            stop()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(activity)) {
            VoicePipeline.fail("Speech recognition isn't available on this device")
            return
        }
        if (!hasPermission(activity)) {
            ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO)
            return
        }
        start(activity)
    }

    fun onPermissionResult(
        activity: Activity,
        requestCode: Int,
        grantResults: IntArray,
    ) {
        if (requestCode != REQ_AUDIO) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            start(activity)
        } else {
            VoicePipeline.fail("Microphone permission denied")
        }
    }

    private fun start(ctx: Context) {
        destroy()
        appCtx = ctx.applicationContext
        lastHeard = ""
        startSystem(ctx)
    }

    private fun startSystem(ctx: Context) {
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        r.setRecognitionListener(systemListener)
        systemRecognizer = r
        accepting = true
        r.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName),
        )
        VoicePipeline.listening()
        clearTimers()
        main.postDelayed(onListenTimeout, LISTEN_TIMEOUT_MS)
    }

    fun stop() {
        clearTimers()
        destroy()
        VoicePipeline.cancel()
    }

    private fun clearTimers() {
        main.removeCallbacks(onListenTimeout)
        main.removeCallbacks(hardStop)
    }

    private fun destroy() {
        accepting = false
        clearTimers()
        systemRecognizer?.let {
            runCatching { it.cancel() }
            runCatching { it.destroy() }
        }
        systemRecognizer = null
    }

    private fun submitText(text: String?) {
        if (!accepting) return
        val ctx = appCtx
        accepting = false
        clearTimers()
        destroy()
        val clean = text?.trim().orEmpty()
        if (clean.isBlank() || ctx == null) {
            VoicePipeline.fail("Didn't catch that")
            return
        }
        // Anything that isn't a command is a search: "open anything" semantics.
        AppScope.io.launch { VoicePipeline.submit(ctx, clean, searchFallback = true) }
    }

    private fun describeSystemError(error: Int): String =
        when (error) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Didn't hear anything"
            SpeechRecognizer.ERROR_AUDIO -> "Microphone error"
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech needs a network connection"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission denied"
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Recognizer busy, try again"
            else -> "Speech recognition failed ($error)"
        }

    private val systemListener =
        object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {
                VoicePipeline.level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                clearTimers()
                main.postDelayed(hardStop, HARD_STOP_MS)
                VoicePipeline.thinking()
            }

            override fun onError(error: Int) {
                clearTimers()
                if (!accepting) return
                accepting = false
                destroy()
                VoicePipeline.fail(describeSystemError(error))
            }

            override fun onResults(results: Bundle?) {
                clearTimers()
                if (!accepting) return
                val text =
                    results
                        ?.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION,
                        )?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                        .ifBlank { lastHeard }
                submitText(text.ifBlank { null })
            }

            override fun onPartialResults(partialResults: Bundle?) {
                partialResults
                    ?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION,
                    )?.firstOrNull()
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?.let {
                        lastHeard = it
                        VoicePipeline.heard = it
                    }
            }

            override fun onEvent(
                eventType: Int,
                params: Bundle?,
            ) {}
        }
}
