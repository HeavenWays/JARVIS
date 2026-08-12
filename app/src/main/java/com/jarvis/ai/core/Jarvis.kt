package com.jarvis.ai.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import com.jarvis.ai.service.JarvisAccessibilityService
import java.util.Locale

/**
 * Point d'accès global à tout le "système nerveux" de Jarvis :
 * cerveau (Groq), mémoire d'écran, exécuteur d'actions, voix (TTS).
 */
object Jarvis {
    lateinit var appContext: Context
        private set
    lateinit var config: Config
        private set
    lateinit var memory: ScreenMemory
        private set
    lateinit var brain: Brain
        private set
    lateinit var executor: ActionExecutor
        private set

    /** Renseigné par le service d'accessibilité quand il est actif. */
    @Volatile
    var accessibility: JarvisAccessibilityService? = null

    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    private val main = Handler(Looper.getMainLooper())

    fun init(context: Context) {
        appContext = context.applicationContext
        config = Config(appContext)
        memory = ScreenMemory()
        brain = Brain(config, memory)
        executor = ActionExecutor(appContext)
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                try { tts?.language = Locale.FRENCH } catch (_: Exception) {}
                ttsReady = true
            }
        }
    }

    fun speak(text: String) {
        if (text.isBlank()) return
        main.post {
            if (ttsReady) {
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis-${text.hashCode()}")
            }
        }
    }

    fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }
}
