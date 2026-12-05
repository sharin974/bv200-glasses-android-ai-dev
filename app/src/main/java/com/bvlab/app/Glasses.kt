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
        GlassesBle.onReady = ::onConnected
    }

    private var lastInit = 0L

    /** Reconnexion aux dernières lunettes utilisées (lancement de l'appli, service relancé). */
    fun reconnectLast() {
        val (addr, name) = Settings.lastDevice(app) ?: return
        if (GlassesBle.isReady || GlassesBle.isConnecting) return
        GlassesBle.connect(addr, name, auto = true)
    }

    // ---------------------------------------------------------------- transfert automatique
    private val autoSync = Runnable {
        when {
            !Settings.autoSync(app) -> {}
            AppState.liveRunning -> Log.d("Transfert auto reporté : live en cours")
            syncing -> Log.d("Transfert auto : synchro déjà en cours")
            !GlassesBle.isReady -> Log.d("Transfert auto annulé : lunettes déconnectées")
            else -> { Log.d("Transfert auto des nouveaux médias"); syncMedia() }
        }
    }

    /** Nouveau média sur les lunettes : on attend un peu (plusieurs photos d'affilée) puis on transfère. */
    private fun scheduleAutoSync() {
        if (!Settings.autoSync(app)) return
        main.removeCallbacks(autoSync)
        main.postDelayed(autoSync, Settings.AUTO_SYNC_DELAY_MS)
        AppState.syncStatus = "Transfert auto dans ${Settings.AUTO_SYNC_DELAY_MS / 1000} s…"
    }

    @Volatile var syncing = false
        private set

    /** Séquence de l'appli officielle à la connexion : heure, capacités, versions, batterie. */
    private fun onConnected() {
        val now = System.currentTimeMillis()
        if (now - lastInit < 5_000) return   // « Prêt » peut arriver deux fois
        lastInit = now
        val t = Proto.timePayload()
        Log.d("Mise à l'heure des lunettes (langue ${t[6]}, fuseau ${t[7]})")
        GlassesBle.send(Proto.CMD_TIME, t)
        main.postDelayed({
            GlassesBle.send(Proto.CMD_CAPS, byteArrayOf(1, 0))
            GlassesBle.send(Proto.CMD_INFO, byteArrayOf(0, 0))
            GlassesBle.send(Proto.CMD_BATTERY, byteArrayOf(0, 0))
            GlassesBle.send(Proto.CMD_CLASSIC_BT, byteArrayOf(1, 0))
            GlassesBle.send(Proto.CMD_WEAR, byteArrayOf(1, 0))
        }, 1_500)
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
        if (f.cmd == Proto.CMD_IMAGE) { onImageChunk(f.payload); return }
        Log.d("← " + Proto.describe(f))
        if (f.cmd == Proto.CMD_BATTERY && f.payload.size >= 2) { AppState.battery = Proto.u8(f.payload, 0); onCharging(Proto.u8(f.payload, 1) == 1) }
        if (f.cmd == Proto.CMD_CLASSIC_BT && f.payload.size >= 3) { AppState.classicBtOn = Proto.u8(f.payload, 1) == 1; AppState.classicBtConnected = Proto.u8(f.payload, 2) == 1; AudioTileService.update(app) }
        if (f.cmd == Proto.CMD_WEAR && f.payload.size >= 2) AppState.wearDetection = Proto.u8(f.payload, 1) == 1
        if (f.cmd != Proto.CMD_NOTIFY || f.payload.isEmpty()) return
        val p = f.payload
        when (Proto.u8(p, 0)) {
            2 -> fetchAiPhoto()
            10 -> saveVoice()
            1 -> {
                if (p.size >= 7) AppState.lastMedia = "photos ${Proto.u16(p, 1)} · vidéos ${Proto.u16(p, 3)} · audios ${Proto.u16(p, 5)}"
                // Les compteurs = médias pas encore transférés (remis à 0 après une synchro).
                if (p.size >= 7 && Proto.u16(p, 1) + Proto.u16(p, 3) + Proto.u16(p, 5) > 0) scheduleAutoSync()
            }
            5 -> { onCharging(p.size > 2 && Proto.u8(p, 2) == 1); if (p.size > 1) AppState.battery = Proto.u8(p, 1) }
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

    // ---------------------------------------------------------------- photo IA (double appui bas)
    // Protocole (appli officielle) : on demande chaque morceau avec cmd 0xFD `01 <index u16 LE>` ;
    // réponse cmd 0xFD : `?? | total u16 LE | index u16 LE | octets JPEG`. Morceaux mis bout à bout.

    private val image = java.io.ByteArrayOutputStream()
    private var imageNext = -1          // prochain index attendu, -1 = pas de transfert en cours
    private var imageT0 = 0L
    private val imageTimeout = Runnable {
        if (imageNext >= 0) {
            Log.d("⚠ Photo IA : plus de réponse après le morceau $imageNext, abandon")
            AppState.aiPhotoStatus = "Échec (délai dépassé)"
            imageNext = -1
        }
    }

    /** Lance le transfert de la photo IA (appelé sur la notif 73 02, ou à la main). */
    fun fetchAiPhoto() {
        image.reset(); imageNext = 0; imageT0 = System.currentTimeMillis()
        AppState.aiPhotoStatus = "Réception…"
        Log.d("Photo IA : demande du transfert")
        requestChunk(0)
    }

    private fun requestChunk(i: Int) {
        GlassesBle.send(Proto.CMD_IMAGE, Proto.imageRequest(i))
        main.removeCallbacks(imageTimeout); main.postDelayed(imageTimeout, 5_000)
    }

    private fun onImageChunk(p: ByteArray) {
        if (p.size < 5) { Log.d("← 0xFD trop court : ${Proto.hex(p)}"); return }
        val total = Proto.u16(p, 1); val idx = Proto.u16(p, 3)
        if (imageNext < 0) { Log.d("← 0xFD hors transfert : morceau ${idx + 1}/$total"); return }
        if (total <= 0) { Log.d("← 0xFD total=0 (pas de photo ?) : ${Proto.hex(p)}"); return }
        if (idx != imageNext) Log.d("⚠ Photo IA : morceau $idx reçu, $imageNext attendu")
        image.write(p, 5, p.size - 5)
        AppState.aiPhotoStatus = "Réception ${idx + 1}/$total…"
        if (idx + 1 < total) { imageNext = idx + 1; requestChunk(imageNext); return }
        // dernier morceau
        main.removeCallbacks(imageTimeout); imageNext = -1
        val bytes = image.toByteArray(); image.reset()
        val s = (System.currentTimeMillis() - imageT0) / 1000.0
        val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        Log.d("✅ Photo IA : $total morceaux, ${bytes.size} octets en %.1f s, image ${bmp?.let { "${it.width}×${it.height}" } ?: "ILLISIBLE"}".format(s))
        AppState.aiPhoto = bmp
        val name = MediaSync.saveImage(app, bytes, "IA_${java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())}.jpg")
        AppState.aiPhotoStatus = "${bmp?.let { "${it.width}×${it.height}" } ?: "illisible"} · ${bytes.size / 1024} Ko${name?.let { " → Galerie" } ?: ""}"
    }

    // ---------------------------------------------------------------- Bluetooth audio (appels / musique)

    /** Allume / coupe le Bluetooth classique des lunettes (appels, musique). La liaison de commandes reste. */
    fun setClassicBt(on: Boolean) {
        Log.d("Bluetooth audio des lunettes : ${if (on) "allumage" else "coupure"}")
        GlassesBle.send(Proto.CMD_CLASSIC_BT, byteArrayOf(2, if (on) 1 else 2))
        main.postDelayed({ GlassesBle.send(Proto.CMD_CLASSIC_BT, byteArrayOf(1, 0)) }, 3_000)
        // Rallumage : le téléphone ne se reconnecte pas tout seul, on l'y pousse.
        if (on) AppState.deviceAddress?.let { addr -> main.postDelayed({ ClassicAudio.reconnect(app, addr) }, 2_000) }
    }

    fun setWearDetection(on: Boolean) {
        GlassesBle.send(Proto.CMD_WEAR, byteArrayOf(2, if (on) 1 else 0))
        main.postDelayed({ GlassesBle.send(Proto.CMD_WEAR, byteArrayOf(1, 0)) }, 500)
    }

    /** Changement d'état de charge : option « couper l'audio quand elles sont en charge (rangées) ». */
    private fun onCharging(now: Boolean) {
        val before = AppState.charging
        AppState.charging = now
        if (before == null || before == now || !Settings.audioOffWhenCharging(app)) return
        if (now) { Log.d("Lunettes mises en charge → coupure du Bluetooth audio"); setClassicBt(false) }
        else { Log.d("Lunettes retirées de la charge → Bluetooth audio rallumé"); setClassicBt(true) }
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
        if (!GlassesBle.isReady) { Log.d("⚠ Connecte d'abord les lunettes en Bluetooth"); if (syncing) { AppState.syncStatus = "Lunettes déconnectées"; endSync() }; return }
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
                onFail = { AppState.wifiState = "Échec : $it"; wifiOff(); if (syncing) { AppState.syncStatus = "Échec Wi-Fi"; endSync() } })
        }
    }

    private fun waitIp(net: Network, tries: Int, then: (Network, String) -> Unit) {
        val ip = AppState.glassIp
        if (ip != null) { Log.d("IP lunettes (BLE) : $ip"); then(net, ip); return }
        if (tries >= 15) {
            val gw = GlassesWifi.gateway(app)
            if (gw == null) { Log.d("⚠ IP des lunettes inconnue"); AppState.wifiState = "IP inconnue"; if (syncing) endSync(); return }
            Log.d("IP lunettes (passerelle) : $gw"); AppState.glassIp = gw; then(net, gw); return
        }
        main.postDelayed({ waitIp(net, tries + 1, then) }, 200)
    }

    fun syncMedia() {
        if (syncing) { Log.d("Synchro déjà en cours"); return }
        main.removeCallbacks(autoSync)
        syncing = true
        AppState.syncStatus = "Préparation…"
        // Filet de sécurité : si le Wi-Fi n'aboutit jamais, on libère le verrou.
        main.postDelayed(syncWatchdog, 120_000)
        openWifi(Proto.WIFI_HOTSPOT) { net, ip ->
            thread(name = "sync") {
                MediaSync.run(app, net, ip)
                ui { wifiOff(); AppState.wifiState = "Déconnecté (synchro finie)"; endSync() }
            }
        }
    }

    private val syncWatchdog = Runnable {
        if (syncing) { Log.d("⚠ Synchro bloquée, abandon"); wifiOff(); AppState.syncStatus = "Échec (délai dépassé)"; endSync() }
    }

    /** Coupe notre connexion au hotspot et éteint le Wi-Fi des lunettes (sinon il reste allumé et chauffe). */
    private fun wifiOff() {
        GlassesWifi.disconnect(app)
        if (GlassesBle.isReady) cmd(Proto.WIFI_OFF)
    }

    private fun endSync() { syncing = false; main.removeCallbacks(syncWatchdog) }

    fun startLive() {
        if (syncing) { Log.d("⚠ Synchro en cours : live impossible pour l'instant"); return }
        main.removeCallbacks(autoSync)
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
        wifiOff()
        AppState.wifiState = "Déconnecté"
    }

    fun disconnectWifi() {
        RtspProxy.stop()
        AppState.liveRunning = false
        wifiOff()
        AppState.wifiState = "Déconnecté"
    }
}
