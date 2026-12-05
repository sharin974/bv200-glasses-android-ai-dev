package com.bvlab.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.PlayerView

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Glasses.init(applicationContext)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { App() }
            }
        }
    }
}

private fun requiredPermissions(): Array<String> = buildList {
    if (Build.VERSION.SDK_INT >= 31) { add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.BLUETOOTH_CONNECT) }
    if (Build.VERSION.SDK_INT >= 33) { add(Manifest.permission.NEARBY_WIFI_DEVICES); add(Manifest.permission.POST_NOTIFICATIONS) }
    if (Build.VERSION.SDK_INT <= 32) add(Manifest.permission.ACCESS_FINE_LOCATION)
}.toTypedArray()

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun App() {
    val ctx = LocalContext.current
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        Log.d("Autorisations : " + res.entries.joinToString { "${it.key.substringAfterLast('.')}=${if (it.value) "OK" else "REFUSÉ"}" })
        // Lunettes déjà connues : on relance le service, qui se reconnecte tout seul.
        val btOk = Build.VERSION.SDK_INT < 31 || res[Manifest.permission.BLUETOOTH_CONNECT] != false
        if (btOk && Settings.lastDevice(ctx) != null) GlassesService.start(ctx)
    }
    LaunchedEffect(Unit) { permLauncher.launch(requiredPermissions()) }
    // Rafraîchi quand on revient sur l'appli (l'utilisateur a pu changer le réglage batterie)
    var batteryOk by remember { mutableStateOf(Settings.isIgnoringBatteryOptimizations(ctx)) }
    var autoSync by remember { mutableStateOf(Settings.autoSync(ctx)) }
    var audioOffCharging by remember { mutableStateOf(Settings.audioOffWhenCharging(ctx)) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) batteryOk = Settings.isIgnoringBatteryOptimizations(ctx)
        }
        lifecycle.addObserver(obs); onDispose { lifecycle.removeObserver(obs) }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("BV Lab — test lunettes", style = MaterialTheme.typography.headlineSmall)

        Section("État") {
            Info("Bluetooth", AppState.bleState)
            Info("Lunettes", AppState.deviceName?.let { "$it (${AppState.deviceAddress})" } ?: "—")
            Info("Wi-Fi", AppState.wifiState)
            Info("IP lunettes", AppState.glassIp ?: "—")
            Info("Batterie", "${AppState.battery?.let { "$it %" } ?: "?"} · en charge : ${when (AppState.charging) { true -> "oui"; false -> "non"; null -> "?" }}")
            Info("Médias (dernier évt)", AppState.lastMedia)
        }

        Section("1 · Connexion Bluetooth") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { permLauncher.launch(requiredPermissions()); GlassesBle.startScan() }) { Text("Scanner") }
                OutlinedButton(onClick = { GlassesBle.disconnect() }) { Text("Déconnecter") }
            }
            for (d in AppState.devices.take(12)) {
                OutlinedButton(onClick = { GlassesBle.connect(d.address, d.name); GlassesService.start(ctx) }, modifier = Modifier.fillMaxWidth()) {
                    Text("${if (d.looksLikeGlasses) "👓 " else ""}${d.name}  ·  ${d.address}  ·  ${d.rssi} dBm", fontSize = 12.sp)
                }
            }
        }

        Section("Arrière-plan") {
            Info("Service", if (GlassesService.running) "actif (notification)" else "arrêté")
            Info("Batterie en arrière-plan", if (batteryOk) "autorisée ✅" else "restreinte ⚠ (Android peut couper l'appli)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!batteryOk) Button(onClick = { Settings.requestIgnoreBatteryOptimizations(ctx) }) { Text("Autoriser l'arrière-plan") }
                OutlinedButton(onClick = { GlassesBle.disconnect(); GlassesService.stop(ctx) }) { Text("Arrêter le service") }
            }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                androidx.compose.material3.Switch(checked = autoSync, onCheckedChange = { autoSync = it; Settings.setAutoSync(ctx, it) })
                Text("  Transfert auto des nouveaux médias vers la Galerie", fontSize = 13.sp)
            }
        }

        Section("Audio & port") {
            Info("Bluetooth audio (appels, musique)", when (AppState.classicBtOn) {
                true -> "allumé${if (AppState.classicBtConnected == true) " · connecté" else ""}"; false -> "éteint"; null -> "?" })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { Glasses.setClassicBt(false) }) { Text("Couper l'audio") }
                OutlinedButton(onClick = { Glasses.setClassicBt(true) }) { Text("Rallumer l'audio") }
            }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                androidx.compose.material3.Switch(checked = audioOffCharging, onCheckedChange = { audioOffCharging = it; Settings.setAudioOffWhenCharging(ctx, it) })
                Text("  Couper l'audio quand les lunettes sont en charge (rangées)", fontSize = 13.sp)
            }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                androidx.compose.material3.Switch(checked = AppState.wearDetection == true, onCheckedChange = { Glasses.setWearDetection(it) })
                Text("  Détection de port (pause quand on les retire, géré par les lunettes)", fontSize = 13.sp)
            }
        }

        Section("2 · Commandes") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { Glasses.cmd(Proto.PHOTO) }) { Text("📸 Photo") }
                Button(onClick = { Glasses.cmd(Proto.VIDEO_START) }) { Text("🎥 Vidéo") }
                OutlinedButton(onClick = { Glasses.cmd(byteArrayOf(2, 1, 3)) }) { Text("02 01 03 ?") }
                OutlinedButton(onClick = { Glasses.cmd(byteArrayOf(2, 1, 8)) }) { Text("02 01 08 ?") }
                OutlinedButton(onClick = { Proto.READ_SETTINGS.forEach { Glasses.cmd(it) } }) { Text("Lire réglages vidéo") }
                OutlinedButton(onClick = { GlassesBle.send(Proto.CMD_SYNC, byteArrayOf(0, 0)) }) { Text("0x42 sync") }
                OutlinedButton(onClick = { Glasses.fetchAiPhoto() }) { Text("Récupérer photo IA") }
                OutlinedButton(onClick = { GlassesBle.send(Proto.CMD_TIME, Proto.timePayload()) }) { Text("Mettre à l'heure") }
                OutlinedButton(onClick = { GlassesBle.send(Proto.CMD_CAPS, byteArrayOf(1, 0)) }) { Text("Capacités") }
            }
            Text("Durée max d'une vidéo :", fontSize = 12.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((s, label) in listOf(60 to "1 min", 180 to "3 min", 540 to "9 min", 720 to "12 min")) {
                    OutlinedButton(onClick = { Glasses.cmd(Proto.videoDuration(s)); Glasses.cmd(byteArrayOf(1, 2)) }) { Text(label) }
                }
            }
            Info("Photo IA (double appui bas)", AppState.aiPhotoStatus)
            AppState.aiPhoto?.let {
                androidx.compose.foundation.Image(
                    it.asImageBitmap(), contentDescription = "Photo IA",
                    modifier = Modifier.fillMaxWidth().aspectRatio(it.width.toFloat() / it.height),
                )
            }
            Text(
                "Carte des boutons : appuie sur chaque bouton/geste des lunettes (court, long, double…) " +
                    "et note la ligne « ← » qui apparaît dans le journal.",
                fontSize = 12.sp,
            )
        }

        Section("3 · Commande personnalisée (hexa)") {
            var cmdHex by remember { mutableStateOf("41") }
            var payloadHex by remember { mutableStateOf("02 01 01") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(cmdHex, { cmdHex = it }, label = { Text("cmd") }, modifier = Modifier.weight(0.3f), singleLine = true)
                OutlinedTextField(payloadHex, { payloadHex = it }, label = { Text("contenu") }, modifier = Modifier.weight(0.7f), singleLine = true)
            }
            Button(onClick = {
                try {
                    GlassesBle.send(cmdHex.trim().toInt(16), Proto.parseHex(payloadHex).takeIf { it.isNotEmpty() })
                } catch (e: Exception) { Log.d("Hexa invalide : ${e.message}") }
            }) { Text("Envoyer") }
        }

        Section("4 · Wi-Fi & synchro Galerie") {
            OutlinedTextField(AppState.ssid, { AppState.ssid = it }, label = { Text("SSID hotspot lunettes") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(AppState.password, { AppState.password = it }, label = { Text("Mot de passe") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { Glasses.syncMedia() }) { Text("⬇ Synchroniser") }
                OutlinedButton(onClick = { Glasses.disconnectWifi() }) { Text("Couper Wi-Fi") }
                OutlinedButton(onClick = { MediaSync.resetHistory(ctx) }) { Text("Oublier l'historique") }
            }
            Info("Synchro", AppState.syncStatus)
        }

        Section("5 · Live feed") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { Glasses.startLive() }) { Text("🔴 Démarrer le live") }
                OutlinedButton(onClick = { Glasses.stopLive() }) { Text("Arrêter") }
                OutlinedButton(onClick = { AppState.playerKey++ }) { Text("Relancer lecteur") }
            }
            if (AppState.liveRunning) {
                androidx.compose.runtime.key(AppState.playerKey) { LivePlayer(AppState.liveUrl) }
            }
            val lan = GlassesWifi.phoneLanIp()
            Text(
                "OBS en USB : adb forward tcp:8554 tcp:8554 → rtsp://127.0.0.1:8554/ch0\n" +
                    "OBS sur le réseau : rtsp://${lan ?: "<ip-du-tel>"}:8554/ch0\n" +
                    "Dans OBS (Source média) : options FFmpeg « rtsp_transport=tcp »",
                fontSize = 12.sp, fontFamily = FontFamily.Monospace,
            )
        }

        Section("Journal") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("BVLab", Log.lines.reversed().joinToString("\n")))
                }) { Text("Copier tout") }
                OutlinedButton(onClick = { Log.lines.clear() }) { Text("Effacer") }
            }
            SelectionContainer {
                Column {
                    for (l in Log.lines.take(250)) Text(l, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Info(label: String, value: String) {
    Row { Text("$label : ", fontSize = 13.sp); Text(value, fontSize = 13.sp, fontFamily = FontFamily.Monospace) }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun LivePlayer(url: String) {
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
        modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f),
    )
}
