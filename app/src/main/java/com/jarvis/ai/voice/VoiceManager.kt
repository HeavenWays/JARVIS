package com.jarvis.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

/**
 * Les "oreilles" : reconnaissance vocale (parole -> texte) en français.
 * À utiliser sur le thread principal.
 */
class VoiceManager(private val context: Context) {

    private var recognizer: SpeechRecognizer? = null

    var onResult: ((String) -> Unit)? = null
    var onStateChange: ((Boolean) -> Unit)? = null
    var onNoResult: (() -> Unit)? = null

    var listening = false
        private set

    fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onNoResult?.invoke()
            return
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(context).also {
                it.setRecognitionListener(listener)
            }
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.FRENCH.toString())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            listening = true
            onStateChange?.invoke(true)
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            listening = false
            onStateChange?.invoke(false)
        }
    }

    fun stopListening() {
        listening = false
        onStateChange?.invoke(false)
        try { recognizer?.stopListening() } catch (_: Exception) {}
    }

    fun destroy() {
        try { recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {
            listening = false
            onStateChange?.invoke(false)
        }
        override fun onError(error: Int) {
            listening = false
            onStateChange?.invoke(false)
            onNoResult?.invoke()
        }
        override fun onResults(results: Bundle?) {
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                .orEmpty()
            listening = false
            onStateChange?.invoke(false)
            if (text.isNotBlank()) onResult?.invoke(text) else onNoResult?.invoke()
        }
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}
