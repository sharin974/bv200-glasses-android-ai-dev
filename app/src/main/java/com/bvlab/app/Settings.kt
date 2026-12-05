package com.bvlab.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings as AndroidSettings

/** Réglages persistants de l'appli (SharedPreferences). */
object Settings {
    private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Dernières lunettes connectées : reconnexion automatique au lancement / retour à portée. */
    fun lastDevice(c: Context): Pair<String, String?>? =
        prefs(c).getString("lastAddress", null)?.let { it to prefs(c).getString("lastName", null) }

    fun setLastDevice(c: Context, address: String?, name: String?) =
        prefs(c).edit().putString("lastAddress", address).putString("lastName", name).apply()

    /** Télécharger automatiquement les nouveaux médias (après la notification « nouveau média »). */
    fun autoSync(c: Context) = prefs(c).getBoolean("autoSync", true)
    fun setAutoSync(c: Context, v: Boolean) = prefs(c).edit().putBoolean("autoSync", v).apply()

    /** Couper le Bluetooth audio des lunettes quand elles sont en charge (rangées) : les appels restent sur le téléphone. */
    fun audioOffWhenCharging(c: Context) = prefs(c).getBoolean("audioOffCharging", false)
    fun setAudioOffWhenCharging(c: Context, v: Boolean) = prefs(c).edit().putBoolean("audioOffCharging", v).apply()

    /** Délai avant le transfert auto, pour regrouper plusieurs photos / vidéos d'affilée. */
    const val AUTO_SYNC_DELAY_MS = 20_000L

    /** L'appli est-elle exemptée de l'optimisation de batterie (= « utilisation en arrière-plan » autorisée) ? */
    fun isIgnoringBatteryOptimizations(c: Context): Boolean =
        c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)

    /** Ouvre la fenêtre système qui propose d'autoriser l'utilisation de la batterie en arrière-plan. */
    fun requestIgnoreBatteryOptimizations(c: Context) {
        val i = Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { c.startActivity(i) } catch (_: Exception) {
            c.startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
