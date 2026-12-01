package com.carteltv.tv.voice

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * Holding the assistant role points the system's default recognition service at this package, so
 * every SpeechRecognizer on the TV (search fields, other apps, Cartel's own mic) lands here. It
 * relays to the box's built-in recognizer, which keeps working exactly as before the role change.
 */
class CartelRecognitionService : RecognitionService() {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    override fun onStartListening(
        intent: Intent,
        listener: Callback,
    ) {
        val target =
            builtInRecognizer() ?: run {
                listener.error(SpeechRecognizer.ERROR_CLIENT)
                return
            }
        main.post {
            val r = SpeechRecognizer.createSpeechRecognizer(this, target)
            recognizer = r
            r.setRecognitionListener(Relay(listener))
            r.startListening(intent)
        }
    }

    override fun onCancel(listener: Callback) {
        main.post {
            recognizer?.cancel()
            release()
        }
    }

    override fun onStopListening(listener: Callback) {
        main.post { recognizer?.stopListening() }
    }

    override fun onDestroy() {
        main.post { release() }
        super.onDestroy()
    }

    private fun release() {
        recognizer?.destroy()
        recognizer = null
    }

    private fun builtInRecognizer(): ComponentName? {
        val services =
            packageManager
                .queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
                .mapNotNull { it.serviceInfo?.let { s -> ComponentName(s.packageName, s.name) } }
                .filter { it.packageName != packageName }
        return services.firstOrNull { isSystemApp(it.packageName) } ?: services.firstOrNull()
    }

    private fun isSystemApp(pkg: String): Boolean = packageManager.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0

    private class Relay(
        private val callback: Callback,
    ) : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}

        override fun onBeginningOfSpeech() = callback.beginningOfSpeech()

        override fun onRmsChanged(rmsdB: Float) = callback.rmsChanged(rmsdB)

        override fun onBufferReceived(buffer: ByteArray?) = callback.bufferReceived(buffer)

        override fun onEndOfSpeech() = callback.endOfSpeech()

        override fun onError(error: Int) = callback.error(error)

        override fun onResults(results: Bundle?) = callback.results(results ?: Bundle())

        override fun onPartialResults(partialResults: Bundle?) = callback.partialResults(partialResults ?: Bundle())

        override fun onEvent(
            eventType: Int,
            params: Bundle?,
        ) {}
    }
}
