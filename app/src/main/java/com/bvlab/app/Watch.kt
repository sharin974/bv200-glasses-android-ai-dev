package com.bvlab.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Montre Blackview R60 (kit MoYoung « CRP », voir docs/montre-r60.md) : connexion BLE à côté des lunettes,
 * mise à l'heure, batterie, fréquence cardiaque (FC) en direct, FC « à la journée », mesure forcée régulière
 * (pour que l'écran de la montre affiche une valeur à jour) et journal des mesures.
 */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
object Watch {
    // ---------------------------------------------------------------- état observable (interface)
    var state by mutableStateOf("Pas de montre")
    var ready by mutableStateOf(false)
    var name by mutableStateOf<String?>(null)
    var battery by mutableStateOf<Int?>(null)
    var protocol by mutableStateOf("?")
    var hr by mutableStateOf<Int?>(null)              // dernière FC reçue (bpm)
    var hrAt by mutableStateOf(0L)
    var dayInterval by mutableStateOf<Int?>(null)     // FC à la journée : minutes (0 = arrêt), lu sur la montre
    var measuring by mutableStateOf(false)
    var continuous by mutableStateOf(false)
    val found = mutableStateListOf<FoundDevice>()
    /** FC des dernières heures (heure, bpm), pour le petit graphique. */
    val history = mutableStateListOf<Pair<Long, Int>>()
    /** FC à la journée d'aujourd'hui : 288 créneaux de 5 min (0 = pas de mesure). */
    var dayHrSlots by mutableStateOf(IntArray(288))
    /** Dernière nuit lue sur la montre. */
    var sleep by mutableStateOf<SleepNight?>(null)
    var steps by mutableStateOf<Int?>(null)           // pas du jour
    var distance by mutableStateOf<Int?>(null)        // m
    var calories by mutableStateOf<Int?>(null)        // kcal
    var firmware by mutableStateOf<String?>(null)
    /** Cadran personnalisable tel que lu sur la montre (0x39), null tant qu'inconnu. */
    var face by mutableStateOf<FaceLayout?>(null)
    var faceProgress by mutableStateOf<String?>(null) // état de l'envoi du fond d'écran

    // ---------------------------------------------------------------- GATT
    private fun u(short: String): UUID = UUID.fromString("0000$short-0000-1000-8000-00805f9b34fb")
    private val SVC = u("feea"); private val WRITE = u("fee2"); private val NOTIFY = u("fee3")
    private val HR_SVC = u("180d"); private val HR_CHAR = u("2a37")
    private val BAT_SVC = u("180f"); private val BAT_CHAR = u("2a19")
    private val DIS_SVC = u("180a"); private val MANUF = u("2a29"); private val FW = u("2a28")
    private val STEPS = u("fee1"); private val FILE = u("fee6")
    private val CCCD = u("2902")

    private lateinit var ctx: Context
    private val main = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var fileChar: BluetoothGattCharacteristic? = null
    private var msgMaxBytes = 230                      // longueur max d'un message (0xBB 0B), moins la marge
    private var msgTypes: Set<Int>? = null             // types de messages connus de la montre (0xB9 14)
    private var v1 = true            // protocole V1 (morceaux de 20 octets, b2 = 0x10) tant qu'on ne sait pas
    private var chunk = 20
    private var userDisconnect = false
    private val queue = ArrayDeque<() -> Unit>()
    private var busy = false
    private var rx: ByteArray? = null; private var rxLen = 0
    private var waitWriteCb = false   // écriture avec accusé en cours (sinon : pause fixe, pas de rappel attendu)

    fun init(c: Context) {
        if (::ctx.isInitialized) return
        ctx = c.applicationContext
        WatchMore.init(ctx)
        Settings.watch(ctx)?.let { name = it.second; state = "Déconnectée" }
    }

    private val adapter get() = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter

    // ---------------------------------------------------------------- scan

    private val scanCb = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, r: ScanResult) {
            val n = r.scanRecord?.deviceName ?: r.device.name ?: return
            val moyoung = r.scanRecord?.serviceUuids.orEmpty().any { it == ParcelUuid(SVC) }
            val looks = moyoung || n.contains("R60", true) || n.contains("watch", true) || n.contains("band", true)
            val d = FoundDevice(n, r.device.address, r.rssi, looks)
            ui {
                if (found.any { it.address == d.address && it.name.endsWith("(appairée)") }) return@ui
                val l = found.filter { it.address != d.address } + d
                found.clear(); found.addAll(l.sortedWith(compareByDescending<FoundDevice> { it.looksLikeGlasses }.thenByDescending { it.rssi }))
            }
        }
    }

    fun startScan() {
        val s = adapter?.bluetoothLeScanner ?: return
        found.clear()
        // Montres déjà appairées au téléphone (elles n'émettent souvent plus de signal de recherche)
        adapter?.bondedDevices.orEmpty().filter { it.type != BluetoothDevice.DEVICE_TYPE_CLASSIC }.forEach { b ->
            val n = b.name ?: return@forEach
            found.add(FoundDevice("$n (appairée)", b.address, 0, n.contains("R60", true) || n.contains("watch", true)))
        }
        found.sortByDescending { it.looksLikeGlasses }
        s.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCb)
        state = "Recherche…"
        main.postDelayed({ stopScan() }, 10_000)
    }

    fun stopScan() {
        try { adapter?.bluetoothLeScanner?.stopScan(scanCb) } catch (_: Exception) {}
        if (state == "Recherche…") state = if (Settings.watch(ctx) != null) "Déconnectée" else "Pas de montre"
    }

    // ---------------------------------------------------------------- connexion

    fun connect(address: String, n0: String?, auto: Boolean = false) {
        val n = n0?.removeSuffix(" (appairée)")
        stopScan(); close()
        userDisconnect = false
        Settings.setWatch(ctx, address, n)
        name = n
        if (adapter?.isEnabled != true) { state = GlassesBle.BT_OFF; return }
        val dev: BluetoothDevice = adapter?.getRemoteDevice(address) ?: return
        state = if (auto) "En attente de la montre…" else "Connexion…"
        Log.d("⌚ Connexion${if (auto) " automatique" else ""} à la montre $n ($address)")
        gatt = try { dev.connectGatt(ctx, auto, cb, BluetoothDevice.TRANSPORT_LE) } catch (e: Exception) {
            Log.d("⌚ connectGatt en erreur : $e"); state = "Déconnectée"; null
        }
    }

    /** Liaison morte sans rappel d'Android (Bluetooth du téléphone coupé…). */
    fun linkLost(reason: String) {
        if (gatt == null && !ready) return
        Log.d("⌚ Liaison perdue : $reason")
        close()
        state = if (adapter?.isEnabled == true) "Déconnectée" else GlassesBle.BT_OFF
        if (!userDisconnect && GlassesService.running) main.postDelayed({ reconnectLast() }, 3_000)
    }

    /** Bluetooth du téléphone rallumé. */
    fun onBluetoothOn() {
        if (state == GlassesBle.BT_OFF) state = "Déconnectée"
        reconnectLast()
    }

    /** Reconnexion à la montre enregistrée (service en arrière-plan). */
    fun reconnectLast() {
        if (gatt != null || userDisconnect) return
        Settings.watch(ctx)?.let { connect(it.first, it.second, auto = true) }
    }

    fun disconnect() { userDisconnect = true; close(); state = "Déconnectée" }

    fun forget() { disconnect(); Settings.setWatch(ctx, null, null); name = null; state = "Pas de montre" }

    private fun close() {
        stopForcedMeasure()
        gatt?.let { try { it.disconnect(); it.close() } catch (_: Exception) {} }
        gatt = null; writeChar = null; fileChar = null; ready = false; abortFaceTransfer(false)
        queue.clear(); busy = false; rx = null
    }

    private val cb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) = ui {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                state = "Connectée, découverte…"
                Log.d("⌚ Connectée (status=$status)")
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                Log.d("⌚ Déconnectée (status=$status)")
                try { g.close() } catch (_: Exception) {}
                if (g == gatt) { gatt = null; writeChar = null; ready = false; queue.clear(); busy = false }
                state = if (adapter?.isEnabled == true) "Déconnectée" else GlassesBle.BT_OFF
                if (!userDisconnect && GlassesService.running) main.postDelayed({ reconnectLast() }, 3_000)
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = ui {
            val svc = g.getService(SVC)
            if (svc == null) {
                Log.d("⌚ Service MoYoung FEEA introuvable : services = ${g.services.joinToString { it.uuid.toString().substring(4, 8) }}")
                state = "Montre non reconnue"; return@ui
            }
            writeChar = svc.getCharacteristic(WRITE)
            fileChar = svc.getCharacteristic(FILE)
            svc.getCharacteristic(NOTIFY)?.let { notifyOn(g, it) }
            svc.getCharacteristic(STEPS)?.let { notifyOn(g, it); read(g, it) }
            g.getService(HR_SVC)?.getCharacteristic(HR_CHAR)?.let { notifyOn(g, it) }
            g.getService(BAT_SVC)?.getCharacteristic(BAT_CHAR)?.let { notifyOn(g, it); read(g, it) }
            g.getService(DIS_SVC)?.getCharacteristic(MANUF)?.let { read(g, it) }
            g.getService(DIS_SVC)?.getCharacteristic(FW)?.let { read(g, it) }
            // Tous les autres canaux de notification (FEE7, FEE8, FEE9, 4A02… : événements de la montre)
            val known = setOf(NOTIFY, HR_CHAR, BAT_CHAR, STEPS)
            for (sv in g.services) for (ch in sv.characteristics) {
                val canNotify = ch.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                if (canNotify && ch.uuid !in known && sv.uuid.toString().substring(4, 8) !in setOf("1800", "1801")) {
                    Log.d("⌚ Abonnement ${sv.uuid.toString().substring(4, 8)}/${ch.uuid.toString().substring(4, 8)}"); notifyOn(g, ch)
                }
            }
            enqueue { busy = false; onConnected(g) }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) = ui {
            chunk = ((minOf(mtu, 250) - 3) / 4 * 4).coerceAtLeast(20)
            Log.d("⌚ MTU $mtu → morceaux de $chunk octets"); busy = false; next()
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = ui { busy = false; next() }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = ui {
            if (status != BluetoothGatt.GATT_SUCCESS) Log.d("⌚ Écriture échouée ($status)")
            if (waitWriteCb) { waitWriteCb = false; main.postDelayed({ busy = false; next() }, 30) }
        }

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) { onRead(c, value.copyOf()) }
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { if (Build.VERSION.SDK_INT < 33) onRead(c, c.value?.copyOf() ?: ByteArray(0)) }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) = onData(c.uuid, value.copyOf())
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) { onData(c.uuid, c.value?.copyOf() ?: return) }
    }

    private fun onRead(c: BluetoothGattCharacteristic, v: ByteArray) = ui {
        when (c.uuid) {
            BAT_CHAR -> if (v.isNotEmpty()) battery = v[0].toInt() and 0xFF
            MANUF -> { val s = String(v).trim(); Log.d("⌚ Fabricant : $s"); detectProtocol(s) }
            FW -> { firmware = String(v).trim(); Log.d("⌚ Firmware : $firmware (code $fwCode)") }
            STEPS -> onSteps(v, "lecture")
        }
        busy = false; next()
    }

    private fun detectProtocol(s: String) {
        val newV1 = !(s.contains("MOYOUNG-V2") || s.contains("MOYOUNG-V3"))
        protocol = when { s.contains("V3") -> "V3"; s.contains("V2") -> "V2"; else -> "V1" }
        if (v1 && !newV1) {
            v1 = false
            gatt?.let { g -> enqueue { if (!g.requestMtu(512)) { busy = false; next() } } }
        }
    }

    private fun onConnected(g: BluetoothGatt) {
        Log.d("⌚ Prêt (protocole $protocol)")
        ready = true; state = "Connectée"
        send(0x5A, byteArrayOf(0), forceV1 = true)       // version du protocole
        main.postDelayed({
            syncTime()
            send(0x2F)                                    // réglage FC à la journée
            send(0x33, byteArrayOf(0))                    // pas du jour
            send(0xBB, byteArrayOf(0x0B))                 // longueur max des messages
            send(0xB9, byteArrayOf(0x14, 0))              // types de messages connus
            if (Settings.notifyApps(ctx).isNotEmpty()) send(0x1C, byteArrayOf(1))   // « autres applis » activé sur la montre
            send(0x39)                                    // cadran personnalisable
            WatchMore.queryAll()                          // réglages, réveils, météo
            startForcedMeasureIfEnabled()
            main.removeCallbacks(historyTick); main.postDelayed(historyTick, 2_000)
        }, 800)
    }

    // ---------------------------------------------------------------- réception

    private fun onData(uuid: UUID, v: ByteArray) = ui {
        when (uuid) {
            HR_CHAR -> if (v.size >= 2) {
                // FC standard : octet 1 = bpm ; 4 octets ≠ 1024 en fin = intervalle RR (VFC), ignoré
                val rr = v.size >= 4 && (((v[2].toInt() and 0xFF) shl 8) or (v[3].toInt() and 0xFF)) != 1024
                if (!rr) onHr(v[1].toInt() and 0xFF, "direct")
            }
            BAT_CHAR -> if (v.isNotEmpty()) battery = v[0].toInt() and 0xFF
            STEPS -> onSteps(v, "direct")
            NOTIFY -> assemble(v)
            else -> {
                Log.d("⌚ ← [${uuid.toString().substring(4, 8)}] ${Proto.hex(v)}")
                if (v.size >= 5 && v[0] == 0xFE.toByte() && v[1] == 0xEA.toByte()) assemble(v)
            }
        }
    }

    private fun assemble(v: ByteArray) {
        if (rx == null) {
            if (v.size < 5 || v[0] != 0xFE.toByte() || v[1] != 0xEA.toByte()) { Log.d("⌚ ← ignoré ${Proto.hex(v)}"); return }
            val b2 = v[2].toInt() and 0xFF; val b3 = v[3].toInt() and 0xFF
            rxLen = if (b2 == 0x10) b3 else ((b2 and 1) shl 8) or b3
            rx = v
        } else rx = rx!! + v
        val f = rx!!
        if (f.size < rxLen) return
        rx = null
        onFrame(f[4].toInt() and 0xFF, f.copyOfRange(5, f.size))
    }

    private fun onFrame(cmd: Int, p: ByteArray) {
        Log.d("⌚ ← 0x%02X %s".format(cmd, Proto.hex(p)))
        when (cmd) {
            0x5A -> if (p.size > 1) { val s = String(p, 1, p.size - 1).trim(); Log.d("⌚ Version : $s"); detectProtocol(s) }
            0x6D -> if (p.isNotEmpty()) {
                val bpm = p[0].toInt() and 0xFF
                if (bpm in 40..200) onHr(bpm, "mesure"); measuring = false; main.removeCallbacks(measureTimeout)
            }
            0x68 -> if (p.size >= 2 && p[1].toInt() != 1) onHr(p[0].toInt() and 0xFF, "continu")
            0x2F -> if (p.isNotEmpty()) { dayInterval = (p[0].toInt() and 0xFF) * 5; WatchHrTileService.update(ctx) }
            0x35 -> onDayHistory(p, offset = 0)
            0xB6 -> if (p.size >= 3 && p[0].toInt() == 2 && p[1].toInt() == 0) onDayHistory(p, offset = 2)
                else if (p.size >= 2 && p[0].toInt() == 1 && p[1].toInt() == 0) onSleep(SleepNight.parsePacked(SleepNight.wakeDate(), p.copyOfRange(2, p.size)), "B6")
            0x62 -> if (p.isEmpty() || p[0].toInt() == 0) PhoneControl.startFind(ctx) else PhoneControl.stopFind(ctx, fromWatch = true)
            0x67 -> if (p.isNotEmpty()) PhoneControl.onWatchControl(ctx, p[0].toInt() and 0xFF)
            0x32 -> onSleep(SleepNight.parseTriplets(SleepNight.wakeDate(), p), "32")
            0x33 -> if (p.size >= 10 && p[0].toInt() == 0) onSteps(p.copyOfRange(1, p.size), "journée")
                else if (p.isNotEmpty() && p[0].toInt() == 3) onSleep(SleepNight.parseTriplets(SleepNight.wakeDate().minusDays(1), p.copyOfRange(1, p.size)), "33 veille")
            0xBB -> if (p.size >= 3 && p[0].toInt() == 0x0B) {
                val n = (p[1].toInt() and 0xFF) or ((p[2].toInt() and 0xFF) shl 8)
                if (n > 20) msgMaxBytes = n - 10
                Log.d("⌚ Messages : $n octets max")
            }
            0xB9 -> if (p.size >= 3 && p[0].toInt() == 0x14) {
                msgTypes = (3 until p.size).map { p[it].toInt() and 0xFF }.toSet()
                Log.d("⌚ Types de messages : ${msgTypes!!.sorted()}")
            } else WatchMore.onFrame(cmd, p)
            0x39 -> FaceLayout.parse(p)?.let { face = it; Log.d("⌚ Cadran : $it") }
            0x6E -> onFaceTransfer(p)
            0xBA -> if (p.size >= 3 && p[0].toInt() == 1) {
                facePacket = (p[1].toInt() and 0xFF) or ((p[2].toInt() and 0xFF) shl 8)
                Log.d("⌚ Fichier : paquets de $facePacket octets")
            }
            else -> WatchMore.onFrame(cmd, p)
        }
    }

    // ---------------------------------------------------------------- pas (FEE1 : pas u24 | distance u24 | calories u24, petit-boutiste)

    private fun u24(v: ByteArray, o: Int): Int? {
        if (v.size < o + 3) return null
        val x = (v[o].toInt() and 0xFF) or ((v[o + 1].toInt() and 0xFF) shl 8) or ((v[o + 2].toInt() and 0xFF) shl 16)
        return if (x == 0xFFFFFF) 0 else x
    }

    private var stepsLogged = -1
    private fun onSteps(v: ByteArray, source: String) {
        val s = u24(v, 0) ?: return
        steps = s; distance = u24(v, 3); calories = u24(v, 6)
        if (s != stepsLogged) { stepsLogged = s; Log.d("⌚ 👣 $s pas, ${distance ?: "?"} m, ${calories ?: "?"} kcal ($source)") }
        HealthSync.writeSteps(ctx, s)
    }

    // ---------------------------------------------------------------- cadran personnalisable (0x38 / 0x39 / 0x6E)

    /** Écrit la disposition du cadran (position de l'heure, infos, couleur, MD5 du fond). */
    fun setFaceLayout(l: FaceLayout) {
        if (!ready) return
        send(0x38, l.toBytes())
        face = l
        main.postDelayed({ send(0x39) }, 600)
    }

    private var faceData: ByteArray? = null
    private var faceLayoutPending: FaceLayout? = null
    var facePacket = 244
    private var faceTicks = 0

    /**
     * Envoie un fond d'écran déjà encodé au format de la montre : disposition avec le MD5 du fond d'abord,
     * puis 0x6E <taille u32 BE> ; la montre demande chaque morceau (0x6E <index u16 BE>), envoyé brut sur FEE6,
     * et termine par 0x6E FF FF <CRC> (CRC16 Nordic, départ 0xFEEA).
     */
    fun sendFace(l: FaceLayout, data: ByteArray) {
        if (!ready || fileChar == null) { faceProgress = "Montre non prête"; return }
        faceLayoutPending = l
        send(0x38, l.toBytes())
        faceData = data; facePacket = if (v1) 244 else chunk.coerceAtLeast(20); faceTicks = 0
        faceProgress = "Envoi… 0 %"
        Log.d("⌚ Fond d'écran : ${data.size} octets (${l.compressionName}, ${l.width}×${l.height})")
        val n = data.size
        send(0x6E, byteArrayOf((n shr 24).toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte()))
        main.removeCallbacks(faceWatchdog); main.postDelayed(faceWatchdog, 1_000)
    }

    private val faceWatchdog = object : Runnable {
        override fun run() {
            if (faceData == null) return
            if (++faceTicks >= 30) { Log.d("⌚ Fond d'écran : la montre ne demande plus rien"); abortFaceTransfer(true, "Délai dépassé"); return }
            main.postDelayed(this, 1_000)
        }
    }

    private fun onFaceTransfer(p: ByteArray) {
        val data = faceData ?: return
        if (p.size >= 4 && p[0] == 0xFF.toByte() && p[1] == 0xFF.toByte()) {
            val got = ((p[2].toInt() and 0xFF) shl 8) or (p[3].toInt() and 0xFF)
            val want = crcFile(data)
            val ok = got == want || got == (((want and 0xFF) shl 8) or (want shr 8))
            Log.d("⌚ Fond d'écran terminé : CRC montre %04X, BV Lab %04X → %s".format(got, want, if (ok) "OK" else "ÉCHEC"))
            send(0x6E, if (ok) ByteArray(4) else ByteArray(4) { 0xFF.toByte() })
            faceData = null; main.removeCallbacks(faceWatchdog)
            if (ok) { faceProgress = "Fond envoyé ✓"; face = faceLayoutPending; main.postDelayed({ send(0x39) }, 800) }
            else abortFaceTransfer(false, "Erreur de contrôle (CRC)")
            return
        }
        if (p.size < 2) return
        faceTicks = 0
        val idx = ((p[0].toInt() and 0xFF) shl 8) or (p[1].toInt() and 0xFF)
        val start = idx * facePacket
        if (start >= data.size) return
        val part = data.copyOfRange(start, minOf(start + facePacket, data.size))
        writeFile(part)
        val total = (data.size + facePacket - 1) / facePacket
        faceProgress = "Envoi… ${(idx + 1) * 100 / total} %"
    }

    /** Abandon : remet le fond d'origine (MD5 à zéro) pour ne pas laisser un cadran incohérent. */
    fun abortFaceTransfer(notifyWatch: Boolean, why: String? = null) {
        if (faceData == null) return
        faceData = null; main.removeCallbacks(faceWatchdog)
        if (notifyWatch && ready) {
            faceLayoutPending?.let { send(0x38, it.copy(md5 = FaceLayout.ZERO_MD5).toBytes()) }
            send(0x6E, ByteArray(4) { 0xFF.toByte() })
        }
        faceProgress = why?.let { "Échec : $it" }
    }

    private fun crcFile(b: ByteArray): Int {
        var c = 0xFEEA
        for (x in b) {
            var t = (((c and 0xFF) shl 8) or ((c and 0xFF00) shr 8)) xor (x.toInt() and 0xFF)
            t = t xor ((t and 0xFF) shr 4)
            t = t xor ((t and 0xFF) shl 12)
            t = t xor ((t and 0xFF) shl 5)
            c = t and 0xFFFF
        }
        return c
    }

    /** Morceau demandé par la montre (jusqu'à 10 Ko sur la R60) découpé en écritures BLE ≤ MTU sur FEE6. */
    private fun writeFile(part: ByteArray) {
        val g = gatt ?: return; val c = fileChar ?: return
        val noAck = c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE == 0
        val type = if (noAck) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        val size = chunk.coerceIn(20, 244)
        var i = 0
        while (i < part.size) {
            val piece = part.copyOfRange(i, minOf(i + size, part.size))
            enqueue {
                try {
                    waitWriteCb = !noAck
                    val ok = if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(c, piece, type) == BluetoothGatt.GATT_SUCCESS
                    else { c.writeType = type; c.value = piece; g.writeCharacteristic(c) }
                    if (!ok) { Log.d("⌚ Écriture FEE6 refusée"); waitWriteCb = false; busy = false; next() }
                    else if (noAck) main.postDelayed({ busy = false; next() }, 8)
                } catch (e: Exception) {
                    Log.d("⌚ Écriture FEE6 en erreur : $e"); waitWriteCb = false; busy = false
                    queue.clear(); abortFaceTransfer(true, "erreur Bluetooth")
                }
            }
            i += size
        }
    }

    // ---------------------------------------------------------------- notifications vers la montre (cmd 0x41)

    /** Code du firmware : chiffres du 3e champ « - » (ex. « x-y-2.0.3 » → 203) ; décide de la numérotation des types. */
    val fwCode: Int get() = firmware?.split("-")?.getOrNull(2)?.filter { it.isDigit() }?.toIntOrNull() ?: 0

    /** Notification : `type` = numéro MoYoung (voir WatchNotify.typeFor), texte « Titre:Message ». */
    fun pushMessage(type0: Int, title: String, body: String) {
        if (!ready) return
        var type = type0
        // Types propres à une appli : seulement si la montre les connaît, sinon « autre appli »
        if (type !in setOf(0, 1, 45, 0x80)) {
            val known = msgTypes
            if ((known != null && type !in known) || fwCode in 1 until 161) type = 0x80
        }
        val t = cutUtf8(clean(title), 64)
        val text = cutUtf8((if (t.isNotEmpty()) "$t:" else "") + clean(body), msgMaxBytes - 3, ellipsis = true)
        Log.d("⌚ ✉ type $type : $text")
        send(0x41, byteArrayOf(type.toByte()) + text.toByteArray(Charsets.UTF_8))
    }

    /** Appel entrant : nom ou numéro (38 octets max). */
    fun pushCall(caller: String) {
        if (!ready) return
        Log.d("⌚ 📞 appel de $caller")
        send(0x41, byteArrayOf(0) + cutUtf8(clean(caller), 38).toByteArray(Charsets.UTF_8))
    }

    /** Fin de sonnerie (décroché, raccroché ou manqué). */
    fun pushCallEnd() { if (ready) send(0x41, byteArrayOf(0xFF.toByte())) }

    /** Sans émojis ni caractères hors du plan de base (la montre ne sait pas les afficher). */
    private fun clean(s: String): String {
        val b = StringBuilder()
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i); i += Character.charCount(cp)
            if (cp > 0xFFFF || cp in 0xFE00..0xFE0F || cp == 0x200D || cp in 0x2600..0x27BF) continue
            b.append(if (cp == '\n'.code || cp == '\r'.code) ' ' else cp.toChar())
        }
        return b.toString().replace(Regex(" {2,}"), " ").trim()
    }

    private fun cutUtf8(s: String, max: Int, ellipsis: Boolean = false): String {
        if (s.toByteArray(Charsets.UTF_8).size <= max) return s
        var n = 0; val b = StringBuilder()
        for (ch in s) { val l = ch.toString().toByteArray(Charsets.UTF_8).size; if (n + l > max) break; n += l; b.append(ch) }
        return if (ellipsis) b.toString() + "…" else b.toString()
    }

    // ---------------------------------------------------------------- historique « FC à la journée » (créneaux de 5 min)
    // Requête 35 ii (ii = 0..3 pour aujourd'hui) ; réponse [ii][72 bpm] ; créneau k = 00:00 + 5k min (heure locale).
    private val dayHr = IntArray(288)
    private var historyAnswered = false
    private var historyPage = -1

    private val historyTick = object : Runnable {
        override fun run() {
            if (!ready) return
            requestDayHistory()
            main.postDelayed({ requestSleep() }, 6_000)
            main.postDelayed({ WatchMore.sendWeather() }, 9_000)
            main.postDelayed(this, 30 * 60_000L)   // toutes les 30 min
        }
    }

    fun requestDayHistory() {
        historyAnswered = false; historyPage = -1
        send(0x35, byteArrayOf(0))
        // Certaines montres ne répondent qu'à la variante « par jour » (B6 02 jour index)
        main.postDelayed({ if (!historyAnswered) send(0xB6, byteArrayOf(2, 0, 0)) }, 3_000)
    }

    private fun onDayHistory(p: ByteArray, offset: Int) {
        if (p.size <= offset) return
        historyAnswered = true
        val idx = p[offset].toInt() and 0xFF
        if (idx > 3) return
        for (i in 0 until minOf(72, p.size - offset - 1)) dayHr[idx * 72 + i] = p[offset + 1 + i].toInt() and 0xFF
        if (idx < 3) {
            // La montre envoie souvent la page suivante d'elle-même : on ne la redemande que si elle tarde
            historyPage = idx
            main.postDelayed({
                if (historyPage == idx) send(if (offset == 0) 0x35 else 0xB6, if (offset == 0) byteArrayOf((idx + 1).toByte()) else byteArrayOf(2, 0, (idx + 1).toByte()))
            }, 600)
            return
        }
        if (historyPage == 3) return          // journée déjà traitée pour cette relecture
        historyPage = 3
        // Journée complète : créneaux passés et valides → historique + Santé Connect
        val zone = java.time.ZoneId.systemDefault()
        val midnight = java.time.LocalDate.now(zone).atStartOfDay(zone).toInstant()
        val nowI = java.time.Instant.now()
        val day = java.time.LocalDate.now(zone).toString().replace("-", "")
        val samples = (0 until 288).mapNotNull { k ->
            val bpm = dayHr[k]; val t = midnight.plusSeconds(k * 300L)
            if (bpm in 40..200 && t.isBefore(nowI)) Triple(t, bpm, "r60-hr-$day-$k") else null
        }
        Log.d("⌚ FC à la journée : ${samples.size} mesures aujourd'hui" + (samples.lastOrNull()?.let { " (dernière ${it.second} bpm)" } ?: ""))
        samples.lastOrNull()?.let { last ->
            val at = last.first.toEpochMilli()
            if (at > hrAt) { hr = last.second; hrAt = at }
            samples.forEach { (t, b, _) -> val ms = t.toEpochMilli(); if (history.none { it.first == ms }) history.add(ms to b) }
            history.sortBy { it.first }
            while (history.isNotEmpty() && System.currentTimeMillis() - history.first().first > 6 * 3600_000L) history.removeAt(0)
        }
        dayHrSlots = dayHr.copyOf()
        HealthSync.writeHeartRate(ctx, samples)
    }

    // ---------------------------------------------------------------- sommeil (32 = nuit en cours / dernière ; B6 01 00 = variante « par jour »)

    fun requestSleep() {
        send(0x32)
        main.postDelayed({ send(0xB6, byteArrayOf(1, 0)) }, 1_500)
        main.postDelayed({ send(0x33, byteArrayOf(3)) }, 3_000)     // nuit précédente
    }

    private fun onSleep(n: SleepNight?, source: String) {
        if (n == null) { Log.d("⌚ Sommeil ($source) : rien"); return }
        val cur = sleep
        // Garder la version la plus complète si les deux formats répondent
        if (cur != null && (cur.date > n.date || (cur.date == n.date && cur.segs.size > n.segs.size))) { HealthSync.writeSleep(ctx, n); return }
        sleep = n
        Log.d("⌚ 😴 Sommeil ($source) : ${n.asleep} min (profond ${n.total(2)}, léger ${n.total(1)}, REM ${n.total(3)}, éveil ${n.total(0)}) ${n.start} → ${n.end}")
        HealthSync.writeSleep(ctx, n)
    }

    private fun onHr(bpm: Int, source: String) {
        if (bpm !in 30..220) return
        hr = bpm; hrAt = System.currentTimeMillis()
        history.add(hrAt to bpm)
        while (history.isNotEmpty() && hrAt - history.first().first > 6 * 3600_000L) history.removeAt(0)
        Log.d("⌚ ❤ $bpm bpm ($source)")
        journal(bpm, source)
        if (source != "direct") HealthSync.writeHeartRate(ctx, listOf(Triple(java.time.Instant.ofEpochMilli(hrAt), bpm, "bvlab-hr-$hrAt")))
    }

    /** Journal CSV : files/fc/AAAA-MM-JJ.csv (heure;bpm;source). */
    private fun journal(bpm: Int, source: String) {
        try {
            val now = Date()
            val dir = File(ctx.filesDir, "fc").apply { mkdirs() }
            File(dir, SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now) + ".csv")
                .appendText("${SimpleDateFormat("HH:mm:ss", Locale.US).format(now)};$bpm;$source\n")
        } catch (_: Exception) {}
    }

    // ---------------------------------------------------------------- commandes

    /** Trame MoYoung : FE EA | b2 | long. | cmd | contenu (longueur = contenu + 5), sans CRC. */
    private fun frame(cmd: Int, payload: ByteArray, forceV1: Boolean): ByteArray {
        val len = payload.size + 5
        val b2 = if (v1 || forceV1) 0x10 else 0x20 + (len shr 8)
        return byteArrayOf(0xFE.toByte(), 0xEA.toByte(), b2.toByte(), (len and 0xFF).toByte(), cmd.toByte()) + payload
    }

    fun send(cmd: Int, payload: ByteArray = ByteArray(0), forceV1: Boolean = false) {
        // La file GATT n'est pas protégée : tout passe par le fil principal (notifications, météo… arrivent d'autres fils)
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post { send(cmd, payload, forceV1) }; return }
        val g = gatt; val c = writeChar
        if (g == null || c == null) { Log.d("⌚ Pas connectée"); return }
        if (faceData != null && cmd != 0x6E && cmd != 0x38) { Log.d("⌚ Envoi du fond en cours : 0x%02X reporté".format(cmd)); return }
        val f = frame(cmd, payload, forceV1)
        Log.d("⌚ → ${Proto.hex(f)}")
        val size = if (v1 || forceV1) 20 else chunk
        // V1 : sans accusé (comme l'appli officielle) ; sinon avec accusé si la caractéristique le permet
        val canAck = c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0
        val canNoAck = c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
        val type = if ((v1 && canNoAck) || !canAck) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        var i = 0
        while (i < f.size) {
            val part = f.copyOfRange(i, minOf(i + size, f.size))
            enqueue {
                val noResp = type == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                waitWriteCb = !noResp
                val ok = if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(c, part, type) == BluetoothGatt.GATT_SUCCESS
                else { c.writeType = type; c.value = part; g.writeCharacteristic(c) }
                if (!ok) { Log.d("⌚ Écriture refusée"); waitWriteCb = false; busy = false; next() }
                else if (noResp) main.postDelayed({ busy = false; next() }, 40)
            }
            i += size
        }
    }

    /** Mise à l'heure : heure locale « lue comme GMT+8 », gros-boutiste, puis le fuseau (décalage UTC en s, petit-boutiste). */
    fun syncTime() {
        val now = System.currentTimeMillis()
        val offset = TimeZone.getDefault().getOffset(now)
        val t = ((now + offset) / 1000 - 8 * 3600).toInt()
        send(0x31, byteArrayOf((t shr 24).toByte(), (t shr 16).toByte(), (t shr 8).toByte(), t.toByte(), 8))
        val o = offset / 1000
        send(0xBB, byteArrayOf(7, 0, o.toByte(), (o shr 8).toByte(), (o shr 16).toByte(), (o shr 24).toByte()))
    }

    /** Fait vibrer / sonner la montre (« trouver ma montre »). */
    fun findWatch() = send(0x61)

    /** FC à la journée : 0 (arrêt), 5, 10, 20 ou 30 min (l'appli officielle n'en propose pas d'autre). */
    fun setDayInterval(minutes: Int) {
        send(0x1F, byteArrayOf((minutes / 5).toByte()))
        main.postDelayed({ send(0x2F) }, 500)
    }

    /** Mesure ponctuelle : la montre mesure et affiche le résultat ; valeurs en direct sur 2A37, résultat en 0x6D. */
    fun measureOnce() {
        if (!ready) return
        measuring = true
        send(0x6D, byteArrayOf(0))
        main.removeCallbacks(measureTimeout); main.postDelayed(measureTimeout, 60_000)
    }
    private val measureTimeout = Runnable { if (measuring) { send(0x6D, byteArrayOf(0xFF.toByte())); measuring = false } }

    /** Mode continu (sport) : FC en direct jusqu'à l'arrêt. Pas proposé par iowoFit : à tester. */
    fun toggleContinuous(on: Boolean) {
        send(0x68, byteArrayOf(if (on) 0 else 0xFF.toByte()))
        continuous = on
    }

    // ---------------------------------------------------------------- mesure forcée régulière

    private val forced = object : Runnable {
        override fun run() {
            val min = Settings.watchForceMinutes(ctx)
            if (min <= 0 || !ready) return
            measureOnce()
            main.postDelayed(this, min * 60_000L)
        }
    }

    fun startForcedMeasureIfEnabled() {
        main.removeCallbacks(forced)
        if (Settings.watchForceMinutes(ctx) > 0) main.postDelayed(forced, 3_000)
    }

    private fun stopForcedMeasure() { main.removeCallbacks(forced) }

    // ---------------------------------------------------------------- file GATT (une opération à la fois)

    private fun enqueue(op: () -> Unit) { queue.addLast(op); next() }
    private fun next() {
        if (busy) return
        val op = queue.removeFirstOrNull() ?: return
        busy = true
        try { op() } catch (e: Exception) { linkLost(e.toString()) }   // Bluetooth coupé : DeadObjectException
    }

    private fun read(g: BluetoothGatt, c: BluetoothGattCharacteristic) = enqueue { if (!g.readCharacteristic(c)) { busy = false; next() } }

    private fun notifyOn(g: BluetoothGatt, c: BluetoothGattCharacteristic) = enqueue {
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(CCCD) ?: run { busy = false; next(); return@enqueue }
        val v = if (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        val ok = if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, v) == BluetoothGatt.GATT_SUCCESS
        else { d.value = v; g.writeDescriptor(d) }
        if (!ok) { busy = false; next() }
    }
}
