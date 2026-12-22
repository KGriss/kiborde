package dev.kiborde.ime

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import dev.kiborde.R

/**
 * Voice typing through the system [SpeechRecognizer]: partial results are shown live as composing
 * text, the final result is committed. Main thread only.
 */
class VoiceInputController(private val context: Context, private val callbacks: Callbacks) {

    interface Callbacks {
        fun onVoiceStateChanged(listening: Boolean)
        fun onVoicePartial(text: String)
        fun onVoiceFinal(text: String)
        fun onVoiceCancelled()
        fun onVoiceMessage(resId: Int)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val giveUp = Runnable { cancel() }
    private var recognizer: SpeechRecognizer? = null
    private var lastPartial = ""
    var isListening = false
        private set

    fun isAvailable(): Boolean = try {
        SpeechRecognizer.isRecognitionAvailable(context)
    } catch (_: RuntimeException) {
        false
    }

    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Starts listening in [languageTag] (fr-FR...). Asks for the permission first if needed. */
    fun start(languageTag: String) {
        if (isListening) {
            stop()
            return
        }
        if (!hasPermission()) {
            PermissionActivity.requestMicrophone(context)
            callbacks.onVoiceMessage(R.string.kb_voice_permission)
            return
        }
        if (!isAvailable()) {
            callbacks.onVoiceMessage(R.string.kb_voice_unavailable)
            return
        }
        val r = try {
            SpeechRecognizer.createSpeechRecognizer(context)
        } catch (e: RuntimeException) {
            Log.w(TAG, "createSpeechRecognizer failed", e)
            callbacks.onVoiceMessage(R.string.kb_voice_unavailable)
            return
        }
        recognizer = r
        lastPartial = ""
        r.setRecognitionListener(listener)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        isListening = true
        callbacks.onVoiceStateChanged(true)
        try {
            r.startListening(intent)
        } catch (e: RuntimeException) {
            Log.w(TAG, "startListening failed", e)
            release()
            callbacks.onVoiceMessage(R.string.kb_voice_error)
        }
    }

    /** Stops listening; the recognizer still delivers its final result (some never do: see [giveUp]). */
    fun stop() {
        try {
            recognizer?.stopListening()
            handler.postDelayed(giveUp, FINAL_RESULT_TIMEOUT_MS)
        } catch (_: RuntimeException) {
            cancel()
        }
    }

    /** Ends the dictation now, keeping the words already shown. Does nothing when not listening. */
    fun cancel() {
        if (recognizer == null) return
        val shown = lastPartial
        abort()
        if (shown.isNotBlank()) callbacks.onVoiceFinal(shown) else callbacks.onVoiceCancelled()
    }

    /** Ends the dictation now without touching the text. */
    fun abort() {
        try {
            recognizer?.cancel()
        } catch (_: RuntimeException) {
        }
        release()
    }

    private fun release() {
        handler.removeCallbacks(giveUp)
        try {
            recognizer?.destroy()
        } catch (_: RuntimeException) {
        }
        recognizer = null
        lastPartial = ""
        if (isListening) {
            isListening = false
            callbacks.onVoiceStateChanged(false)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            if (text.isNotEmpty()) {
                lastPartial = text
                callbacks.onVoicePartial(text)
            }
        }

        override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            val final = text.ifBlank { lastPartial }
            release()
            if (final.isNotBlank()) callbacks.onVoiceFinal(final) else callbacks.onVoiceCancelled()
        }

        override fun onError(error: Int) {
            Log.i(TAG, "Recognition error $error")
            val shown = lastPartial
            release()
            if (shown.isNotBlank()) {
                callbacks.onVoiceFinal(shown)
            } else {
                callbacks.onVoiceCancelled()
                callbacks.onVoiceMessage(
                    if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        R.string.kb_voice_no_match
                    } else if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        R.string.kb_voice_permission
                    } else {
                        R.string.kb_voice_error
                    },
                )
            }
        }
    }

    companion object {
        private const val TAG = "KibordeVoice"
        private const val FINAL_RESULT_TIMEOUT_MS = 4_000L
    }
}
