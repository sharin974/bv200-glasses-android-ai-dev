package com.bvlab.app

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat

/**
 * Relais des notifications du téléphone vers la montre (cmd 0x41).
 * L'utilisateur coche les applis voulues (n'importe laquelle, pas seulement la liste de l'appli officielle) ;
 * appels entrants et manqués via la notification de l'appli Téléphone (aucune autorisation téléphonie).
 */
class WatchNotify : NotificationListenerService() {

    private val recent = LinkedHashMap<String, Long>()   // anti-doublons : texte déjà envoyé récemment
    private var ringingKey: String? = null

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    // Traité sur le fil principal, comme tout le reste de la liaison montre
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        main.post { try { handle(sbn) } catch (e: Exception) { Log.d("⌚ Notification ignorée : $e") } }
    }

    private fun handle(sbn: StatusBarNotification) {
        if (!Watch.ready || sbn.packageName == packageName) return
        val n = sbn.notification
        val x = n.extras
        val title = x.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (x.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: x.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()

        // Appels (notification de l'appli Téléphone)
        if (n.category == Notification.CATEGORY_CALL) {
            if (!Settings.notifyCalls(this)) return
            val callType = x.getInt("android.callType", 0)   // CallStyle : 1 entrant, 2 en cours, 3 filtrage
            val incoming = callType == 1 || (callType == 0 && n.fullScreenIntent != null)
            if (incoming && ringingKey != sbn.key) { ringingKey = sbn.key; Watch.pushCall(title.ifBlank { text }.ifBlank { "Appel" }) }
            else if (!incoming && ringingKey != null) { ringingKey = null; Watch.pushCallEnd() }
            return
        }
        if (n.category == "missed_call") {
            if (Settings.notifyCalls(this)) send(sbn, 45, title, text)
            return
        }

        if (sbn.packageName !in Settings.notifyApps(this)) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (sbn.isOngoing || n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0 && recent.containsKey(sbn.key)) return
        if (title.isBlank() && text.isBlank()) return
        send(sbn, typeFor(this, sbn.packageName), title.ifBlank { appLabel(sbn.packageName) }, text)
    }

    private fun send(sbn: StatusBarNotification, type: Int, title: String, text: String) {
        val id = "${sbn.packageName}|$title|$text"
        val now = System.currentTimeMillis()
        recent.entries.removeAll { now - it.value > 60_000 }
        if (recent.containsKey(id)) return
        recent[id] = now; recent[sbn.key] = now
        Watch.pushMessage(type, title, text)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        main.post { if (sbn.key == ringingKey) { ringingKey = null; Watch.pushCallEnd() } }
    }

    private fun appLabel(pkg: String) = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }

    companion object {
        /** Numéros MoYoung (firmware ≥ 161) ; 0x80 = « autre appli » pour tout le reste. */
        private val TYPES = mapOf(
            "com.tencent.mm" to 2, "com.tencent.mobileqq" to 3,
            "com.facebook.katana" to 4, "com.twitter.android" to 5, "com.instagram.android" to 6,
            "com.skype.raider" to 7, "com.whatsapp" to 8, "jp.naver.line.android" to 9, "com.kakao.talk" to 10,
            "com.facebook.orca" to 12, "com.zing.zalo" to 13, "org.telegram.messenger" to 14, "com.viber.voip" to 15,
            "com.google.android.gm" to 17, "com.google.android.calendar" to 18, "com.microsoft.office.outlook" to 20,
            "com.whatsapp.w4b" to 46, "com.zhiliaoapp.musically" to 48, "com.ss.android.ugc.trill" to 48,
            "com.Slack" to 52, "com.microsoft.teams" to 53, "com.discord" to 56, "com.instagram.barcelona" to 63,
            "com.google.android.apps.messaging" to 1, "com.samsung.android.messaging" to 1,
        )

        fun typeFor(c: Context, pkg: String): Int =
            TYPES[pkg] ?: if (pkg == Telephony.Sms.getDefaultSmsPackage(c)) 1 else 0x80

        fun hasAccess(c: Context) = NotificationManagerCompat.getEnabledListenerPackages(c).contains(c.packageName)

        fun openAccessSettings(c: Context) {
            val i = if (android.os.Build.VERSION.SDK_INT >= 30)
                Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(c, WatchNotify::class.java).flattenToString())
            else Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
