package com.bvlab.app.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bvlab.app.Settings
import com.bvlab.app.Watch

/** Montre (bêta) : association, fréquence cardiaque en direct, FC à la journée, mesure forcée. */
@Composable
fun WatchScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val paired = Watch.name != null && Settings.watch(ctx) != null
    var page by remember { androidx.compose.runtime.mutableStateOf("main") }
    if (page == "apps") { NotifyAppsPage { page = "main" }; return }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Montre", onBack = onBack, badge = { Tag("Bêta") })
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (!paired) PairCard() else {
                StatusCard()
                HeartCard()
                StepsCard()
                SectionLabel("Sommeil")
                SleepCard()
                SectionLabel("Notifications")
                NotifyCard { page = "apps" }
                SectionLabel("Cadran")
                FaceCard()
                SectionLabel("Fréquence cardiaque")
                DayIntervalCard()
                ForcedMeasureCard()
                HealthCard()
                SectionLabel("Montre")
                RowsCard(
                    { ListRow("Remettre à l’heure", BvIcons.Clock, "Heure et fuseau du téléphone", onClick = if (Watch.ready) ({ Watch.syncTime() }) else null) },
                    { SwitchRow("Mode continu (sport)", Watch.continuous, { Watch.toggleContinuous(it) }, BvIcons.Wave,
                        "Expérimental : FC en direct sans arrêt, vide la batterie", enabled = Watch.ready) },
                    { ListRow(if (Watch.ready) "Déconnecter" else "Reconnecter", BvIcons.Link, null,
                        onClick = { if (Watch.ready) Watch.disconnect() else Settings.watch(ctx)?.let { Watch.connect(it.first, it.second) } }) },
                    { ListRow("Oublier cette montre", BvIcons.Close, null, onClick = { Watch.forget() }) },
                )
                WarningNote("Fermez l’appli officielle de la montre (iowoFit) pendant l’utilisation : une seule appli peut être connectée à la fois.")
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun PairCard() {
    BvCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(BvIcons.Watch)
            Column(Modifier.weight(1f)) {
                Text("Associer une montre", style = MaterialTheme.typography.titleMedium)
                Text("Blackview R60 et autres montres MoYoung (appli iowoFit, Da Fit…)", style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
            }
        }
        WarningNote("Forcez l’arrêt de l’appli officielle de la montre avant de chercher.")
        PrimaryButton(if (Watch.state == "Recherche…") "Recherche…" else "Chercher la montre", { Watch.startScan() }, Modifier.fillMaxWidth(),
            icon = BvIcons.Search, enabled = Watch.state != "Recherche…")
        for (d in Watch.found.take(8)) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Bv.Bg).clickable { Watch.connect(d.address, d.name) }
                    .heightIn(min = 52.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(BvIcons.Watch, null, tint = if (d.looksLikeGlasses) Bv.Teal else Bv.Muted, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f)) {
                    Text(d.name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                    Text("${d.address} · ${d.rssi}${NNBSP}dBm", style = MaterialTheme.typography.labelMedium, color = Bv.Muted)
                }
                ChevronEnd()
            }
        }
    }
}

@Composable
private fun StatusCard() {
    RowsCard({
        ListRow(Watch.name ?: "Montre", BvIcons.Watch, buildString {
            append(Watch.state)
            if (Watch.ready) append(" · protocole ${Watch.protocol}")
        }, iconTint = if (Watch.ready) Bv.Teal else Bv.Muted, iconBg = if (Watch.ready) Bv.TealSoft else Bv.Surface2) {
            Watch.battery?.let { EndValue("$it$NNBSP%") }
        }
    })
}

@Composable
private fun HeartCard() {
    BvCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(BvIcons.Heart, null, tint = Bv.RedText, modifier = Modifier.size(36.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(Watch.hr?.toString() ?: "—", fontSize = 40.sp, fontWeight = FontWeight.SemiBold, color = Bv.Text)
                    Text("${NNBSP}bpm", style = MaterialTheme.typography.bodyLarge, color = Bv.Muted, modifier = Modifier.padding(bottom = 8.dp))
                }
                Text(if (Watch.hrAt == 0L) "Pas encore de mesure" else "il y a ${ago(Watch.hrAt)}", style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
            }
        }
        DayHrChart()
        PrimaryButton(if (Watch.measuring) "Mesure en cours…" else "Mesurer maintenant", { Watch.measureOnce() }, Modifier.fillMaxWidth(),
            icon = BvIcons.Heart, enabled = Watch.ready && !Watch.measuring)
        Text("Portez la montre bien serrée au poignet pendant la mesure.", style = MaterialTheme.typography.labelMedium, color = Bv.Muted)
        val ctx = LocalContext.current
        var push by remember { androidx.compose.runtime.mutableStateOf(Settings.watchPushHr(ctx)) }
        SwitchRow("Afficher les mesures auto sur la montre", push, { push = it; Settings.setWatchPushHr(ctx, it) }, BvIcons.Watch,
            "Essai : renvoie chaque mesure « FC à la journée » à la montre pour mettre à jour le cadran")
        SecondaryButton("Envoyer ${Watch.hr ?: "—"}${NNBSP}bpm à la montre maintenant", { Watch.hr?.let { Watch.pushHr(it) } }, Modifier.fillMaxWidth(),
            icon = BvIcons.Upload, enabled = Watch.ready && Watch.hr != null)
    }
}

