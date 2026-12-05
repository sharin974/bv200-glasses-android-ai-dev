package com.bvlab.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.PlayerView
import com.bvlab.app.AppState
import com.bvlab.app.Glasses
import com.bvlab.app.GlassesWifi
import com.bvlab.app.Log

@Composable
fun LiveScreen(go: (Screen) -> Unit) {
    val ready = connState() == Conn.READY
    val live = AppState.liveRunning
    val starting = AppState.liveStarting
    // Écran toujours allumé pendant le live
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(live) { view.keepScreenOn = live; onDispose { view.keepScreenOn = false } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Live", badge = {
            when {
                live -> StatusPill("En direct", Bv.RedText, Bv.RedSoft)
                starting -> StatusPill("Démarrage…", Bv.Muted, Bv.Muted.copy(alpha = 0.14f))
            }
        }, actions = {
            LiveTemperature()
            AppState.battery?.takeIf { ready }?.let {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(end = 12.dp)) {
                    Icon(BvIcons.Battery, "Batterie", tint = if (it < 20) Bv.Amber else Bv.Text, modifier = Modifier.size(20.dp))
                    Text("$it$NNBSP%", style = MaterialTheme.typography.labelLarge, color = if (it < 20) Bv.Amber else Bv.Text)
                }
            }
        })
        // Image 4:3 (capteur des lunettes), bord à bord
        Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).background(Bv.Night), contentAlignment = Alignment.Center) {
            when {
                live -> key(AppState.playerKey) { LivePlayer(AppState.liveUrl) }
                starting -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = Bv.Teal, trackColor = Bv.Track)
                    Text("Démarrage du Wi-Fi des lunettes…", style = MaterialTheme.typography.bodyMedium)
                    Text("environ 20${NBSP}s", style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
                }
                else -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(BvIcons.Live, null, tint = Bv.Off, modifier = Modifier.size(44.dp))
                    Text("Caméra des lunettes · 1600×1200", style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
                }
            }
        }
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (!live && !starting) {
                WarningNote("Le live allume le Wi-Fi des lunettes et consomme environ 5$NNBSP% de batterie par minute.")
                PrimaryButton("Démarrer le live", { Glasses.startLive() }, Modifier.fillMaxWidth(), icon = BvIcons.Play,
                    enabled = ready && !AppState.syncing)
                if (!ready) Text("Connectez d’abord les lunettes.", style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
                else if (AppState.syncing) Text("Transfert en cours$NNBSP: le live sera possible juste après.", style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    ActionWithLabel(BvIcons.Camera, "Photo") { Glasses.takePhoto() }
                    ActionWithLabel(BvIcons.Refresh, "Relancer l’image") { AppState.playerKey++ }
                    ActionWithLabel(BvIcons.Close, "Quitter le live") { Glasses.stopLive() }
                }
            }
            ObsCard()
        }
    }
}

/**
 * Température envoyée par les lunettes toutes les ~3 s pendant le Wi-Fi / live (notif 0x73 0B).
 * Valeur brute supposée en °C (unité non confirmée) : orange à partir de 70, rouge à partir de 85.
 */
@Composable
private fun LiveTemperature() {
    var now by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(2_000); now = System.currentTimeMillis() } }
    val t = AppState.glassTemp?.takeIf { now - AppState.glassTempAt < 15_000 } ?: return
    val color = when { t >= 85 -> Bv.RedText; t >= 70 -> Bv.Amber; else -> Bv.Text }
    val rise = AppState.glassTempStart?.let { t - it }?.takeIf { it > 0 }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(end = 10.dp)) {
        Icon(BvIcons.Thermo, "Température des lunettes", tint = color, modifier = Modifier.size(20.dp))
        Text("$t°" + (rise?.let { " (+$it)" } ?: ""), style = MaterialTheme.typography.labelLarge, color = color)
    }
}

@Composable
private fun ActionWithLabel(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(horizontal = 4.dp)) {
        RoundAction(icon, label, onClick, size = 60.dp)
        Text(label, style = MaterialTheme.typography.labelMedium, color = Bv.Muted)
    }
}

@Composable
private fun ObsCard() {
    val ctx = LocalContext.current
    val lan = remember(AppState.liveRunning) { GlassesWifi.phoneLanIp() }
    val url = "rtsp://${lan ?: "<ip-du-téléphone>"}:8554/ch0"
    BvCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(BvIcons.Link)
            Column(Modifier.weight(1f)) {
                Text("Diffuser vers OBS / VLC", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
                Text("Pendant le live, depuis le même réseau Wi-Fi", style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
            }
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Bv.Bg).padding(start = 12.dp).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(url, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconButton(onClick = {
                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("RTSP", url))
                Toast.makeText(ctx, "Adresse copiée", Toast.LENGTH_SHORT).show()
            }) { Icon(BvIcons.Copy, "Copier l’adresse", tint = Bv.Text) }
        }
        Text("Par câble USB$NNBSP: adb forward tcp:8554 tcp:8554 puis rtsp://127.0.0.1:8554/ch0. Dans OBS, option FFmpeg « rtsp_transport=tcp ».",
            style = MaterialTheme.typography.labelMedium, color = Bv.Muted)
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun LivePlayer(url: String) {
    val ctx = LocalContext.current
    val player = remember {
        val loadControl = DefaultLoadControl.Builder().setBufferDurationsMs(500, 2_000, 250, 250).build()
        ExoPlayer.Builder(ctx).setLoadControl(loadControl).build().apply {
            setMediaSource(RtspMediaSource.Factory().setForceUseRtpTcp(true).createMediaSource(MediaItem.fromUri(url)))
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) { Log.d("Lecteur : ${error.errorCodeName} ${error.message}") }
                override fun onPlaybackStateChanged(state: Int) {
                    Log.d("Lecteur état : " + when (state) { Player.STATE_BUFFERING -> "chargement"; Player.STATE_READY -> "▶ lecture"; Player.STATE_ENDED -> "fin"; else -> "inactif" })
                }
            })
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }
    AndroidView(
        factory = { PlayerView(it).apply { this.player = player; useController = false } },
        modifier = Modifier.fillMaxSize(),
    )
}
