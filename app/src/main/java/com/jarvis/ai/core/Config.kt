package com.jarvis.ai.core

import android.content.Context
import com.jarvis.ai.BuildConfig

/** Préférences persistantes : clé Groq + modèles (modifiables dans l'app). */
class Config(context: Context) {

    private val prefs = context.getSharedPreferences("jarvis_prefs", Context.MODE_PRIVATE)

    var groqKey: String
        get() = prefs.getString(KEY_GROQ, BuildConfig.GROQ_API_KEY) ?: BuildConfig.GROQ_API_KEY
        set(v) { prefs.edit().putString(KEY_GROQ, v.trim()).apply() }

    var textModel: String
        get() = prefs.getString(KEY_TEXT_MODEL, DEFAULT_TEXT_MODEL) ?: DEFAULT_TEXT_MODEL
        set(v) { prefs.edit().putString(KEY_TEXT_MODEL, v.trim()).apply() }

    var visionModel: String
        get() = prefs.getString(KEY_VISION_MODEL, DEFAULT_VISION_MODEL) ?: DEFAULT_VISION_MODEL
        set(v) { prefs.edit().putString(KEY_VISION_MODEL, v.trim()).apply() }

    val hasKey: Boolean get() = groqKey.startsWith("gsk_")

    companion object {
        private const val KEY_GROQ = "groq_key"
        private const val KEY_TEXT_MODEL = "text_model"
        private const val KEY_VISION_MODEL = "vision_model"

        // Modèles Groq gratuits (modifiables si Groq en change le nom un jour)
        const val DEFAULT_TEXT_MODEL = "llama-3.3-70b-versatile"
        const val DEFAULT_VISION_MODEL = "meta-llama/llama-4-scout-17b-16e-instruct"
    }
}
