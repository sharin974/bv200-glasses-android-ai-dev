package com.bvlab.app

import android.content.Context
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Assistant IA des lunettes.
 * - Bouton du haut (appui court) : la voix arrive en paquets Opus → texte → IA → réponse lue dans les lunettes.
 * - Double appui bas : photo IA ; si une question suit dans les 3 s elle l'accompagne, sinon « Dis-moi ce que tu vois ».
 * - Une question posée moins de 15 s après une photo est envoyée avec cette photo.
 */
object Assistant {
    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())

    private var lastPhoto: ByteArray? = null
    private var lastPhotoAt = 0L
    private var listening = false

    private const val PHOTO_WAIT_MS = 3_000L
    private const val PHOTO_WITH_QUESTION_MS = 15_000L

    fun init(c: Context) { app = c.applicationContext }

    private val provider get() = Settings.aiProvider(app)
    private val usesApi get() = provider != "ga"

    // ---------------------------------------------------------------- événements des lunettes

    /** Notif 73 03 : début de la capture voix. */
    fun onVoiceStart() {
        if (!usesApi) { Glasses.launchPhoneAssistant(); return }
        listening = true
        main.removeCallbacks(photoAlone)
        ui { AppState.aiStatus = "Écoute…"; AppState.aiError = null }
    }

    /** Notif 73 0A : fin de la capture voix, avec les paquets Opus reçus. */
    fun onVoiceEnd(packets: List<ByteArray>) {
        listening = false
        if (packets.isNotEmpty()) lastVoicePackets = packets
        if (!usesApi) return
        if (packets.size < 10) { ui { AppState.aiStatus = null }; Log.d("Assistant : voix trop courte (${packets.size} paquets)"); return }
        val photo = lastPhoto?.takeIf { System.currentTimeMillis() - lastPhotoAt < PHOTO_WITH_QUESTION_MS }
        lastPhoto = null
        scope.launch { handleVoice(packets, photo) }
    }

    /** Photo IA reçue en entier (double appui bas). */
    fun onPhoto(jpeg: ByteArray) {
        if (!usesApi) return
        lastPhotoBytes = jpeg
        lastPhoto = jpeg; lastPhotoAt = System.currentTimeMillis()
        main.removeCallbacks(photoAlone)
        if (!listening) main.postDelayed(photoAlone, PHOTO_WAIT_MS)
    }

    private val photoAlone = Runnable {
        val jpeg = lastPhoto ?: return@Runnable
        if (listening) return@Runnable
        lastPhoto = null
        val q = Settings.photoPrompt(app)
        scope.launch { askAndSpeak(q, jpeg) }
    }

    // ---------------------------------------------------------------- traitement

    private suspend fun handleVoice(packets: List<ByteArray>, photo: ByteArray?) {
        ui { AppState.aiBusy = true; AppState.aiStatus = "Transcription…" }
        try {
            val pcm = VoiceAudio.decodeToPcm16k(packets)
            Log.d("Assistant : voix ${packets.size} paquets → ${pcm.size / 16} ms de son")
            val wav by lazy { VoiceAudio.wav(pcm) }
            val gptKey = Settings.apiKey(app, "gpt")
            var text: String? = null
            if (provider == "gpt" && gptKey.isNotBlank()) text = runCatching { AiClients.openAiTranscribe(gptKey, wav) }.getOrNull()
            if (text.isNullOrBlank() && provider != "gemini") text = VoiceAudio.transcribe(app, pcm)
            if (text.isNullOrBlank() && provider != "gpt" && provider != "gemini" && gptKey.isNotBlank())
                text = runCatching { AiClients.openAiTranscribe(gptKey, wav) }.getOrNull()
            Log.d("Assistant : transcription « ${text ?: "—"} »")
            when {
                !text.isNullOrBlank() -> askAndSpeak(text, photo)
                // Gemini comprend directement l'audio
                provider == "gemini" -> askAndSpeak("Réponds à la question posée dans l'enregistrement audio joint.", photo, wav, shown = "🎤 question vocale")
                else -> fail("Je n'ai pas compris la question.", speak = true)
            }
        } catch (e: Exception) {
            Log.d("Assistant : échec voix : $e")
            fail("Voix illisible : ${e.message ?: e.javaClass.simpleName}", speak = false)
        }
    }

    private suspend fun askAndSpeak(question: String, jpeg: ByteArray?, wav: ByteArray? = null, shown: String = question) {
        val p = provider
        ui {
            AppState.aiBusy = true; AppState.aiStatus = "Réflexion…"; AppState.aiError = null
            AppState.aiQuestion = shown; AppState.aiAnswer = null; AppState.aiWithPhoto = jpeg != null
        }
        val t0 = System.currentTimeMillis()
        try {
            val answer = ask(p, AiRequest(question, jpeg, wav))
            Log.d("Assistant ($p, ${System.currentTimeMillis() - t0} ms) : $answer")
            ui { AppState.aiAnswer = answer; AppState.aiStatus = null; AppState.aiBusy = false }
            if (Settings.speakAnswer(app)) speak(answer)
        } catch (e: Exception) {
            Log.d("Assistant ($p) : erreur $e")
            fail(e.message ?: e.javaClass.simpleName, speak = true)
        }
    }

    /** Appel direct à l'IA choisie (bloquant). */
    fun ask(p: String, req: AiRequest): String {
        val model = Settings.model(app, p)
        return AiClients.ask(p, model, Settings.apiKey(app, p), req, Settings.localUrl(app), Settings.localToken(app))
            .ifBlank { "Je n'ai pas de réponse." }
    }

    /** Bouton « Tester » de l'écran Assistant : petite question, réponse lue. */
    fun test(withPhoto: Boolean = false) {
        val jpeg = if (withPhoto) lastPhotoBytes else null
        scope.launch { askAndSpeak(if (jpeg != null) Settings.photoPrompt(app) else "Présente-toi en une phrase.", jpeg) }
    }

    /** Dernière voix captée par les lunettes (diagnostic micro). */
    @Volatile var lastVoicePackets: List<ByteArray>? = null

    /** Dernière photo IA (pour le test « avec photo »). */
    @Volatile var lastPhotoBytes: ByteArray? = null

    private fun fail(msg: String, speak: Boolean) {
        ui { AppState.aiError = msg; AppState.aiStatus = null; AppState.aiBusy = false }
        if (speak && Settings.speakAnswer(app)) speak("Désolé, l'assistant n'a pas pu répondre.")
    }

    // ---------------------------------------------------------------- synthèse vocale (vers les lunettes en Bluetooth)

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pending: String? = null

    fun speak(text: String) = main.post {
        if (tts == null) {
            pending = text
            tts = TextToSpeech(app) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (!ttsReady) { Log.d("Synthèse vocale indisponible ($status)"); return@TextToSpeech }
                tts?.language = Locale.getDefault()
                tts?.setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                pending?.let { say(it) }; pending = null
            }
        } else if (ttsReady) say(text) else pending = text
    }

    private fun say(text: String) { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "bvlab") }

    fun stopSpeaking() = main.post { tts?.stop() }
}
