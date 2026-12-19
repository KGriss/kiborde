package dev.kiborde.ime

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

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
            callbacks.onVoiceMessage(dev.kiborde.R.string.kb_voice_permission)
            return
        }
        if (!isAvailable()) {
            callbacks.onVoiceMessage(dev.kiborde.R.string.kb_voice_unavailable)
            return
        }
        val r = try {
            SpeechRecognizer.createSpeechRecognizer(context)
        } catch (e: RuntimeException) {
            Log.w(TAG, "createSpeechRecognizer failed", e)
            callbacks.onVoiceMessage(dev.kiborde.R.string.kb_voice_unavailable)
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
            callbacks.onVoiceMessage(dev.kiborde.R.string.kb_voice_error)
        }
    }

    /** Stops listening; the recognizer still delivers its final result. */
    fun stop() {
        try {
            recognizer?.stopListening()
        } catch (_: RuntimeException) {
            release()
        }
    }

    /** Cancels without committing anything more than what was already shown. */
    fun cancel() {
        if (!isListening && recognizer == null) return
        try {
            recognizer?.cancel()
        } catch (_: RuntimeException) {
        }
        if (lastPartial.isNotBlank()) callbacks.onVoiceFinal(lastPartial) else callbacks.onVoiceCancelled()
        release()
    }

    private fun release() {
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
            if (final.isNotBlank()) callbacks.onVoiceFinal(final) else callbacks.onVoiceCancelled()
            release()
        }

        override fun onError(error: Int) {
            Log.i(TAG, "Recognition error $error")
            if (lastPartial.isNotBlank()) {
                callbacks.onVoiceFinal(lastPartial)
            } else {
                callbacks.onVoiceCancelled()
                callbacks.onVoiceMessage(
                    if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        dev.kiborde.R.string.kb_voice_no_match
                    } else if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        dev.kiborde.R.string.kb_voice_permission
                    } else {
                        dev.kiborde.R.string.kb_voice_error
                    },
                )
            }
            release()
        }
    }

    companion object {
        private const val TAG = "KibordeVoice"
    }
}
