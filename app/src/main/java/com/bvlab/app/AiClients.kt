package com.bvlab.app

import android.util.Base64
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaBase64ImageSource
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaImageBlockParam
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaTextBlockParam
import com.anthropic.models.beta.messages.MessageCreateParams
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** Une question pour l'IA : texte (ou audio pour Gemini) + photo des lunettes facultative. */
class AiRequest(val question: String, val jpeg: ByteArray? = null, val wav: ByteArray? = null)

/**
 * Appels aux IA. Claude passe par le SDK Java officiel d'Anthropic ; OpenAI, Gemini et Ollama par leur API HTTP.
 * Tous sont bloquants : à appeler hors du thread principal.
 */
object AiClients {
    const val SYSTEM = "Tu es l'assistant vocal de lunettes connectées. Réponds en français, en une à trois phrases courtes " +
        "et naturelles, sans mise en forme (ni listes, ni markdown, ni émojis) : ta réponse est lue à voix haute. " +
        "Si une photo est jointe, c'est ce que voit la personne qui porte les lunettes."

    val defaultModels = mapOf(
        "claude" to "claude-opus-5-5",
        "gpt" to "gpt-4o-mini",
        "gemini" to "gemini-2.5-flash",
        "local" to "",
    )

    fun ask(provider: String, model: String, key: String, req: AiRequest, localUrl: String = "", localToken: String = ""): String = when (provider) {
        "claude" -> claude(key, model, req)
        "gpt" -> openAi(key, model, req)
        "gemini" -> gemini(key, model, req)
        "local" -> ollama(localUrl, localToken, model, req)
        else -> error("IA inconnue : $provider")
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)

    // ------------------------------------------------------------------ Claude (SDK Java Anthropic)

    private fun claude(key: String, model: String, req: AiRequest): String {
        val client = AnthropicOkHttpClient.builder().apiKey(key).build()
        try {
            val content = buildList {
                req.jpeg?.let {
                    add(BetaContentBlockParam.ofImage(BetaImageBlockParam.builder()
                        .source(BetaBase64ImageSource.builder().data(b64(it)).mediaType(BetaBase64ImageSource.MediaType.IMAGE_JPEG).build())
                        .build()))
                }
                add(BetaContentBlockParam.ofText(BetaTextBlockParam.builder().text(req.question).build()))
            }
            val b = MessageCreateParams.builder()
                .model(model)
                .maxTokens(1024L)
                .system(SYSTEM)
                // Réponse parlée : effort bas pour répondre vite
                .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.LOW).build())
                .addUserMessageOfContentBlockParams(content)
            // Repli automatique côté serveur si la demande est refusée (modèles qui le prennent en charge)
            if (model.startsWith("claude-opus-5") || model.startsWith("claude-sonnet-5-5") || model.startsWith("claude-fable-5")) {
                b.fallbacksDefault().addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
            }
            val msg = client.beta().messages().create(b.build())
            if (msg.stopReason().map { it.toString() }.orElse("") == "refusal") return "Désolé, je ne peux pas répondre à cette question."
            return msg.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString(" ").trim()
        } finally { client.close() }
    }

    // ------------------------------------------------------------------ OpenAI (ChatGPT)

    private fun openAi(key: String, model: String, req: AiRequest): String {
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", req.question))
        req.jpeg?.let { content.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,${b64(it)}"))) }
        val body = JSONObject().put("model", model).put("max_tokens", 400).put("messages", JSONArray()
            .put(JSONObject().put("role", "system").put("content", SYSTEM))
            .put(JSONObject().put("role", "user").put("content", content)))
        val r = postJson("https://api.openai.com/v1/chat/completions", body, mapOf("Authorization" to "Bearer $key"))
        return r.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content").trim()
    }

    /** Transcription OpenAI (Whisper) d'un fichier WAV. */
    fun openAiTranscribe(key: String, wav: ByteArray): String {
        val boundary = "----bvlab${System.currentTimeMillis()}"
        val out = ByteArrayOutputStream()
        fun field(name: String, value: String) = out.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
        field("model", "whisper-1"); field("language", java.util.Locale.getDefault().language)
        out.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"voix.wav\"\r\nContent-Type: audio/wav\r\n\r\n".toByteArray())
        out.write(wav); out.write("\r\n--$boundary--\r\n".toByteArray())
        val c = (URL("https://api.openai.com/v1/audio/transcriptions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 10_000; readTimeout = 60_000
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }
        c.outputStream.use { it.write(out.toByteArray()) }
        return JSONObject(readBody(c)).getString("text").trim()
    }

    // ------------------------------------------------------------------ Gemini (comprend aussi l'audio)

    private fun gemini(key: String, model: String, req: AiRequest): String {
        val parts = JSONArray().put(JSONObject().put("text", req.question))
        req.jpeg?.let { parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", b64(it)))) }
        req.wav?.let { parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "audio/wav").put("data", b64(it)))) }
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
        val r = postJson("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent", body, mapOf("x-goog-api-key" to key))
        val cand = r.getJSONArray("candidates").getJSONObject(0)
        val ps = cand.getJSONObject("content").getJSONArray("parts")
        return (0 until ps.length()).mapNotNull { ps.getJSONObject(it).optString("text").takeIf { t -> t.isNotEmpty() } }.joinToString(" ").trim()
    }

    // ------------------------------------------------------------------ Ollama (IA locale)

    private fun ollama(base: String, token: String, model: String, req: AiRequest): String {
        require(model.isNotBlank()) { "choisissez un modèle (Tester la connexion)" }
        val user = JSONObject().put("role", "user").put("content", req.question)
        req.jpeg?.let { user.put("images", JSONArray().put(b64(it))) }
        val body = JSONObject().put("model", model).put("stream", false)
            .put("messages", JSONArray().put(JSONObject().put("role", "system").put("content", SYSTEM)).put(user))
        val h = if (token.isNotBlank()) mapOf("Authorization" to "Bearer $token") else emptyMap()
        val r = postJson(base.trim().trimEnd('/') + "/api/chat", body, h, readTimeout = 120_000)
        return r.getJSONObject("message").getString("content").trim()
    }

    // ------------------------------------------------------------------ HTTP

    private fun postJson(url: String, body: JSONObject, headers: Map<String, String>, readTimeout: Int = 60_000): JSONObject {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 10_000; this.readTimeout = readTimeout
            setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        return JSONObject(readBody(c))
    }

    private fun readBody(c: HttpURLConnection): String {
        val code = c.responseCode
        if (code !in 200..299) {
            val err = c.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val msg = try { JSONObject(err).let { j -> j.optJSONObject("error")?.optString("message") ?: j.optString("error") } } catch (_: Exception) { err.take(160) }
            error("HTTP $code${if (msg.isNotBlank()) " : $msg" else ""}")
        }
        return c.inputStream.bufferedReader().use { it.readText() }
    }
}