/** Courbe des mesures des dernières heures. */
@Composable
private fun HrChart() {
    val pts = Watch.history.toList()
    Canvas(Modifier.fillMaxWidth().height(90.dp).clip(RoundedCornerShape(12.dp)).background(Bv.Bg).padding(8.dp)) {
        val t0 = pts.first().first; val t1 = maxOf(pts.last().first, t0 + 1)
        val lo = (pts.minOf { it.second } - 5).toFloat(); val hi = (pts.maxOf { it.second } + 5).toFloat()
        fun pos(p: Pair<Long, Int>) = Offset((p.first - t0).toFloat() / (t1 - t0) * size.width, size.height - (p.second - lo) / (hi - lo) * size.height)
        val path = Path().apply { pts.forEachIndexed { i, p -> val o = pos(p); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
        drawPath(path, Bv.RedText, style = Stroke(width = 3f))
        pts.forEach { drawCircle(Bv.RedText, 4f, pos(it)) }
    }
}

@Composable
private fun ChoiceRow(values: List<Int>, selected: Int?, enabled: Boolean, label: (Int) -> String, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (v in values) {
            val sel = v == selected
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).background(if (sel) Bv.Teal else Bv.Bg)
                    .clickable(enabled = enabled, role = Role.RadioButton) { onPick(v) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label(v), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (sel) Bv.Bg else if (enabled) Bv.Text else Bv.Off, textAlign = TextAlign.Center, maxLines = 1)
            }
        }
    }
}

@Composable
private fun DayIntervalCard() {
    BvCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(BvIcons.Timer)
            Column(Modifier.weight(1f)) {
                Text("FC à la journée", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium))
                Text("La montre mesure seule à cet intervalle (réglage de la montre)", style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
            }
        }
        ChoiceRow(listOf(0, 5, 10, 20, 30), Watch.dayInterval, Watch.ready, { if (it == 0) "Arrêt" else "$it${NBSP}min" }) { Watch.setDayInterval(it) }
    }
}

@Composable
private fun ForcedMeasureCard() {
    val ctx = LocalContext.current
    var force by remember { mutableIntStateOf(Settings.watchForceMinutes(ctx)) }
    BvCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(BvIcons.Refresh)
            Column(Modifier.weight(1f)) {
                Text("Mesure forcée par BV Lab", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium))
                Text("Inutile pour le suivi : BV Lab reçoit déjà les mesures « FC à la journée » de la montre. Ceci ouvre l’écran de mesure de la montre à chaque fois (batterie).",
                    style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
            }
        }
        ChoiceRow(listOf(0, 1, 2, 5, 10), force, true, { if (it == 0) "Arrêt" else "$it${NBSP}min" }) {
            force = it; Settings.setWatchForceMinutes(ctx, it); Watch.startForcedMeasureIfEnabled()
        }
    }
}

/** Envoi de la FC à Santé Connect (lu par Google Fit et les autres applis santé). */
@Composable
private fun HealthCard() {
    val ctx = LocalContext.current
    val available = remember { com.bvlab.app.HealthSync.available(ctx) }
    var on by remember { androidx.compose.runtime.mutableStateOf(Settings.healthSync(ctx)) }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.health.connect.client.PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        val ok = granted.isNotEmpty()
        on = ok; Settings.setHealthSync(ctx, ok)
        if (ok) com.bvlab.app.Watch.requestDayHistory()
    }
    RowsCard({
        SwitchRow("Envoyer à Santé Connect", on, { v ->
            if (v) launcher.launch(com.bvlab.app.HealthSync.permissions) else { on = false; Settings.setHealthSync(ctx, false) }
        }, BvIcons.Heart, if (available) "Pas, sommeil et FC de la montre (mesures toutes les 5${NBSP}min comprises) → Google Fit et applis santé"
            else "Santé Connect indisponible sur ce téléphone", enabled = available)
    })
}
