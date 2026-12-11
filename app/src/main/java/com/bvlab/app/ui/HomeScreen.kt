package com.bvlab.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bvlab.app.AppState
import com.bvlab.app.Glasses
import com.bvlab.app.GlassesBle
import com.bvlab.app.GlassesService
import com.bvlab.app.R
import com.bvlab.app.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** État de connexion lisible par l'interface (lit `bleState`, donc recomposé à chaque changement). */
enum class Conn { READY, SEARCHING, OFF }

@Composable
fun connState(): Conn {
    val s = AppState.bleState
    return when {
        GlassesBle.isReady -> Conn.READY
        s == GlassesBle.NOT_FOUND -> Conn.OFF   // attente en fond, mais on repropose « Reconnecter »
        GlassesBle.isConnecting || s.contains("…") -> Conn.SEARCHING
        else -> Conn.OFF
    }
}

@Composable
fun HomeScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val conn = connState()
    val ready = conn == Conn.READY
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // En-tête : onglets Lunettes / Montre + réglages
        DeviceHeader(watch = false, glassesOn = ready, watchOn = com.bvlab.app.Watch.ready,
            onPick = { if (it) go(Screen.Watch) }, onSettings = { go(Screen.Settings) })
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            StatusCard(conn, go)
            if (AppState.liveRunning || AppState.liveStarting) Banner(
                BvIcons.Live, if (AppState.liveRunning) "Live en cours" else "Démarrage du live…",
                "Batterie des lunettes : environ 5$NNBSP% par minute", Bv.Red, Bv.RedSoft,
            ) { go(Screen.Live) }
            if (AppState.syncing) Banner(
                BvIcons.Download,
                if (AppState.syncTotal > 0) "Transfert ${AppState.syncIndex}/${AppState.syncTotal}" else "Transfert en cours",
                AppState.syncStatus, Bv.Teal, Bv.TealSoft, progress = true,
                fraction = AppState.syncOverall,
            ) { go(Screen.Gallery) }
            CaptureRow(ready, go)
            RecentMedia(go)
            BvCard(onClick = { go(Screen.Assistant) }, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconBadge(BvIcons.Sparkle)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Assistant IA", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
                            if (com.bvlab.app.Settings.aiProvider(androidx.compose.ui.platform.LocalContext.current) == "local") Tag("Bêta")
                        }
                        Text("Bouton du haut$NNBSP: poser une question", style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
                    }
                    ChevronEnd()
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun StatusCard(conn: Conn, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val ready = conn == Conn.READY
    BvCard(padding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Lunettes", style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
                Text(AppState.deviceName ?: "BV200", style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold))
            }
            when {
                ready && AppState.recording -> StatusPill("Enregistrement", Bv.RedText, Bv.RedSoft)
                ready -> StatusPill("Connectées", Bv.Teal, Bv.TealSoft)
                AppState.bleState == GlassesBle.STOWED -> StatusPill("Rangées", Bv.Muted, Bv.Muted.copy(alpha = 0.14f))
                !AppState.btOn -> StatusPill("Bluetooth coupé", Bv.Muted, Bv.Muted.copy(alpha = 0.14f))
                conn == Conn.SEARCHING -> StatusPill("Recherche…", Bv.Muted, Bv.Muted.copy(alpha = 0.14f))
                AppState.bleState == GlassesBle.NOT_FOUND -> StatusPill("Introuvables", Bv.Muted, Bv.Muted.copy(alpha = 0.14f))
                else -> StatusPill("Déconnectées", Bv.Muted, Bv.Muted.copy(alpha = 0.14f))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val bat = AppState.battery
            Tile("Batterie", if (ready && bat != null) "$bat$NNBSP%" else "–", Modifier.weight(1f), icon = if (AppState.charging == true && ready) BvIcons.Bolt else null) {
                Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Bv.Track)) {
                    if (ready && bat != null) Box(Modifier.fillMaxWidth(bat / 100f).height(4.dp).background(if (bat < 20) Bv.Amber else Bv.Teal))
                }
                if (ready) TempLine()
            }
            val audioOn = AppState.classicBtOn != false
            Tile(
                "Audio", if (!ready) "–" else if (audioOn) "Actif" else "Coupé", Modifier.weight(1f),
                onClick = if (ready) ({ Glasses.setClassicBt(!audioOn); AppState.classicBtOn = !audioOn }) else null,
                valueColor = if (ready && !audioOn) Bv.Muted else Bv.Text,
            ) { Text(if (!ready) "Appels, musique" else if (audioOn) "Couper ›" else "Rallumer ›", style = MaterialTheme.typography.labelMedium, color = if (ready) Bv.Teal else Bv.Muted, maxLines = 1) }
            val pending = AppState.pendingPhotos + AppState.pendingVideos + AppState.pendingAudios
            Tile("À transférer", if (ready) "$pending" else "–", Modifier.weight(1f), onClick = { go(Screen.Gallery) }) {
                Text(if (Settings.autoSync(ctx)) "Auto activé" else "Manuel", style = MaterialTheme.typography.labelSmall, color = Bv.Muted, maxLines = 1)
            }
        }
        if (ready) SecondaryButton("Ranger les lunettes", { Glasses.stow() }, Modifier.fillMaxWidth(), icon = BvIcons.Power)
        if (conn == Conn.OFF && !AppState.btOn) {
            Text("Le Bluetooth du téléphone est désactivé.", style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
            PrimaryButton("Activer le Bluetooth", {
                try { ctx.startActivity(android.content.Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
                catch (_: Exception) { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) }
            }, Modifier.fillMaxWidth(), icon = BvIcons.Refresh)
        } else if (conn == Conn.OFF) {
            Text(
                if (AppState.bleState == GlassesBle.STOWED) "Lunettes rangées$NNBSP: Wi-Fi et audio coupés, l’appli ne s’y reconnecte plus d’elle-même."
                else if (AppState.bleState == GlassesBle.NOT_FOUND) "Lunettes introuvables$NNBSP: elles s’éteignent seules une fois déconnectées. Rallumez-les (appui long 2${NBSP}s sur le bouton du haut)$NNBSP; l’appli s’y reconnectera dès qu’elles seront allumées."
                else "Allumez les lunettes$NNBSP: appui long 2${NBSP}s sur le bouton du haut.",
                style = MaterialTheme.typography.bodySmall, color = Bv.Muted,
            )
            PrimaryButton("Reconnecter", { Glasses.reconnectLast(user = true); GlassesService.start(ctx) }, Modifier.fillMaxWidth(), icon = BvIcons.Refresh)
        }
    }
}

