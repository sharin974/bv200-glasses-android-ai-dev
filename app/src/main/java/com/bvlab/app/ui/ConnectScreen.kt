package com.bvlab.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bvlab.app.AppState
import com.bvlab.app.GlassesBle
import com.bvlab.app.GlassesService
import com.bvlab.app.R

@Composable
fun ConnectScreen(onDone: () -> Unit, onBack: (() -> Unit)?, requestPerms: () -> Unit) {
    val ctx = LocalContext.current
    var pairing by remember { mutableStateOf<String?>(null) }
    var showAll by remember { mutableStateOf(false) }
    val conn = connState()
    val scanning = AppState.bleState == "Scan…"
    LaunchedEffect(Unit) { GlassesBle.startScan() }
    LaunchedEffect(conn, pairing) { if (pairing != null && conn == Conn.READY) onDone() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        if (onBack != null) ScreenHeader("Lunettes", onBack = onBack)
        Column(Modifier.padding(horizontal = 20.dp, vertical = if (onBack == null) 32.dp else 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (onBack == null) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Image(painterResource(R.drawable.logo), null, Modifier.size(80.dp).clip(RoundedCornerShape(22.dp)))
                Text("Bienvenue dans BV${NBSP}Lab", style = MaterialTheme.typography.headlineSmall)
                Text("Gérez vos lunettes Blackview BV200 sans l’appli officielle$NNBSP: photos, vidéos, live, audio.",
                    style = MaterialTheme.typography.bodyMedium, color = Bv.Muted, textAlign = TextAlign.Center)
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("Lunettes à proximité", Modifier.weight(1f))
                if (scanning) CircularProgressIndicator(Modifier.size(18.dp), color = Bv.Teal, strokeWidth = 2.dp, trackColor = Bv.Track)
                else TextButton(onClick = { requestPerms(); GlassesBle.startScan() }) { Text("Rechercher", color = Bv.Teal) }
            }
            val glasses = AppState.devices.filter { it.looksLikeGlasses }
            val list = if (showAll) AppState.devices.toList() else glasses
            if (list.isEmpty()) BvCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconBadge(BvIcons.Search, Bv.Muted, Bv.Surface2)
                    Text(if (scanning) "Recherche en cours…" else "Aucunes lunettes trouvées.", style = MaterialTheme.typography.bodyMedium)
                }
            } else RowsCard(*list.take(12).map { d ->
                @Composable {
                    ListRow(d.name, if (d.looksLikeGlasses) BvIcons.Glasses else BvIcons.Bluetooth,
                        "Signal ${when { d.rssi > -60 -> "fort"; d.rssi > -80 -> "moyen"; else -> "faible" }} · ${d.address}",
                        onClick = { pairing = d.address; GlassesBle.connect(d.address, d.name); GlassesService.start(ctx) }) {
                        if (pairing == d.address) {
                            if (conn == Conn.READY) EndValue("Associées", color = Bv.Teal)
                            else CircularProgressIndicator(Modifier.size(20.dp), color = Bv.Teal, strokeWidth = 2.dp, trackColor = Bv.Track)
                        } else EndValue("Associer", color = Bv.Teal)
                    }
                }
            }.toTypedArray())
            Text("Vous ne les voyez pas$NNBSP? Sortez-les du boîtier et appuyez 2${NBSP}s sur le bouton du haut pour les allumer.",
                style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
            TextButton(onClick = { showAll = !showAll }) {
                Text(if (showAll) "N’afficher que les lunettes" else "Afficher tous les appareils Bluetooth", color = Bv.Teal)
            }
            Spacer(Modifier.height(8.dp))
            WarningNote("Appli non officielle, développée avec l’aide de l’IA. Utilisation à vos risques et périls.", boxed = true)
        }
    }
}
