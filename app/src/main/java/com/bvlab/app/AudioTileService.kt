package com.bvlab.app

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Tuile des réglages rapides (volet de notifications) : couper / rallumer le Bluetooth audio des
 * lunettes (appels, musique) sans ouvrir l'appli. La liaison de commandes (BLE) reste active.
 */
class AudioTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        Glasses.init(applicationContext)
        refresh()
    }

    override fun onClick() {
        super.onClick()
        Glasses.init(applicationContext)
        if (!GlassesBle.isReady) {
            // Pas connecté : on relance le service (reconnexion auto), l'utilisateur retentera.
            GlassesService.start(applicationContext)
            Log.d("Tuile audio : lunettes non connectées, reconnexion lancée")
            refresh()
            return
        }
        val on = AppState.classicBtOn != false   // inconnu = considéré allumé → on coupe
        Glasses.setClassicBt(!on)
        AppState.classicBtOn = !on              // affichage immédiat, confirmé par la relecture 0x49
        refresh()
    }

    private fun refresh() {
        val t = qsTile ?: return
        val ready = GlassesBle.isReady
        t.icon = Icon.createWithResource(this, R.drawable.ic_tile_audio)
        t.label = "Audio lunettes"
        when {
            !ready -> { t.state = Tile.STATE_UNAVAILABLE; t.subtitle = "Non connectées" }
            AppState.classicBtOn == false -> { t.state = Tile.STATE_INACTIVE; t.subtitle = "Coupé" }
            else -> { t.state = Tile.STATE_ACTIVE; t.subtitle = "Appels, musique" }
        }
        t.updateTile()
    }

    companion object {
        /** À appeler quand l'état audio / connexion change, pour rafraîchir la tuile si elle est visible. */
        fun update(c: Context) {
            try { requestListeningState(c, ComponentName(c, AudioTileService::class.java)) } catch (_: Exception) {}
        }
    }
}
