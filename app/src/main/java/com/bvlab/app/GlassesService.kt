package com.bvlab.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * Service de premier plan : garde la connexion aux lunettes quand l'appli est fermée ou l'écran
 * éteint (reconnexion auto, transfert auto). Notification permanente avec Photo / Vidéo / Synchro.
 */
class GlassesService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var lastText = ""

    private val refresh = object : Runnable {
        override fun run() { updateNotification(); main.postDelayed(this, 3_000) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Glasses.init(applicationContext)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Lunettes connectées", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Garde la connexion aux lunettes en arrière-plan"
            setShowBadge(false)
        })
        val n = build()
        // Type « micro » en plus si autorisé : la reconnaissance vocale de l'assistant marche appli fermée
        val mic = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        try {
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or (if (mic) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0))
        } catch (e: Exception) {
            Log.d("Service : type micro refusé ($e)")
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        }
        running = true
        Log.d("Service arrière-plan démarré")
        main.post(refresh)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PHOTO -> Glasses.cmd(Proto.PHOTO)
            ACTION_VIDEO -> Glasses.cmd(Proto.VIDEO_START)
            ACTION_SYNC -> Glasses.syncMedia()
            ACTION_AUDIO -> if (GlassesBle.isReady) {
                val on = AppState.classicBtOn != false
                Glasses.setClassicBt(!on); AppState.classicBtOn = !on; updateNotification()
            }
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            PhoneControl.ACTION_STOP_FIND -> PhoneControl.stopFind(this)
            null -> { lastText = ""; updateNotification() }   // appli rouverte : réafficher la notification
        }
        // Reconnexion aux dernières lunettes si besoin (ex. service relancé par le système)
        if (!GlassesBle.isReady && !GlassesBle.isConnecting) Glasses.reconnectLast()
        Watch.reconnectLast()
        return START_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacks(refresh)
        running = false
        Log.d("Service arrière-plan arrêté")
        super.onDestroy()
    }

    private fun text(): String {
        val ble = AppState.bleState
        val bat = AppState.battery?.let { " · 🔋 $it %${if (AppState.charging == true) " ⚡" else ""}" } ?: ""
        val audio = when (AppState.classicBtOn) { false -> " · audio coupé"; else -> "" }
        val sync = AppState.syncStatus.takeIf { it != "—" }?.let { "\nSynchro : $it" } ?: ""
        return "$ble$bat$audio$sync"
    }

    private fun updateNotification() {
        val t = text()
        if (t == lastText) return
        lastText = t
        AudioTileService.update(this)
        getSystemService(NotificationManager::class.java).notify(ID, build())
    }

    private fun action(a: String) = PendingIntent.getService(
        this, a.hashCode(), Intent(this, GlassesService::class.java).setAction(a),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun build(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val t = text()
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_bvlab)
            .setContentTitle("BV200 — ${AppState.deviceName ?: "lunettes"}")
            .setContentText(t.lineSequence().first())
            .setStyle(Notification.BigTextStyle().bigText(t))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "📸 Photo", action(ACTION_PHOTO)).build())
            .addAction(Notification.Action.Builder(null, "🎥 Vidéo", action(ACTION_VIDEO)).build())
            .addAction(Notification.Action.Builder(null, if (AppState.classicBtOn == false) "Rallumer l'audio" else "Couper l'audio", action(ACTION_AUDIO)).build())
            .build()
    }

    companion object {
        private const val CHANNEL = "glasses"
        private const val ID = 1
        const val ACTION_PHOTO = "com.bvlab.app.PHOTO"
        const val ACTION_VIDEO = "com.bvlab.app.VIDEO"
        const val ACTION_SYNC = "com.bvlab.app.SYNC"
        const val ACTION_AUDIO = "com.bvlab.app.AUDIO"
        const val ACTION_STOP = "com.bvlab.app.STOP"

        var running: Boolean
            get() = AppState.serviceRunning
            set(v) { AppState.serviceRunning = v }

        fun start(c: Context) {
            try { c.startForegroundService(Intent(c, GlassesService::class.java)) }
            catch (e: Exception) { Log.d("Service arrière-plan non démarré : $e") }
        }

        fun stop(c: Context) { c.stopService(Intent(c, GlassesService::class.java)) }
    }
}
