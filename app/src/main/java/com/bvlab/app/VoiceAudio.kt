package com.bvlab.app

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume

/**
 * Voix du bouton du haut : paquets Opus (cmd 0x59, SILK 16 kHz mono, 20 ms) → PCM 16 kHz → WAV ou texte.
 */
object VoiceAudio {

    /** Décode les paquets Opus en PCM 16 bits mono 16 kHz (décodeur Android « audio/opus »). */
    fun decodeToPcm16k(packets: List<ByteArray>): ShortArray {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, 48_000, 1)
        // En-tête « OpusHead » (RFC 7845) : version 1, 1 canal, pre-skip 0, 16 kHz d'origine, gain 0, mapping 0
        val head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN)
            .put("OpusHead".toByteArray()).put(1).put(1).putShort(0).putInt(16_000).putShort(0).put(0)
        head.flip()
        fmt.setByteBuffer("csd-0", head)
        fmt.setByteBuffer("csd-1", ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(0).flip() as ByteBuffer)
        fmt.setByteBuffer("csd-2", ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(80_000_000).flip() as ByteBuffer)
        val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        codec.configure(fmt, null, null, 0)
        codec.start()
        val out = ByteArrayOutputStream()
        val info = MediaCodec.BufferInfo()
        var rate = 48_000; var channels = 1
        var i = 0; var eosSent = false; var done = false
        while (!done) {
            if (!eosSent) {
                val idx = codec.dequeueInputBuffer(10_000)
                if (idx >= 0) {
                    val buf = codec.getInputBuffer(idx)!!
                    buf.clear()
                    if (i < packets.size) {
                        buf.put(packets[i]); codec.queueInputBuffer(idx, 0, packets[i].size, i * 20_000L, 0); i++
                    } else { codec.queueInputBuffer(idx, 0, 0, i * 20_000L, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eosSent = true }
                }
            }
            val o = codec.dequeueOutputBuffer(info, 10_000)
            when {
                o >= 0 -> {
                    val b = codec.getOutputBuffer(o)!!
                    val chunk = ByteArray(info.size); b.position(info.offset); b.get(chunk); out.write(chunk)
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) done = true
                }
                o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
            }
        }
        codec.stop(); codec.release()
        val bytes = out.toByteArray()
        val pcm = ShortArray(bytes.size / 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm)
        // Mono + rééchantillonnage vers 16 kHz (moyenne par groupe : 48 kHz → 3 échantillons)
        val mono = if (channels == 1) pcm else ShortArray(pcm.size / channels) { k -> (0 until channels).sumOf { pcm[k * channels + it].toInt() }.div(channels).toShort() }
        if (rate == 16_000) return mono
        val f = rate / 16_000
        return ShortArray(mono.size / f) { k -> (0 until f).sumOf { mono[k * f + it].toInt() }.div(f).toShort() }
    }

    fun wav(pcm: ShortArray, rate: Int = 16_000): ByteArray {
        val data = pcm.size * 2
        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(data)
        for (s in pcm) b.putShort(s)
        return b.array()
    }

    /**
     * Transcription par la reconnaissance vocale d'Android, à partir de l'audio des lunettes
     * (EXTRA_AUDIO_SOURCE, Android 13+). Renvoie null si indisponible ou rien compris.
     */
    suspend fun transcribe(ctx: Context, pcm: ShortArray): String? {
        if (Build.VERSION.SDK_INT < 33 || !SpeechRecognizer.isRecognitionAvailable(ctx)) return null
        val (read, write) = ParcelFileDescriptor.createPipe()
        // Écriture du PCM dans le tube (thread à part : le tube a une taille limitée)
        Thread {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(write).use { os ->
                    val bb = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                    for (s in pcm) bb.putShort(s)
                    os.write(bb.array())
                }
            } catch (_: Exception) {}
        }.start()
        return try {
            withTimeout(20_000) {
                withContext(Dispatchers.Main) {
                    suspendCancellableCoroutine { cont ->
                        val sr = if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx))
                            SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) else SpeechRecognizer.createSpeechRecognizer(ctx)
                        fun finish(text: String?) {
                            if (cont.isActive) cont.resume(text)
                            try { sr.destroy() } catch (_: Exception) {}
                            try { read.close() } catch (_: Exception) {}
                        }
                        sr.setRecognitionListener(object : RecognitionListener {
                            override fun onResults(results: Bundle?) =
                                finish(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() })
                            override fun onError(error: Int) { Log.d("Reconnaissance vocale : erreur $error"); finish(null) }
                            override fun onReadyForSpeech(params: Bundle?) {}
                            override fun onBeginningOfSpeech() {}
                            override fun onRmsChanged(rmsdB: Float) {}
                            override fun onBufferReceived(buffer: ByteArray?) {}
                            override fun onEndOfSpeech() {}
                            override fun onPartialResults(partialResults: Bundle?) {}
                            override fun onEvent(eventType: Int, params: Bundle?) {}
                        })
                        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, java.util.Locale.getDefault().toLanguageTag())
                            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read)
                            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16_000)
                        sr.startListening(i)
                        cont.invokeOnCancellation { try { sr.destroy() } catch (_: Exception) {} }
                    }
                }
            }
        } catch (e: Exception) { Log.d("Reconnaissance vocale impossible : $e"); null }
    }
}