/**
 * Température des lunettes sous la batterie, seulement quand elle arrive (vidéo / audio / Wi-Fi / live, notif 0x73 0B).
 * Valeur supposée en °C : orange à partir de 70, rouge à partir de 85 (mêmes seuils que l'écran Live).
 */
@Composable
private fun TempLine() {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(2_000); now = System.currentTimeMillis() } }
    val t = AppState.recentTemp(now) ?: return
    val color = when { t >= 85 -> Bv.RedText; t >= 70 -> Bv.Amber; else -> Bv.Muted }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Icon(BvIcons.Thermo, "Température des lunettes", tint = color, modifier = Modifier.size(14.dp))
        Text("$t°" + (AppState.tempRise(t)?.let { " (+$it)" } ?: ""), style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
    }
}

@Composable
private fun Tile(
    label: String, value: String, modifier: Modifier, icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: (() -> Unit)? = null, valueColor: Color = Bv.Text, footer: @Composable () -> Unit,
) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(Bv.Bg)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Bv.Muted, maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), color = valueColor)
            if (icon != null) Icon(icon, "En charge", tint = Bv.Teal, modifier = Modifier.size(16.dp))
        }
        footer()
    }
}

@Composable
private fun Banner(
    icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, fg: Color, bg: Color,
    progress: Boolean = false, fraction: Float? = null, onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(bg).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Avancement connu : cercle déterminé ; sinon cercle qui tourne
        if (progress && fraction != null) CircularProgressIndicator(
            progress = { fraction }, modifier = Modifier.size(22.dp), color = fg, strokeWidth = 2.5.dp, trackColor = Bv.Track,
        )
        else if (progress) CircularProgressIndicator(Modifier.size(22.dp), color = fg, strokeWidth = 2.5.dp, trackColor = Bv.Track)
        else Icon(icon, null, tint = fg, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = Bv.Text)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Bv.Muted, maxLines = 1)
            if (fraction != null) {
                Spacer(Modifier.height(6.dp))
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { fraction }, modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = fg, trackColor = Bv.Track, drawStopIndicator = {},
                )
            }
        }
        ChevronEnd()
    }
}

