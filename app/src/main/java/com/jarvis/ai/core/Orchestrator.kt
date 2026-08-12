package com.jarvis.ai.core

import android.os.Build
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Point d'entrée unique pour traiter une demande (voix ou texte).
 * Route la décision du cerveau vers : réponse simple / réponse web / tâche multi-étapes.
 */
object Orchestrator {

    private val VISUAL_TRIGGERS = listOf(
        "à l'écran", "a l'ecran", "sur l'écran", "sur l'ecran",
        "que vois", "qu'est-ce que tu vois", "que vois-tu",
        "regarde", "cette image", "cette photo", "lis ", "décris", "decris", "capture"
    )

    /** Traite la demande, parle, agit. Renvoie un résumé (pour la console de test). */
    suspend fun process(userText: String, allowVision: Boolean = true): String {
        val lower = userText.lowercase()
        val visual = allowVision && VISUAL_TRIGGERS.any { lower.contains(it) }

        val decision = if (visual) {
            val img = captureScreen()
            if (img != null) Jarvis.brain.handleVision(userText, img)
            else Jarvis.brain.handle(userText)
        } else {
            Jarvis.brain.handle(userText)
        }

        return when (decision.action) {
            "task" -> {
                if (decision.say.isNotBlank()) Jarvis.speak(decision.say)
                val r = AgentRunner.run(decision.target.ifBlank { userText })
                "tâche → $r"
            }
            "web_answer" -> {
                if (decision.say.isNotBlank() && !decision.say.equals("D'accord.", true)) {
                    Jarvis.speak(decision.say)
                }
                val ans = Jarvis.brain.webAnswer(decision.target.ifBlank { userText })
                Jarvis.speak(ans.say)
                "web → ${ans.say}"
            }
            else -> {
                val status = Jarvis.executor.execute(decision)
                "🗣 ${decision.say}\n⚙ ${decision.action} → $status"
            }
        }
    }

    private suspend fun captureScreen(): String? {
        val svc = Jarvis.accessibility ?: return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return suspendCancellableCoroutine { cont ->
            svc.takeScreenshotBase64 { b64 -> if (cont.isActive) cont.resume(b64) }
        }
    }
}
