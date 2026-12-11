package com.bvlab.app

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Tuile des réglages rapides : « FC à la journée » de la montre, arrêt ↔ 5 min.
 * Sert à couper la mesure quand la montre n'est pas au poignet (la R60 mesure quand même et sort des valeurs fantômes).
 */
class WatchHrTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        Watch.init(applicationContext)
        refresh()
    }

    override fun onClick() {
        super.onClick()
        Watch.init(applicationContext)
        if (!Watch.ready) {
            // Pas connectée : on relance le service (reconnexion auto), l'utilisateur retentera.
            GlassesService.start(applicationContext)
            Log.d("Tuile FC : montre non connectée, reconnexion lancée")
            refresh()
            return
        }
        val on = (Watch.dayInterval ?: 0) > 0
        Watch.setDayInterval(if (on) 0 else 5)
        Watch.dayInterval = if (on) 0 else 5   // affichage immédiat, confirmé par la relecture 0x2F
        Log.d("Tuile FC : FC à la journée " + if (on) "arrêtée" else "toutes les 5 min")
        refresh()
    }

    private fun refresh() {
        val t = qsTile ?: return
        t.icon = Icon.createWithResource(this, R.drawable.ic_tile_heart)
        t.label = "FC montre"
        val min = Watch.dayInterval
        when {
            !Watch.ready -> { t.state = Tile.STATE_UNAVAILABLE; t.subtitle = "Non connectée" }
            min == null -> { t.state = Tile.STATE_INACTIVE; t.subtitle = "…" }
            min > 0 -> { t.state = Tile.STATE_ACTIVE; t.subtitle = "Toutes les $min min" }
            else -> { t.state = Tile.STATE_INACTIVE; t.subtitle = "Arrêt" }
        }
        t.updateTile()
    }

    companion object {
        /** À appeler quand l'état de la montre ou le réglage change, pour rafraîchir la tuile si elle est visible. */
        fun update(c: Context) {
            try { requestListeningState(c, ComponentName(c, WatchHrTileService::class.java)) } catch (_: Exception) {}
        }
    }
}
