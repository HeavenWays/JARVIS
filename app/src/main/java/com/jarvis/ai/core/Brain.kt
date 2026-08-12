package com.jarvis.ai.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Décision simple : ce que Jarvis dit + une action. */
data class AgentResult(
    val say: String,
    val action: String = "answer",
    val target: String = ""
)

/** Une étape du mode agent multi-étapes. */
data class AgentStep(
    val say: String,
    val action: String,
    val target: String
)

private data class ChatOut(val ok: Boolean, val content: String)

/**
 * Le cerveau : parle à Groq (Llama).
 *  - handle()      : routeur — répondre / action simple / déléguer une tâche / réponse web.
 *  - nextStep()    : mode agent — décide UNE prochaine action vu l'écran + l'historique.
 *  - handleVision(): question visuelle avec capture d'écran.
 *  - webAnswer()   : synthétise une réponse orale à partir d'extraits web.
 */
class Brain(private val config: Config, private val memory: ScreenMemory) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    // ---------- Routeur (1 tour) ----------

    suspend fun handle(userText: String): AgentResult = withContext(Dispatchers.IO) {
        if (!config.hasKey) {
            return@withContext AgentResult(
                "Aucune clé Groq configurée. Ajoute ta clé dans les réglages de Jarvis."
            )
        }
        val screen = memory.current()?.text
            ?: "(écran non lu — active le service d'accessibilité)"
        val digest = memory.recentDigest()

        val userContent =
            "[ÉCRAN ACTUEL]\n${screen.take(2500)}\n\n" +
                "[MÉMOIRE RÉCENTE DE L'ÉCRAN]\n$digest\n\n" +
                "[DEMANDE DE L'UTILISATEUR]\n$userText"

        val messages = JSONArray()
            .put(msg("system", ROUTER_PROMPT))
            .put(msg("user", userContent))

        val out = call(body(config.textModel, messages))
        if (out.ok) parse(out.content) else AgentResult(out.content)
    }

    // ---------- Mode agent (étape par étape) ----------

    suspend fun nextStep(goal: String, history: List<String>, screen: String): AgentStep =
        withContext(Dispatchers.IO) {
            if (!config.hasKey) return@withContext AgentStep("Aucune clé configurée.", "done", "")
            val hist = if (history.isEmpty()) "(aucune action pour l'instant)"
            else history.joinToString("\n")

            val userContent =
                "[OBJECTIF]\n$goal\n\n" +
                    "[ACTIONS DÉJÀ FAITES]\n$hist\n\n" +
                    "[ÉCRAN ACTUEL]\n${screen.take(2500)}\n\n" +
                    "Donne UNIQUEMENT la prochaine étape."

            val messages = JSONArray()
                .put(msg("system", STEP_PROMPT))
                .put(msg("user", userContent))

            val out = call(body(config.textModel, messages))
            parseStep(if (out.ok) out.content else "{\"action\":\"done\",\"say\":\"\"}")
        }

    // ---------- Vision ----------

    suspend fun handleVision(userText: String, imageBase64: String): AgentResult =
        withContext(Dispatchers.IO) {
            if (!config.hasKey) return@withContext AgentResult("Aucune clé Groq configurée.")
            val content = JSONArray()
                .put(
                    JSONObject().put("type", "text").put(
                        "text",
                        "Regarde cette capture de l'écran et réponds à la demande, au format JSON demandé.\n" +
                            "[DEMANDE]\n$userText"
                    )
                )
                .put(
                    JSONObject().put("type", "image_url").put(
                        "image_url",
                        JSONObject().put("url", "data:image/jpeg;base64,$imageBase64")
                    )
                )
            val messages = JSONArray()
                .put(msg("system", ROUTER_PROMPT))
                .put(JSONObject().put("role", "user").put("content", content))

            val out = call(body(config.visionModel, messages))
            if (out.ok) parse(out.content) else AgentResult(out.content)
        }

    // ---------- Réponse à partir du web ----------

    suspend fun webAnswer(query: String): AgentResult = withContext(Dispatchers.IO) {
        if (!config.hasKey) return@withContext AgentResult("Aucune clé Groq configurée.")
        val snippets = WebSearch.fetchSnippets(query)
        if (snippets.isBlank()) {
            // Rien trouvé sur le web -> on répond avec les connaissances du modèle.
            return@withContext handle("Réponds brièvement à cette question : $query")
        }
        val messages = JSONArray()
            .put(
                msg(
                    "system",
                    "Tu es Jarvis. À partir des extraits web fournis, réponds en français à la " +
                        "question, en 1 à 3 phrases claires, prononçables à voix haute. " +
                        "Ne renvoie que la réponse, sans JSON ni mise en forme. " +
                        "Si l'information n'est pas dans les extraits, dis-le franchement."
                )
            )
            .put(msg("user", "[EXTRAITS WEB]\n$snippets\n\n[QUESTION]\n$query"))

        val out = call(body(config.textModel, messages))
        if (out.ok) AgentResult(out.content.trim().take(600), "answer", "")
        else AgentResult(out.content)
    }

    // ---------- Réseau ----------

    private fun call(body: JSONObject): ChatOut {
        return try {
            val request = Request.Builder()
                .url(ENDPOINT)
                .addHeader("Authorization", "Bearer ${config.groqKey}")
                .addHeader("Content-Type", "application/json")
                .post(body.toString().toRequestBody(jsonMedia))
                .build()
            client.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return ChatOut(
                        false,
                        "Erreur du serveur IA (code ${resp.code}). " +
                            "Vérifie ta clé Groq ou le nom du modèle dans les réglages."
                    )
                }
                val content = JSONObject(raw)
                    .getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").getString("content")
                ChatOut(true, content)
            }
        } catch (e: Exception) {
            ChatOut(false, "Je n'ai pas pu joindre le serveur IA. Vérifie ta connexion internet.")
        }
    }

    private fun body(model: String, messages: JSONArray): JSONObject =
        JSONObject()
            .put("model", model)
            .put("temperature", 0.4)
            .put("max_tokens", 600)
            .put("messages", messages)

    private fun msg(role: String, content: String): JSONObject =
        JSONObject().put("role", role).put("content", content)

    private fun parse(content: String): AgentResult {
        return try {
            val o = JSONObject(extractJson(content))
            val say = o.optString("say", "").ifBlank { o.optString("answer", "") }
            AgentResult(
                say = say.ifBlank { "D'accord." },
                action = o.optString("action", "answer").ifBlank { "answer" },
                target = o.optString("target", "")
            )
        } catch (e: Exception) {
            AgentResult(content.trim().take(400))
        }
    }

    private fun parseStep(content: String): AgentStep {
        return try {
            val o = JSONObject(extractJson(content))
            AgentStep(
                say = o.optString("say", ""),
                action = o.optString("action", "done").ifBlank { "done" },
                target = o.optString("target", "")
            )
        } catch (e: Exception) {
            AgentStep("", "done", "")
        }
    }

    private fun extractJson(content: String): String {
        val start = content.indexOf('{')
        val end = content.lastIndexOf('}')
        return if (start >= 0 && end > start) content.substring(start, end + 1) else content
    }

    companion object {
        private const val ENDPOINT = "https://api.groq.com/openai/v1/chat/completions"

        val ROUTER_PROMPT: String = """
Tu es Jarvis, un assistant vocal intégré au téléphone Android de l'utilisateur.
Tu VOIS le contenu de l'écran (fourni) et tu peux EXÉCUTER des actions.
Tu réponds TOUJOURS en français, bref et naturel (1-2 phrases), car c'est lu à voix haute.

Réponds UNIQUEMENT par un objet JSON valide, sans texte autour :
{"say": "<ce que tu dis>", "action": "<action>", "target": "<cible>"}

Actions :
- "answer"       : répondre directement (culture générale, calcul, ce qui est à l'écran ou vu récemment). target vide.
- "web_answer"   : RÉPONDRE à une question en cherchant sur le web (actualité, fait précis, "c'est quoi X", "qui est X"). target = la question/requête. Utilise-la quand une réponse fiable nécessite le web.
- "web_search"   : OUVRIR LE NAVIGATEUR sur les résultats de recherche (l'utilisateur veut naviguer lui-même). target = requête.
- "open_url"     : OUVRIR LE NAVIGATEUR sur une page précise. target = URL (ex "https://youtube.com").
- "open_app"     : ouvrir une application. target = nom de l'app.
- "task"         : TÂCHE À PLUSIEURS ÉTAPES sur le téléphone (envoyer un message, écrire quelque part, enchaîner des actions dans une app). target = l'objectif complet en langage naturel.
- "go_home" / "go_back" / "open_recents" : navigation système. target vide.
- "scroll_down" / "scroll_up" : défiler. target vide.
- "click_text"   : appuyer sur un élément visible. target = son texte.

Choix important :
- Question de connaissance simple -> "answer".
- Question dont la réponse doit venir du web -> "web_answer".
- "va sur / ouvre la page / montre-moi le site" -> "open_url" ou "web_search".
- "envoie / écris / réponds à ... dans telle app", plusieurs étapes -> "task".
Si c'est ambigu, "answer" pour demander une précision.
        """.trim()

        val STEP_PROMPT: String = """
Tu es le module d'exécution de Jarvis. Tu réalises un OBJECTIF sur un téléphone Android,
UNE étape à la fois, en regardant l'écran actuel.

Réponds UNIQUEMENT par un objet JSON :
{"say": "<courte narration optionnelle>", "action": "<action>", "target": "<cible>"}

Actions disponibles :
- "open_app"   : ouvrir une app. target = nom.
- "click_text" : appuyer sur un élément visible à l'écran. target = son texte exact (ou une partie).
- "type_text"  : écrire du texte dans le champ actuellement sélectionné. target = le texte à écrire.
- "scroll_down" / "scroll_up" : faire défiler. target vide.
- "go_back" / "go_home" : navigation. target vide.
- "open_url"   : ouvrir une URL. target = URL.
- "wait"       : attendre que l'écran se charge. target vide.
- "done"       : l'objectif est atteint (ou impossible). Mets une phrase de conclusion dans "say".

Règles :
- Une seule action par réponse, la plus logique vu l'écran actuel.
- Pour envoyer un message : ouvrir l'app -> ouvrir la conversation (click_text sur le nom) -> click_text sur le champ de saisie -> type_text -> click_text sur "Envoyer" (ou l'icône d'envoi).
- Si l'écran ne montre pas encore ce qu'il faut, utilise "wait".
- Quand c'est fini, action "done".
        """.trim()
    }
}
