package com.bvlab.app

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10

/**
 * Diagnostic micro : enregistre quelques secondes depuis le micro du téléphone ou le micro Bluetooth des lunettes
 * (mode appel), ou décode la dernière voix captée par les lunettes (bouton du haut, paquets Opus BLE).
 * Fichiers WAV dans Music/BV200 + niveau sonore, pour savoir qui entend quoi.
 */
object MicTest {
    class Result(val title: String, val device: String, val peakDb: Int, val seconds: Double, val uri: Uri?, val error: String? = null)

    private const val RATE = 16_000

    @SuppressLint("MissingPermission")
    fun record(ctx: Context, bluetooth: Boolean, seconds: Int = 4): Result {
        val title = if (bluetooth) "Micro Bluetooth (lunettes)" else "Micro du téléphone"
        val am = ctx.getSystemService(AudioManager::class.java)
        var btDevice: AudioDeviceInfo? = null
        try {
            if (bluetooth) {
                if (Build.VERSION.SDK_INT >= 31) {
                    btDevice = am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || (Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET) }
                        ?: return Result(title, "—", 0, 0.0, null, "Aucun micro Bluetooth disponible (audio des lunettes coupé ?)")
                    am.mode = AudioManager.MODE_IN_COMMUNICATION
                    am.setCommunicationDevice(btDevice)
                } else {
                    @Suppress("DEPRECATION") am.startBluetoothSco(); am.mode = AudioManager.MODE_IN_COMMUNICATION
                }
                // Ouverture de la liaison voix (SCO) : on attend qu'elle soit vraiment active (max 5 s) + 0,5 s de marge
                val t0 = System.currentTimeMillis()
                while (System.currentTimeMillis() - t0 < 5_000) {
                    val on = if (Build.VERSION.SDK_INT >= 31) am.communicationDevice?.id == btDevice?.id else @Suppress("DEPRECATION") am.isBluetoothScoOn
                    if (on) break
                    Thread.sleep(100)
                }
                Log.d("Diagnostic micro : liaison Bluetooth voix prête en ${System.currentTimeMillis() - t0} ms")
                Thread.sleep(500)
            }
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val src = if (bluetooth) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.MIC
            val rec = AudioRecord(src, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, RATE))
            btDevice?.let { rec.setPreferredDevice(it) }
            val pcm = ShortArray(RATE * seconds)
            rec.startRecording()
            var n = 0
            while (n < pcm.size) { val r = rec.read(pcm, n, minOf(1600, pcm.size - n)); if (r <= 0) break; n += r }
            val routed = rec.routedDevice?.let { "${it.productName} (${typeName(it.type)})" } ?: "?"
            rec.stop(); rec.release()
            val data = pcm.copyOf(n)
            val uri = save(ctx, VoiceAudio.wav(data), if (bluetooth) "micro_bt" else "micro_tel")
            return Result(title, routed, peakDb(data), n / RATE.toDouble(), uri)
        } catch (e: Exception) {
            return Result(title, "—", 0, 0.0, null, e.message ?: e.javaClass.simpleName)
        } finally {
            if (bluetooth) {
                if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice() else @Suppress("DEPRECATION") am.stopBluetoothSco()
                am.mode = AudioManager.MODE_NORMAL
            }
        }
    }

    /** Dernière voix envoyée par les lunettes en BLE (bouton du haut) : décodage Opus → WAV. */
    fun lastGlassesVoice(ctx: Context): Result {
        val title = "Voix captée par les lunettes (bouton du haut)"
        val packets = Assistant.lastVoicePackets
            ?: return Result(title, "—", 0, 0.0, null, "Pas encore de voix : faites un appui court sur le bouton du haut")
        return try {
            val pcm = VoiceAudio.decodeToPcm16k(packets)
            Result(title, "Micro des lunettes (BLE, ${packets.size} paquets Opus)", peakDb(pcm), pcm.size / RATE.toDouble(), save(ctx, VoiceAudio.wav(pcm), "voix_lunettes"))
        } catch (e: Exception) { Result(title, "—", 0, 0.0, null, "Décodage impossible : ${e.message ?: e.javaClass.simpleName}") }
    }

    private var player: MediaPlayer? = null
    fun play(ctx: Context, uri: Uri) {
        player?.release()
        player = MediaPlayer.create(ctx, uri)?.apply { setOnCompletionListener { it.release(); if (player === it) player = null }; start() }
    }

    private fun peakDb(pcm: ShortArray): Int {
        val peak = pcm.maxOfOrNull { abs(it.toInt()) } ?: 0
        return if (peak == 0) -99 else (20 * log10(peak / 32767.0)).toInt()
    }

    private fun typeName(t: Int) = when (t) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "micro intégré"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth appel"
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth LE"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "casque filaire"
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> "USB"
        else -> "type $t"
    }

    private fun save(ctx: Context, wav: ByteArray, prefix: String): Uri? = try {
        val name = "${prefix}_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.wav"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Music/BV200")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)!!
        ctx.contentResolver.openOutputStream(uri)!!.use { it.write(wav) }
        Log.d("Diagnostic micro : $name enregistré (Music/BV200)")
        uri
    } catch (e: Exception) { Log.d("Diagnostic micro : enregistrement échoué : $e"); null }
}