@Composable
private fun CaptureRow(ready: Boolean, go: (Screen) -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(AppState.recording) { while (AppState.recording) { now = System.currentTimeMillis(); delay(500) } }
    val rec = AppState.recording
    val max = AppState.videoMaxSec
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            LabeledAction("Photo") { RoundAction(BvIcons.Camera, "Prendre une photo", { Glasses.takePhoto() }, enabled = ready) }
            LabeledAction(if (rec) "Arrêter" else "Vidéo") {
                // Gros bouton REC : rond rouge → carré pendant l'enregistrement
                Surface(
                    onClick = { Glasses.startVideo() }, enabled = ready, shape = CircleShape, color = Color.Transparent,
                    border = BorderStroke(4.dp, if (ready) Bv.Text else Bv.Off),
                    modifier = Modifier.size(92.dp).semantics { contentDescription = if (rec) "Arrêter la vidéo" else "Démarrer une vidéo" },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Box(Modifier.size(if (rec) 32.dp else 70.dp).clip(if (rec) RoundedCornerShape(8.dp) else CircleShape)
                            .background(if (ready) Bv.Red else Bv.Red.copy(alpha = 0.35f)))
                    }
                }
            }
            LabeledAction("Live") { RoundAction(BvIcons.Live, "Ouvrir le live", { go(Screen.Live) }) }
        }
        val hint = when {
            rec -> "REC ${formatDuration(now - AppState.recStart)}${max?.let { " · max ${minutes(it)}" } ?: ""}"
            ready -> "1600×1200 · 30${NBSP}i/s${max?.let { " · max ${minutes(it)}" } ?: ""}"
            else -> "Connectez les lunettes pour filmer"
        }
        Text(hint, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = if (rec) Bv.RedText else Bv.Muted, textAlign = TextAlign.Center)
    }
}

fun minutes(s: Int) = if (s < 60) "$s${NBSP}s" else "${s / 60}${NBSP}min"

@Composable
private fun LabeledAction(label: String, content: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        content()
        Text(label, style = MaterialTheme.typography.labelMedium, color = Bv.Muted)
    }
}

@Composable
private fun RecentMedia(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val items by produceState(emptyList<MediaEntry>(), AppState.mediaVersion) {
        value = withContext(Dispatchers.IO) { MediaLibrary.load(ctx).take(3) }
    }
    BvCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(BvIcons.Gallery, null, tint = Bv.Teal, modifier = Modifier.size(18.dp))
            Text("Derniers médias", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 8.dp).weight(1f))
            TextButton(onClick = { go(Screen.Gallery) }) { Text("Tout voir", color = Bv.Teal) }
        }
        if (items.isEmpty()) {
            Text("Aucun média pour l’instant. Les photos et vidéos des lunettes arriveront ici automatiquement.",
                style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (e in items) MediaThumb(e, Modifier.weight(1f).aspectRatio(4f / 3f))
                repeat(3 - items.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        val last = AppState.lastSyncAt
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(BvIcons.Clock, null, tint = Bv.Muted, modifier = Modifier.size(14.dp))
            Text(
                if (last == 0L) "Transfert automatique vers la Galerie du téléphone" else "Dernier transfert ${ago(last)}",
                style = MaterialTheme.typography.bodySmall, color = Bv.Muted,
            )
        }
    }
}

fun ago(t: Long): String {
    val m = (System.currentTimeMillis() - t) / 60_000
    return when { m < 1 -> "à l’instant"; m < 60 -> "il y a $m${NBSP}min"; else -> "il y a ${m / 60}${NBSP}h" }
}
