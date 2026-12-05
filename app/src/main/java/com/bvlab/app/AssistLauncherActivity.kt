package com.bvlab.app

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/**
 * Page invisible : affiche l'assistant par défaut du téléphone (Gemini sur Pixel), exactement comme
 * l'appui long sur le bouton marche. Activity.showAssist() ne marche que depuis l'activité au premier plan,
 * d'où cette page éphémère (lancée depuis l'arrière-plan grâce à « Afficher par-dessus les autres applis »).
 */
class AssistLauncherActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Par-dessus l'écran de verrouillage et en rallumant l'écran, comme l'appui long sur le bouton marche
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        overridePendingTransition(0, 0)
    }

    override fun onResume() {
        super.onResume()
        if (done) return
        done = true
        main.postDelayed({
            val ok = try { showAssist(Bundle().apply {
                // Comme l'appui long sur le bouton marche (AssistUtils.INVOCATION_TYPE_POWER_BUTTON_LONG_PRESS = 6) :
                // l'assistant se met à écouter directement.
                putInt("invocation_type", 6)
                putLong("invocation_time_ms", android.os.SystemClock.elapsedRealtime())
            }) } catch (e: Exception) { Log.d("Assistant par défaut : $e"); false }
            Log.d("Assistant par défaut ${if (ok) "affiché" else "refusé par Android"}")
            if (!ok) PhoneAssistants.list(this).firstOrNull { it.action == PhoneAssistants.AI_ASSIST }?.let {
                try { startActivity(it.intent()) } catch (_: Exception) {}
            }
            main.postDelayed({ finish(); overridePendingTransition(0, 0) }, 300)
        }, 150)
    }
}
