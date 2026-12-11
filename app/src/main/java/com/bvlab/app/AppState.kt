package com.bvlab.app

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class FoundDevice(val name: String, val address: String, val rssi: Int, val looksLikeGlasses: Boolean)

/** État observable par l'interface (Compose). Toujours modifié depuis le thread principal. */
object AppState {
    var bleState by mutableStateOf("Déconnecté")
    /** Bluetooth du téléphone allumé. */
    var btOn by mutableStateOf(true)
    var wifiState by mutableStateOf("—")
    var glassIp by mutableStateOf<String?>(null)
    var charging by mutableStateOf<Boolean?>(null)
    var battery by mutableStateOf<Int?>(null)
    var serviceRunning by mutableStateOf(false)
    var classicBtOn by mutableStateOf<Boolean?>(null)
    var classicBtConnected by mutableStateOf<Boolean?>(null)
    var wearDetection by mutableStateOf<Boolean?>(null)
    var lastMedia by mutableStateOf("—")
    var syncStatus by mutableStateOf("—")

    var deviceName by mutableStateOf<String?>(null)
    var deviceAddress by mutableStateOf<String?>(null)
    var ssid by mutableStateOf("")
    var password by mutableStateOf(Proto.HOTSPOT_PASSWORD)

    var liveRunning by mutableStateOf(false)
    var liveUrl by mutableStateOf("rtsp://127.0.0.1:8554/ch0")
    var playerKey by mutableStateOf(0)

    // Interface : médias en attente sur les lunettes (notif 0x73 01), firmware, vidéo, synchro, live
    var pendingPhotos by mutableStateOf(0)
    var pendingVideos by mutableStateOf(0)
    var pendingAudios by mutableStateOf(0)
    var firmware by mutableStateOf<String?>(null)
    var videoMaxSec by mutableStateOf<Int?>(null)
    var recording by mutableStateOf(false)
    var recStart by mutableStateOf(0L)
    var syncing by mutableStateOf(false)
    var lastSyncAt by mutableStateOf(0L)
    // Progression du transfert : fichier en cours (index à partir de 1), total, avancement du fichier (null = taille inconnue)
    var syncIndex by mutableStateOf(0)
    var syncTotal by mutableStateOf(0)
    var syncFile by mutableStateOf<String?>(null)
    var syncFileProgress by mutableStateOf<Float?>(null)
    /** Avancement global 0..1 (fichiers terminés + part du fichier en cours), null avant le début. */
    val syncOverall: Float?
        get() = if (syncTotal <= 0 || syncIndex <= 0) null
            else ((syncIndex - 1) + (syncFileProgress ?: 0f)) / syncTotal
    var mediaVersion by mutableStateOf(0)       // incrémenté à chaque nouveau fichier enregistré (Galerie)
    var liveStarting by mutableStateOf(false)
    // Notif 0x73 0B (toutes les ~3 s pendant vidéo / audio / Wi-Fi / live) : température des lunettes (supposée °C)
    var glassTemp by mutableStateOf<Int?>(null)
    var glassTempAt by mutableStateOf(0L)
    var glassTempStart by mutableStateOf<Int?>(null)   // première valeur de la session (pour voir la montée)
    /** Température récente (< 15 s), sinon null : les lunettes ne l'envoient que pendant vidéo / audio / Wi-Fi / live. */
    fun recentTemp(now: Long = System.currentTimeMillis()): Int? = glassTemp?.takeIf { now - glassTempAt < 15_000 }
    /** Montée depuis le début de la session (null si pas de hausse). */
    fun tempRise(t: Int): Int? = glassTempStart?.let { t - it }?.takeIf { it > 0 }

    var aiPhoto by mutableStateOf<android.graphics.Bitmap?>(null)
    var aiPhotoStatus by mutableStateOf("—")

    // Assistant IA : dernier échange
    var aiBusy by mutableStateOf(false)
    var aiStatus by mutableStateOf<String?>(null)     // « Écoute… », « Réflexion… »
    var aiQuestion by mutableStateOf<String?>(null)
    var aiAnswer by mutableStateOf<String?>(null)
    var aiError by mutableStateOf<String?>(null)
    var aiWithPhoto by mutableStateOf(false)

    /** Demande d'ouverture de l'onglet Montre (appui sur sa notification). */
    var openWatch by mutableStateOf(false)

    val devices = mutableStateListOf<FoundDevice>()
}

object Log {
    val lines = mutableStateListOf<String>()
    private val main = Handler(Looper.getMainLooper())
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.FRANCE)

    fun d(msg: String) {
        val line = "${fmt.format(Date())}  $msg"
        android.util.Log.d("BVLab", msg)
        main.post {
            lines.add(0, line)
            while (lines.size > 600) lines.removeAt(lines.lastIndex)
        }
    }
}

fun ui(block: () -> Unit) {
    if (Looper.myLooper() == Looper.getMainLooper()) block() else Handler(Looper.getMainLooper()).post(block)
}
