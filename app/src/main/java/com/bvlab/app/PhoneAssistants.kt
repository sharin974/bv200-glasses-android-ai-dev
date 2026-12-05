package com.bvlab.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent

/** Applis assistant installées (Gemini, Google, Home Assistant, Claude, ChatGPT…) que le bouton du haut peut lancer. */
object PhoneAssistants {
    const val GOOGLE = "com.google.android.googlequicksearchbox"

    class App(val pkg: String, val activity: String, val action: String, val label: String) {
        val key get() = "$pkg/$activity|$action"
        fun intent() = Intent(action).setComponent(ComponentName(pkg, activity)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    // Ordre de préférence : assistant vocal, puis assistant, puis commande vocale (VOICE_COMMAND = ancien mode
    // mains libres chez Google, qui ne fait plus rien : seulement en dernier recours).
    private val actions = listOf("android.intent.action.VOICE_ASSIST", Intent.ACTION_ASSIST, Intent.ACTION_VOICE_COMMAND)

    /** Gemini (dans l'appli Google) : même barre que l'appui long sur le bouton marche. Action prévue pour Samsung. */
    const val AI_ASSIST = "com.samsung.android.intent.action.AI_ASSIST"

    fun list(c: Context): List<App> {
        val pm = c.packageManager
        val out = LinkedHashMap<String, App>()
        for (ri in pm.queryIntentActivities(Intent(AI_ASSIST), 0)) {
            val ai = ri.activityInfo ?: continue
            if (ai.exported && ai.packageName == GOOGLE) out["gemini"] = App(ai.packageName, ai.name, AI_ASSIST, "Gemini")
        }
        for (a in actions) for (ri in pm.queryIntentActivities(Intent(a), 0)) {
            val ai = ri.activityInfo ?: continue
            if (!ai.exported || ai.packageName == c.packageName || ai.packageName in out) continue
            out[ai.packageName] = App(ai.packageName, ai.name, a, ai.applicationInfo.loadLabel(pm).toString())
        }
        out[GOOGLE]?.let { out[GOOGLE] = App(it.pkg, it.activity, it.action, "Recherche vocale Google") }
        return out.values.sortedBy { if (it.action == AI_ASSIST) "" else it.label.lowercase() }
    }
}
