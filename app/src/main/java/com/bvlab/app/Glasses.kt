package com.bvlab.app

import android.content.Context
import android.net.Network
import android.os.Handler
import android.os.Looper
import kotlin.concurrent.thread

/** Enchaînements de haut niveau : synchro des médias, live feed. */
object Glasses {
    lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())

    fun init(c: Context) {
        if (::app.isInitialized) return
        app = c.applicationContext
        GlassesBle.init(app)
        GlassesBle.listeners.add(::onFrame)
    }

    /** Flux voix (cmd 0x59) en cours : trames regroupées, contenu brut gardé pour analyse. */
    private val voice = java.io.ByteArrayOutputStream()
    private var voiceFrames = 0

    private fun onFrame(f: Frame) {
        if (f.cmd == Proto.CMD_VOICE) {
            if (voiceFrames == 0) Log.d("← 0x59 flux voix… (1re trame : ${Proto.hex(f.payload)})")
            voiceFrames++
            // Chaque trame préfixée par sa longueur (u16 LE) pour pouvoir redécouper le fichier.
            voice.write(f.payload.size and 0xFF); voice.write(f.payload.size shr 8); voice.write(f.payload)
            return
        }
        Log.d("← " + Proto.describe(f))
        if (f.cmd != Proto.CMD_NOTIFY || f.payload.isEmpty()) return
        val p = f.payload
        when (Proto.u8(p, 0)) {
            10 -> saveVoice()
            1 -> if (p.size >= 7) AppState.lastMedia = "photos ${Proto.u16(p, 1)} · vidéos ${Proto.u16(p, 3)} · audios ${Proto.u16(p, 5)}"
            5 -> AppState.charging = p.size > 2 && Proto.u8(p, 2) == 1
            8 -> if (p.size >= 5) AppState.glassIp = (1..4).joinToString(".") { Proto.u8(p, it).toString() }
        }
    }

    /** Enregistre le flux voix brut dans files/voix/ (récupérable : adb shell run-as com.bvlab.app …). */
    private fun saveVoice() {
        if (voiceFrames == 0) return
        val bytes = voice.toByteArray(); val n = voiceFrames
        voice.reset(); voiceFrames = 0
        try {
            val dir = java.io.File(app.filesDir, "voix").apply { mkdirs() }
            val file = java.io.File(dir, "voix_${System.currentTimeMillis()}.bin")
            file.writeBytes(bytes)
            Log.d("Flux voix : $n trames, ${bytes.size - 2 * n} octets → ${file.name}")
        } catch (e: Exception) { Log.d("Flux voix : $n trames (enregistrement échoué : $e)") }
    }

    fun cmd(payload: ByteArray) = GlassesBle.send(Proto.CMD_GLASSES, payload)

    /** Attend la prochaine trame qui satisfait `match` (ou le timeout), puis exécute `then` sur le thread principal. */
    private fun waitFrame(timeoutMs: Long, match: (Frame) -> Boolean, then: () -> Unit) {
        var done = false
        lateinit var l: (Frame) -> Unit
        l = { f ->
            if (!done && match(f)) { done = true; GlassesBle.listeners.remove(l); then() }
        }
        GlassesBle.listeners.add(l)
        main.postDelayed({
            if (!done) {
                done = true; GlassesBle.listeners.remove(l)
                Log.d("Pas de réponse attendue en $timeoutMs ms, on continue")
                then()
            }
        }, timeoutMs)
    }

    /** Demande aux lunettes d'ouvrir leur Wi-Fi (`wifiCmd`), s'y connecte, puis donne réseau + IP. */
    private fun openWifi(wifiCmd: ByteArray, then: (Network, String) -> Unit) {
        if (!GlassesBle.isReady) { Log.d("⚠ Connecte d'abord les lunettes en Bluetooth"); return }
        AppState.glassIp = null
        AppState.wifiState = "Activation Wi-Fi lunettes…"
        cmd(wifiCmd)
        // Les lunettes répondent (~1-4 s) avec le SSID et le mot de passe de leur Wi-Fi.
        waitFrame(8_000, { f ->
            f.cmd == Proto.CMD_GLASSES && Proto.wifiCredentials(f.payload)?.also { (s, pw) ->
                AppState.ssid = s; AppState.password = pw
            } != null
        }) {
            AppState.wifiState = "Connexion à ${AppState.ssid}…"
            GlassesWifi.connect(app, AppState.ssid, AppState.password,
                onOk = { net ->
                    AppState.wifiState = "Connecté"
                    waitIp(net, 0, then)
                },
                onFail = { AppState.wifiState = "Échec : $it" })
        }
    }

    private fun waitIp(net: Network, tries: Int, then: (Network, String) -> Unit) {
        val ip = AppState.glassIp
        if (ip != null) { Log.d("IP lunettes (BLE) : $ip"); then(net, ip); return }
        if (tries >= 15) {
            val gw = GlassesWifi.gateway(app)
            if (gw == null) { Log.d("⚠ IP des lunettes inconnue"); AppState.wifiState = "IP inconnue"; return }
            Log.d("IP lunettes (passerelle) : $gw"); AppState.glassIp = gw; then(net, gw); return
        }
        main.postDelayed({ waitIp(net, tries + 1, then) }, 200)
    }

    fun syncMedia() {
        AppState.syncStatus = "Préparation…"
        openWifi(Proto.WIFI_HOTSPOT) { net, ip ->
            thread(name = "sync") {
                MediaSync.run(app, net, ip)
                ui { GlassesWifi.disconnect(app); AppState.wifiState = "Déconnecté (synchro finie)" }
            }
        }
    }

    fun startLive() {
        openWifi(Proto.LIVE_HOTSPOT) { net, ip ->
            RtspProxy.start(net, ip)
            AppState.liveUrl = "rtsp://127.0.0.1:8554/ch0"
            // laisse le temps au serveur RTSP des lunettes de démarrer
            main.postDelayed({ AppState.liveRunning = true; AppState.playerKey++ }, 1_000)
        }
    }

    fun stopLive() {
        AppState.liveRunning = false
        RtspProxy.stop()
        if (GlassesBle.isReady) cmd(Proto.LIVE_STOP)
        GlassesWifi.disconnect(app)
        AppState.wifiState = "Déconnecté"
    }

    fun disconnectWifi() {
        RtspProxy.stop()
        AppState.liveRunning = false
        GlassesWifi.disconnect(app)
        AppState.wifiState = "Déconnecté"
    }
}
