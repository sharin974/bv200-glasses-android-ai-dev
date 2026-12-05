package com.bvlab.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.telecom.TelecomManager
import android.view.KeyEvent

/**
 * Actions demandées par la montre : « trouver mon téléphone » (0x62), musique / volume / raccrocher (0x67).
 */
object PhoneControl {
    private val main = Handler(Looper.getMainLooper())
    private var ringtone: Ringtone? = null
    private var savedAlarmVolume = -1
    const val ACTION_STOP_FIND = "com.bvlab.app.STOP_FIND"
    private const val CHANNEL = "find_phone"
    private const val NOTIF_ID = 62

    val finding get() = ringtone?.isPlaying == true

    // ---------------------------------------------------------------- trouver le téléphone

    fun startFind(c: Context) {
        if (ringtone != null) return
        try { startFindInner(c) } catch (e: Exception) { Log.d("⌚ Trouver mon téléphone : échec $e"); ringtone?.stop(); ringtone = null }
    }

    private fun startFindInner(c: Context) {
        Log.d("⌚ Trouver mon téléphone : sonnerie")
        val am = c.getSystemService(AudioManager::class.java)
        savedAlarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
        am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        val uri = RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        ringtone = RingtoneManager.getRingtone(c, uri)?.apply {
            audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
            if (Build.VERSION.SDK_INT >= 28) isLooping = true
            play()
        }
        try { vibrator(c).vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0)) } catch (e: Exception) { Log.d("⌚ Vibration impossible : $e") }
        try { notifyFinding(c) } catch (e: Exception) { Log.d("⌚ Notification impossible : $e") }
        Watch.send(0x62, byteArrayOf(1))               // la montre sait que le téléphone sonne
        main.removeCallbacksAndMessages(null)
        main.postDelayed({ stopFind(c) }, 60_000)     // au plus une minute
    }

    fun stopFind(c: Context, fromWatch: Boolean = false) {
        val r = ringtone ?: return
        Log.d("⌚ Trouver mon téléphone : arrêt")
        r.stop(); ringtone = null
        try { vibrator(c).cancel() } catch (_: Exception) {}
        if (!fromWatch) Watch.send(0x62, byteArrayOf(0xFF.toByte()))
        if (savedAlarmVolume >= 0) c.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, savedAlarmVolume, 0)
        c.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
        main.removeCallbacksAndMessages(null)
    }

    private fun vibrator(c: Context): Vibrator = if (Build.VERSION.SDK_INT >= 31)
        c.getSystemService(VibratorManager::class.java).defaultVibrator else @Suppress("DEPRECATION") c.getSystemService(Vibrator::class.java)

    private fun notifyFinding(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Trouver mon téléphone", NotificationManager.IMPORTANCE_HIGH))
        val stop = PendingIntent.getService(c, 62, Intent(c, GlassesService::class.java).setAction(ACTION_STOP_FIND),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(NOTIF_ID, Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_bvlab)
            .setContentTitle("La montre cherche le téléphone")
            .setContentText("Touchez pour arrêter la sonnerie")
            .setContentIntent(stop).setDeleteIntent(stop).setAutoCancel(true)
            .addAction(Notification.Action.Builder(null, "Arrêter", stop).build())
            .build())
    }

    // ---------------------------------------------------------------- musique, volume, appel

    /** 0x67 : 0/6/7 lecture-pause, 1 précédent, 2 suivant, 3 raccrocher / refuser, 4 volume +, 5 volume −. */
    fun onWatchControl(c: Context, op: Int) {
        val am = c.getSystemService(AudioManager::class.java)
        when (op) {
            0, 6, 7 -> mediaKey(am, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            1 -> mediaKey(am, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            2 -> mediaKey(am, KeyEvent.KEYCODE_MEDIA_NEXT)
            3 -> endCall(c)
            4 -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            5 -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
        }
        Log.d("⌚ Commande de la montre : $op")
    }

    private fun mediaKey(am: AudioManager, code: Int) {
        val t = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
    }

    fun canEndCall(c: Context) = c.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun endCall(c: Context) {
        if (!Settings.watchHangUp(c)) { Log.d("⌚ Raccrocher : désactivé dans BV Lab"); return }
        if (!canEndCall(c)) { Log.d("⌚ Raccrocher : autorisation « appels » manquante"); return }
        try { @Suppress("DEPRECATION") c.getSystemService(TelecomManager::class.java).endCall() }
        catch (e: Exception) { Log.d("⌚ Raccrocher : échec $e") }
    }
}
