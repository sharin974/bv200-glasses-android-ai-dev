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

    /** Lunettes « rangées » : pas de reconnexion automatique tant qu'on n'appuie pas sur Reconnecter. */
    fun stowed(c: Context) = prefs(c).getBoolean("stowed", false)
    fun setStowed(c: Context, v: Boolean) = prefs(c).edit().putBoolean("stowed", v).apply()

    /** Montre (R60, kit MoYoung) associée : adresse, nom. */
    fun watch(c: Context): Pair<String, String?>? =
        prefs(c).getString("watchAddress", null)?.let { it to prefs(c).getString("watchName", null) }
    fun setWatch(c: Context, address: String?, name: String?) =
        prefs(c).edit().putString("watchAddress", address).putString("watchName", name).apply()
    /** Mesure FC forcée toutes les N minutes (0 = jamais) : la montre affiche une valeur à jour. */
    fun watchForceMinutes(c: Context) = prefs(c).getInt("watchForce", 0)
    fun setWatchForceMinutes(c: Context, v: Int) = prefs(c).edit().putInt("watchForce", v).apply()

    /** Envoyer la FC de la montre à Santé Connect (Google Fit…). */
    /** Applis dont les notifications sont relayées à la montre (noms de paquets). */
    fun notifyApps(c: Context): Set<String> = prefs(c).getStringSet("notifyApps", emptySet())!!.toSet()
    fun setNotifyApps(c: Context, v: Set<String>) = prefs(c).edit().putStringSet("notifyApps", v).apply()
    fun notifyCalls(c: Context) = prefs(c).getBoolean("notifyCalls", true)
    fun setNotifyCalls(c: Context, v: Boolean) = prefs(c).edit().putBoolean("notifyCalls", v).apply()

    fun watchHangUp(c: Context) = prefs(c).getBoolean("watchHangUp", true)
    fun setWatchHangUp(c: Context, v: Boolean) = prefs(c).edit().putBoolean("watchHangUp", v).apply()

    fun watchWeather(c: Context) = prefs(c).getBoolean("watchWeather", false)
    fun setWatchWeather(c: Context, v: Boolean) = prefs(c).edit().putBoolean("watchWeather", v).apply()

    fun healthSync(c: Context) = prefs(c).getBoolean("healthSync", false)
    fun setHealthSync(c: Context, v: Boolean) = prefs(c).edit().putBoolean("healthSync", v).apply()

    /** Télécharger automatiquement les nouveaux médias (après la notification « nouveau média »). */
    fun autoSync(c: Context) = prefs(c).getBoolean("autoSync", true)
    fun setAutoSync(c: Context, v: Boolean) = prefs(c).edit().putBoolean("autoSync", v).apply()

    /** Couper le Bluetooth audio des lunettes quand elles sont en charge (rangées) : les appels restent sur le téléphone. */
    fun audioOffWhenCharging(c: Context) = prefs(c).getBoolean("audioOffCharging", false)
    fun setAudioOffWhenCharging(c: Context, v: Boolean) = prefs(c).edit().putBoolean("audioOffCharging", v).apply()

    /** Assistant IA : fournisseur choisi, clés API, serveur local (Ollama). */
    fun aiProvider(c: Context) = prefs(c).getString("aiProvider", "local")!!
    fun setAiProvider(c: Context, v: String) = prefs(c).edit().putString("aiProvider", v).apply()
    fun apiKey(c: Context, provider: String) = prefs(c).getString("key_$provider", "")!!
    fun setApiKey(c: Context, provider: String, v: String) = prefs(c).edit().putString("key_$provider", v.trim()).apply()
    fun localUrl(c: Context) = prefs(c).getString("localUrl", "http://192.168.1.20:11434")!!
    fun setLocalUrl(c: Context, v: String) = prefs(c).edit().putString("localUrl", v.trim().trimEnd('/')).apply()
    fun localModel(c: Context) = prefs(c).getString("localModel", "")!!
    fun setLocalModel(c: Context, v: String) = prefs(c).edit().putString("localModel", v.trim()).apply()
    fun localToken(c: Context) = prefs(c).getString("localToken", "")!!
    fun setLocalToken(c: Context, v: String) = prefs(c).edit().putString("localToken", v.trim()).apply()

    fun model(c: Context, provider: String) =
        if (provider == "local") localModel(c) else prefs(c).getString("model_$provider", null)?.takeIf { it.isNotBlank() } ?: AiClients.defaultModels[provider].orEmpty()
    fun setModel(c: Context, provider: String, v: String) =
        if (provider == "local") setLocalModel(c, v) else prefs(c).edit().putString("model_$provider", v.trim()).apply()
    /** Question envoyée avec une photo IA prise seule (double appui bas). */
    fun photoPrompt(c: Context) = prefs(c).getString("photoPrompt", null)?.takeIf { it.isNotBlank() } ?: "Dis-moi ce que tu vois."
    fun setPhotoPrompt(c: Context, v: String) = prefs(c).edit().putString("photoPrompt", v.trim()).apply()
    /** Lire la réponse à voix haute (dans les lunettes si elles sont connectées en Bluetooth audio). */
    fun speakAnswer(c: Context) = prefs(c).getBoolean("speakAnswer", true)
    fun setSpeakAnswer(c: Context, v: Boolean) = prefs(c).edit().putBoolean("speakAnswer", v).apply()

    /** Appli assistant du téléphone lancée par le bouton du haut (composant « paquet/activité|action »), vide = Google. */
    fun phoneAssistant(c: Context) = prefs(c).getString("phoneAssistant", "")!!
    fun setPhoneAssistant(c: Context, v: String) = prefs(c).edit().putString("phoneAssistant", v).apply()

    /** « Afficher par-dessus les autres applis » : permet de lancer l'assistant appli fermée / en arrière-plan. */
    fun canDrawOverlays(c: Context) = AndroidSettings.canDrawOverlays(c)
    fun requestOverlay(c: Context) {
        val i = Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { c.startActivity(i) } catch (_: Exception) {}
    }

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
