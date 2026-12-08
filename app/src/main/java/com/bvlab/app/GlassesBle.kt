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
import java.util.concurrent.CopyOnWriteArrayList

/** Connexion BLE aux lunettes : scan, connexion, notifications, file d'écriture. */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
object GlassesBle {
    private lateinit var ctx: Context
    private val main = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var mtu = 23
    private val mainAsm = FrameAssembler("principal")
    private val uartAsm = FrameAssembler("uart")

    private val gattQueue = ArrayDeque<() -> Unit>()   // opérations GATT, une à la fois
    private var busy = false

    /** Appelés sur le thread principal pour chaque trame reçue. */
    val listeners = CopyOnWriteArrayList<(Frame) -> Unit>()

    val isReady get() = writeChar != null && gatt != null
    val isConnecting get() = gatt != null && writeChar == null

    /** true quand c'est l'utilisateur qui a déconnecté : pas de reconnexion automatique. */
    private var userDisconnect = false
    private var discovered = false

    fun init(c: Context) { ctx = c.applicationContext }

    private val adapter get() = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter

    // ---------- Scan ----------

    private val scanCb = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName ?: result.device.name ?: return
            val uuids = result.scanRecord?.serviceUuids.orEmpty()
            val glasses = uuids.contains(ParcelUuid(Proto.SERVICE)) || uuids.contains(ParcelUuid(Proto.UART_SERVICE)) ||
                name.contains("BV", true) || name.contains("glass", true)
            val dev = FoundDevice(name, result.device.address, result.rssi, glasses)
            ui {
                val list = AppState.devices.filter { it.address != dev.address } + dev
                val sorted = list.sortedWith(compareByDescending<FoundDevice> { it.looksLikeGlasses }.thenByDescending { it.rssi })
                AppState.devices.clear()
                AppState.devices.addAll(sorted)
            }
        }

        override fun onScanFailed(errorCode: Int) { Log.d("Scan BLE échoué : code $errorCode") }
    }

    fun startScan() {
        val scanner = adapter?.bluetoothLeScanner ?: run { Log.d("Bluetooth désactivé ?"); return }
        AppState.devices.clear()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, scanCb)
        AppState.bleState = "Scan…"
        Log.d("Scan BLE lancé (10 s)")
        main.postDelayed({ stopScan() }, 10_000)
    }

    fun stopScan() {
        try { adapter?.bluetoothLeScanner?.stopScan(scanCb) } catch (_: Exception) {}
        if (AppState.bleState == "Scan…") AppState.bleState = "Déconnecté"
    }

    // ---------- Connexion ----------

    /**
     * Connexion aux lunettes. `auto = true` : connexion « en attente » d'Android (autoConnect), qui
     * aboutit dès que les lunettes sont à portée, sans délai d'expiration et à faible consommation.
     */
    fun connect(address: String, name: String?, auto: Boolean = false) {
        if (auto && Settings.stowed(ctx)) { AppState.bleState = STOWED; return }   // rangées : on ne les réveille pas
        if (!auto) Settings.setStowed(ctx, false)
        stopScan()
        closeGatt()
        userDisconnect = false
        Settings.setLastDevice(ctx, address, name)
        if (adapter?.isEnabled != true) { AppState.bleState = BT_OFF; Log.d("Bluetooth du téléphone désactivé : connexion impossible"); return }
        val device: BluetoothDevice = adapter?.getRemoteDevice(address) ?: run { Log.d("Bluetooth désactivé ?"); return }
        AppState.deviceName = name
        AppState.deviceAddress = address
        AppState.ssid = Proto.hotspotSsid(name, address)
        // Déjà déclarées introuvables : la nouvelle attente automatique reste silencieuse (bouton Reconnecter affiché).
        val keepNotFound = auto && AppState.bleState == NOT_FOUND
        AppState.bleState = if (keepNotFound) NOT_FOUND else if (auto) WAITING else "Connexion…"
        if (!keepNotFound) { main.removeCallbacks(notFoundCheck); main.postDelayed(notFoundCheck, NOT_FOUND_DELAY_MS) }
        Log.d("Connexion${if (auto) " automatique" else ""} à $name ($address) — SSID hotspot attendu : ${AppState.ssid}")
        discovered = false
        gatt = try { device.connectGatt(ctx, auto, gattCb, BluetoothDevice.TRANSPORT_LE) } catch (e: Exception) {
            Log.d("connectGatt en erreur : $e"); AppState.bleState = "Déconnecté"; null
        }
    }

    const val BT_OFF = "Bluetooth désactivé"
    const val STOWED = "Rangées"
    const val WAITING = "En attente des lunettes…"
    /** Pas de réponse après [NOT_FOUND_DELAY_MS] : sans doute éteintes (elles s'éteignent seules une fois
     *  déconnectées). L'attente automatique continue en fond, mais l'interface repropose « Reconnecter ». */
    const val NOT_FOUND = "Introuvables"
    private const val NOT_FOUND_DELAY_MS = 30_000L

    private val notFoundCheck = Runnable {
        val s = AppState.bleState
        if (!isReady && gatt != null && (s == WAITING || s == "Connexion…")) {
            Log.d("Lunettes toujours introuvables après ${NOT_FOUND_DELAY_MS / 1000} s (éteintes ?) : attente en fond, bouton Reconnecter réaffiché")
            AppState.bleState = NOT_FOUND
        }
    }

    /**
     * Liaison morte sans rappel d'Android (Bluetooth du téléphone coupé, pile Bluetooth redémarrée…) :
     * on oublie la connexion pour que l'interface ne propose plus d'envoyer des commandes.
     */
    fun linkLost(reason: String) {
        if (gatt == null && AppState.bleState != "Prêt") return
        Log.d("Liaison BLE perdue : $reason")
        closeGatt()
        AppState.bleState = if (adapter?.isEnabled != true) BT_OFF else if (Settings.stowed(ctx)) STOWED else "Déconnecté"
        scheduleReconnect()
    }

    /** Bluetooth du téléphone rallumé : on reprend l'attente des lunettes (sauf déconnexion voulue). */
    fun onBluetoothOn() {
        if (AppState.bleState == BT_OFF) AppState.bleState = if (Settings.stowed(ctx)) STOWED else "Déconnecté"
        if (gatt == null && !userDisconnect) Settings.lastDevice(ctx)?.let { connect(it.first, it.second, auto = true) }
    }

    private fun scheduleReconnect() {
        val last = Settings.lastDevice(ctx)
        if (!userDisconnect && gatt == null && last != null && GlassesService.running && adapter?.isEnabled == true) {
            main.postDelayed({ if (gatt == null && !userDisconnect) connect(last.first, last.second, auto = true) }, 2_000)
        }
    }

    /** Déconnexion demandée par l'utilisateur (pas de reconnexion automatique). */
    fun disconnect() {
        userDisconnect = true
        closeGatt()
        AppState.bleState = if (Settings.stowed(ctx)) STOWED else "Déconnecté"
    }

    private fun closeGatt() {
        gatt?.let { try { it.disconnect(); it.close() } catch (_: Exception) {} }
        gatt = null; writeChar = null
        gattQueue.clear(); busy = false
        mainAsm.reset(); uartAsm.reset()
    }

    private val gattCb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            ui {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    Log.d("BLE connecté (status=$status), demande MTU 247")
                    AppState.bleState = "Connecté, découverte…"
                    if (!g.requestMtu(247)) { discovered = true; g.discoverServices() }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    Log.d("BLE déconnecté (status=$status)")
                    try { g.close() } catch (_: Exception) {}
                    if (g == gatt) { gatt = null; writeChar = null; gattQueue.clear(); busy = false }
                    AppState.bleState = if (adapter?.isEnabled != true) BT_OFF else if (Settings.stowed(ctx)) STOWED else "Déconnecté"
                    // Perte de connexion (hors de portée, lunettes éteintes…) : on attend leur retour.
                    scheduleReconnect()
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, newMtu: Int, status: Int) {
            // Certains téléphones appellent ce rappel deux fois : une seule découverte des services.
            ui { mtu = newMtu; Log.d("MTU = $newMtu"); if (!discovered) { discovered = true; g.discoverServices() } }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            ui {
                Log.d("Services découverts (status=$status) :")
                for (s in g.services) {
                    Log.d("  service ${s.uuid}")
                    for (c in s.characteristics) Log.d("    car. ${c.uuid} props=0x%02X".format(c.properties))
                }
                val svc = g.getService(Proto.SERVICE)
                if (svc == null) { Log.d("⚠ Service de commandes introuvable !"); AppState.bleState = "Service introuvable"; return@ui }
                writeChar = svc.getCharacteristic(Proto.WRITE)
                svc.getCharacteristic(Proto.NOTIFY)?.let { enqueueNotify(g, it) }
                g.getService(Proto.UART_SERVICE)?.getCharacteristic(Proto.UART_NOTIFY)?.let { enqueueNotify(g, it) }
                enqueue { ui { AppState.bleState = "Prêt"; Log.d("✅ Prêt — notifications actives"); busy = false; next(); onReady?.invoke() } }
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            ui { Log.d("Notifications ${d.characteristic.uuid.toString().take(8)} activées (status=$status)"); busy = false; next() }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            ui { if (status != BluetoothGatt.GATT_SUCCESS) Log.d("Écriture échouée status=$status"); busy = false; next() }
        }

        // Android 13+
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            onData(c, value)
        }

        // Android 10–12
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            onData(c, c.value ?: return)
        }
    }

    private fun onData(c: BluetoothGattCharacteristic, value: ByteArray) {
        val copy = value.copyOf()
        ui {
            val asm = if (c.uuid == Proto.UART_NOTIFY) uartAsm else mainAsm
            for (f in asm.feed(copy)) for (l in listeners) l(f)
        }
    }

    // ---------- File d'opérations GATT ----------

    private fun enqueue(op: () -> Unit) { gattQueue.addLast(op); next() }

    private fun next() {
        if (busy) return
        val op = gattQueue.removeFirstOrNull() ?: return
        busy = true
        // Bluetooth coupé : Android lève DeadObjectException au lieu d'appeler onConnectionStateChange
        try { op() } catch (e: Exception) { linkLost(e.toString()) }
    }

    private fun enqueueNotify(g: BluetoothGatt, c: BluetoothGattCharacteristic) = enqueue {
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(Proto.CCCD)
        if (d == null) { busy = false; next(); return@enqueue }
        val ok = if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothGatt.GATT_SUCCESS
        } else {
            d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            g.writeDescriptor(d)
        }
        if (!ok) { Log.d("writeDescriptor refusé"); busy = false; next() }
    }

    // ---------- Envoi ----------

    /** Appelé (thread principal) quand la connexion est prête. */
    var onReady: (() -> Unit)? = null

    fun send(cmd: Int, payload: ByteArray?) {
        val g = gatt; val c = writeChar
        if (g == null || c == null) { Log.d("⚠ Pas connecté aux lunettes"); return }
        val frame = Proto.frame(cmd, payload)
        Log.d("→ 0x%02X : %s".format(cmd, Proto.hex(frame)))
        val chunk = (mtu - 3).coerceAtLeast(20)
        val noResp = c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE == 0 &&
            c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
        val type = if (noResp) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        var i = 0
        while (i < frame.size) {
            val part = frame.copyOfRange(i, minOf(i + chunk, frame.size))
            enqueue {
                val ok = if (Build.VERSION.SDK_INT >= 33) {
                    g.writeCharacteristic(c, part, type) == BluetoothGatt.GATT_SUCCESS
                } else {
                    c.writeType = type
                    c.value = part
                    g.writeCharacteristic(c)
                }
                if (!ok) { Log.d("writeCharacteristic refusé"); busy = false; next() }
                else if (noResp) main.postDelayed({ busy = false; next() }, 15)
            }
            i += chunk
        }
    }
}
