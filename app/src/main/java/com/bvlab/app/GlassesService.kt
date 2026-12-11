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
    private var lastWatchText: String? = null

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
        nm.createNotificationChannel(NotificationChannel(WATCH_CHANNEL, "Montre", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Fréquence cardiaque, pas et batterie de la montre"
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
            ACTION_STOW -> { Glasses.stow(); main.postDelayed({ updateNotification() }, 2_000) }
            ACTION_RECONNECT -> Glasses.reconnectLast(user = true)
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_WATCH_HR -> if (Watch.ready) Watch.measureOnce()
            ACTION_WATCH_FIND -> if (Watch.ready) Watch.findWatch()
            PhoneControl.ACTION_STOP_FIND -> PhoneControl.stopFind(this)
            null -> { lastText = ""; lastWatchText = null; updateNotification() }   // appli rouverte : réafficher la notification
        }
        // Reconnexion aux dernières lunettes si besoin (ex. service relancé par le système ; pas si rangées)
        if (intent?.action != ACTION_STOW && !GlassesBle.isReady && !GlassesBle.isConnecting) Glasses.reconnectLast()
        Watch.reconnectLast()
        return START_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacks(refresh)
        getSystemService(NotificationManager::class.java).cancel(WATCH_ID)
        running = false
        Log.d("Service arrière-plan arrêté")
        super.onDestroy()
    }

    private fun text(): String {
        val ble = AppState.bleState
        // Rangées / déconnectées : juste l'état (la batterie serait la dernière valeur reçue, figée)
        if (!GlassesBle.isReady) return ble
        val bat =AppState.battery?.let { " · 🔋 $it %${if (AppState.charging == true) " ⚡" else ""}" } ?: ""
        val temp = AppState.recentTemp()?.let { t -> " · 🌡 $t °C" + (AppState.tempRise(t)?.let { " (+$it)" } ?: "") } ?: ""
        val audio = when (AppState.classicBtOn) { false -> " · audio coupé"; else -> "" }
        val sync = AppState.syncStatus.takeIf { it != "—" }?.let { "\nSynchro : $it" } ?: ""
        return "$ble$bat$temp$audio$sync"
    }

    private fun updateNotification() {
        updateWatchNotification()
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
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_bvlab)
            .setContentTitle("BV200 — ${AppState.deviceName ?: "lunettes"}")
            .setContentText(t.lineSequence().first())
            .setStyle(Notification.BigTextStyle().bigText(t))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        // Barre de progression du transfert (mise à jour au rythme de la notification, ~3 s)
        if (AppState.syncing) {
            val f = AppState.syncOverall
            b.setProgress(100, ((f ?: 0f) * 100).toInt(), f == null)
        }
        // 3 boutons au plus (limite d'Android). Photo : le bouton des lunettes suffit.
        if (GlassesBle.isReady) {
            b.addAction(Notification.Action.Builder(null, "🎥 Vidéo", action(ACTION_VIDEO)).build())
            b.addAction(Notification.Action.Builder(null, if (AppState.classicBtOn == false) "Rallumer l'audio" else "Couper l'audio", action(ACTION_AUDIO)).build())
            b.addAction(Notification.Action.Builder(null, "💤 Ranger", action(ACTION_STOW)).build())
        } else if (AppState.btOn) {
            b.addAction(Notification.Action.Builder(null, "Reconnecter", action(ACTION_RECONNECT)).build())
        }
        return b.build()
    }

    // ---------------------------------------------------------------- notification de la montre

    private fun watchText(): Pair<String, String>? {
        if (Watch.name == null || Settings.watch(this) == null) return null
        val title = buildString {
            append(Watch.name ?: "Montre")
            if (!Watch.ready) append(" — ${Watch.state.lowercase()}")   // l'état n'apparaît que si la montre n'est pas connectée
            Watch.battery?.let { append(" · 🔋 $it %") }
        }
        val hr = Watch.hr?.let { "❤ $it bpm" } ?: "❤ —"
        val goal = WatchMore.goal
        val steps = Watch.steps?.let { s -> "👣 ${fmt(s)}${goal?.let { " / ${fmt(it)}" } ?: ""} pas" } ?: "👣 —"
        return title to "$hr · $steps"
    }

    private fun fmt(n: Int) = String.format(java.util.Locale.FRANCE, "%,d", n).replace(' ', ' ').replace(' ', ' ')

    private fun updateWatchNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        val t = watchText()
        val key = t?.let { "${it.first}|${it.second}" } ?: ""
        if (key == lastWatchText) return
        lastWatchText = key
        WatchHrTileService.update(this)   // connexion / déconnexion de la montre
        if (t == null) { nm.cancel(WATCH_ID); return }
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_WATCH, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = Notification.Builder(this, WATCH_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_bvlab)
            .setContentTitle(t.first)
            .setContentText(t.second)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        val steps = Watch.steps; val goal = WatchMore.goal
        if (steps != null && goal != null && goal > 0) b.setProgress(goal, steps.coerceAtMost(goal), false)
        if (Watch.ready) {
            b.addAction(Notification.Action.Builder(null, "❤ Mesurer", action(ACTION_WATCH_HR)).build())
            b.addAction(Notification.Action.Builder(null, "Faire vibrer", action(ACTION_WATCH_FIND)).build())
        }
        nm.notify(WATCH_ID, b.build())
    }

    companion object {
        private const val CHANNEL = "glasses"
        private const val ID = 1
        private const val WATCH_CHANNEL = "watch"
        private const val WATCH_ID = 2
        const val ACTION_WATCH_HR = "com.bvlab.app.WATCH_HR"
        const val ACTION_WATCH_FIND = "com.bvlab.app.WATCH_FIND"
        const val ACTION_PHOTO = "com.bvlab.app.PHOTO"
        const val ACTION_VIDEO = "com.bvlab.app.VIDEO"
        const val ACTION_SYNC = "com.bvlab.app.SYNC"
        const val ACTION_AUDIO = "com.bvlab.app.AUDIO"
        const val ACTION_STOP = "com.bvlab.app.STOP"
        const val ACTION_STOW = "com.bvlab.app.STOW"
        const val ACTION_RECONNECT = "com.bvlab.app.RECONNECT"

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
