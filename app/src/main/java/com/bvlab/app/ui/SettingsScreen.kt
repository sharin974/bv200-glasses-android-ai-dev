package com.bvlab.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bvlab.app.AppState
import com.bvlab.app.Glasses
import com.bvlab.app.GlassesBle
import com.bvlab.app.GlassesService
import com.bvlab.app.Settings

private val durations = listOf(15, 30, 60, 180, 540, 720)

@Composable
fun SettingsScreen(onBack: () -> Unit, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val ready = connState() == Conn.READY
    var batteryOk by remember { mutableStateOf(Settings.isIgnoringBatteryOptimizations(ctx)) }
    var autoSync by remember { mutableStateOf(Settings.autoSync(ctx)) }
    var audioOffCharging by remember { mutableStateOf(Settings.audioOffWhenCharging(ctx)) }
    var confirmReboot by remember { mutableStateOf(false) }
    var confirmForget by remember { mutableStateOf(false) }
    // Le réglage batterie peut changer dans la fenêtre système : relu au retour sur l'appli
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) batteryOk = Settings.isIgnoringBatteryOptimizations(ctx)
        }
        lifecycle.addObserver(obs); onDispose { lifecycle.removeObserver(obs) }
    }
    val version = remember { try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName } catch (_: Exception) { "?" } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Réglages", onBack = onBack)
        Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("Lunettes")
            RowsCard(
                {
                    ListRow(AppState.deviceName ?: "Aucunes lunettes", BvIcons.Glasses,
                        when (connState()) { Conn.READY -> "Connectées"; Conn.SEARCHING -> "Recherche…"; Conn.OFF -> "Déconnectées" },
                        onClick = { go(Screen.Connect) }) { EndValue("Changer", chevron = true) }
                },
                { ListRow("Micrologiciel", BvIcons.Info, AppState.firmware ?: "Inconnu (connectez les lunettes)") },
                if (ready) ({ ListRow("Redémarrer les lunettes", BvIcons.Refresh, onClick = { confirmReboot = true }) { ChevronEnd() } }) else null,
                if (Settings.lastDevice(ctx) != null) ({
                    ListRow("Oublier ces lunettes", BvIcons.Logout, "Déconnecte et arrête la reconnexion automatique",
                        iconTint = Bv.RedText, iconBg = Bv.RedSoft, onClick = { confirmForget = true })
                }) else null,
            )

            SectionLabel("Connexion et transfert")
            RowsCard(
                {
                    ListRow("Fonctionner en arrière-plan", BvIcons.Shield,
                        if (batteryOk) "Autorisé · reconnexion et transfert même écran éteint" else "Restreint$NNBSP: Android peut couper l’appli",
                        iconTint = if (batteryOk) Bv.Teal else Bv.Amber, iconBg = if (batteryOk) Bv.TealSoft else Bv.AmberSoft,
                        onClick = if (batteryOk) null else ({ Settings.requestIgnoreBatteryOptimizations(ctx) })) {
                        if (!batteryOk) EndValue("Autoriser", chevron = true, color = Bv.Teal)
                    }
                },
                { SwitchRow("Transfert automatique", autoSync, { autoSync = it; Settings.setAutoSync(ctx, it) }, BvIcons.Download, "Nouveaux médias vers la Galerie") },
                {
                    ListRow("Service en arrière-plan", BvIcons.Bell, if (GlassesService.running) "Actif · notification permanente" else "Arrêté",
                        onClick = { if (GlassesService.running) { GlassesBle.disconnect(); GlassesService.stop(ctx) } else GlassesService.start(ctx) }) {
                        EndValue(if (GlassesService.running) "Arrêter" else "Démarrer", color = Bv.Teal)
                    }
                },
            )

            SectionLabel("Audio et port")
            RowsCard(
                {
                    val on = AppState.classicBtOn != false
                    SwitchRow("Audio des lunettes", on, { Glasses.setClassicBt(it); AppState.classicBtOn = it }, BvIcons.Headset,
                        "Appels et musique · aussi dans les réglages rapides", enabled = ready)
                },
                { SwitchRow("Couper l’audio en charge", audioOffCharging, { audioOffCharging = it; Settings.setAudioOffWhenCharging(ctx, it) }, BvIcons.Bolt,
                    "Lunettes rangées$NNBSP: les appels restent sur le téléphone") },
                { SwitchRow("Détection de port", AppState.wearDetection != false, { Glasses.setWearDetection(it) }, BvIcons.Glasses,
                    "Pause / lecture quand on les retire ou les met", enabled = ready) },
            )

            SectionLabel("Vidéo")
            BvCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconBadge(BvIcons.Timer)
                    Column(Modifier.weight(1f)) {
                        Text("Durée max d’une vidéo", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium))
                        Text("1600×1200 · 30${NBSP}i/s (fixé par les lunettes)", style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
                    }
                }
                val cur = AppState.videoMaxSec
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (d in durations) {
                        val sel = d == cur
                        Box(
                            Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).background(if (sel) Bv.Teal else Bv.Bg)
                                .clickable(enabled = ready, role = Role.RadioButton) { Glasses.setVideoDuration(d) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(minutes(d), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (sel) Bv.Bg else if (ready) Bv.Text else Bv.Off, textAlign = TextAlign.Center, maxLines = 1)
                        }
                    }
                }
                if ((cur ?: 0) >= 540) WarningNote("À partir de 9${NBSP}min, les lunettes chauffent.")
                if (!ready) Text("Connectez les lunettes pour changer la durée.", style = MaterialTheme.typography.labelMedium, color = Bv.Muted)
            }

            SectionLabel("Autres appareils")
            RowsCard({
                ListRow("Montre (bêta)", BvIcons.Watch, when {
                    com.bvlab.app.Watch.ready -> "${com.bvlab.app.Watch.name ?: "Montre"} · connectée" + (com.bvlab.app.Watch.hr?.let { " · $it${NNBSP}bpm" } ?: "")
                    com.bvlab.app.Watch.name != null -> "${com.bvlab.app.Watch.name} · ${com.bvlab.app.Watch.state.lowercase()}"
                    else -> "Fréquence cardiaque · Blackview R60 et montres MoYoung"
                }, onClick = { go(Screen.Watch) }) { ChevronEnd() }
            })

            SectionLabel("À propos")
            RowsCard(
                { ListRow("BV Lab", BvIcons.Info, "Version $version") },
                {
                    ListRow("Code source et nouvelles versions", BvIcons.Code, "GitHub", onClick = {
                        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/sharin974/bv200-glasses-android-ai-dev")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                    }) { Icon18(BvIcons.External) }
                },
                { ListRow("Outils de test", BvIcons.Terminal, "Journal, commandes brutes, Wi-Fi", onClick = { go(Screen.Dev) }) { ChevronEnd() } },
            )
            WarningNote("Appli non officielle, développée avec l’aide de l’IA. À utiliser à vos risques et périls.", Modifier.padding(top = 4.dp), boxed = true)
            Spacer(Modifier.height(16.dp))
        }
    }

    if (confirmReboot) ConfirmDialog("Redémarrer les lunettes$NNBSP?", "La connexion sera coupée quelques secondes, puis rétablie automatiquement.",
        "Redémarrer", { Glasses.rebootGlasses() }, { confirmReboot = false }, BvIcons.Refresh)
    if (confirmForget) ConfirmDialog("Oublier ces lunettes$NNBSP?", "BV Lab ne s’y reconnectera plus automatiquement. Vous pourrez les associer à nouveau.",
        "Oublier", {
            GlassesBle.disconnect(); GlassesService.stop(ctx); Settings.setLastDevice(ctx, null, null)
            AppState.deviceName = null; AppState.deviceAddress = null
            go(Screen.Connect)
        }, { confirmForget = false }, BvIcons.Logout)
}

@Composable
private fun Icon18(icon: androidx.compose.ui.graphics.vector.ImageVector) =
    androidx.compose.material3.Icon(icon, null, tint = Bv.Muted, modifier = Modifier.padding(end = 2.dp).heightIn(max = 18.dp))
