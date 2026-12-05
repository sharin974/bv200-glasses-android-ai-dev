package com.bvlab.app.ui

import android.Manifest
import android.app.TimePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.sp
import com.bvlab.app.Settings
import com.bvlab.app.Watch
import com.bvlab.app.WatchAlarm
import com.bvlab.app.WatchMore

@Composable
private fun Pick(values: List<Int>, selected: Int?, label: (Int) -> String, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (v in values) {
            val sel = v == selected
            Box(Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp)).background(if (sel) Bv.Teal else Bv.Bg)
                .clickable(enabled = Watch.ready, role = Role.RadioButton) { onPick(v) }, contentAlignment = Alignment.Center) {
                Text(label(v), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (sel) Bv.Bg else Bv.Text, textAlign = TextAlign.Center, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Label(t: String) = Text(t, style = MaterialTheme.typography.labelLarge, color = Bv.Muted)

private fun hhmm(min: Int) = "%02d:%02d".format(min / 60 % 24, min % 60)

// ---------------------------------------------------------------- mesures santé

@Composable
fun HealthMeasureCard() {
    val m = WatchMore.measuring
    val busy = m != null || !Watch.ready
    BvCard {
        Text("Oxygène dans le sang", style = MaterialTheme.typography.titleMedium)
        Text("Lancées sur la montre ; restez immobile, montre bien serrée (jusqu’à 1${NBSP}min). Valeurs indicatives, pas médicales.",
            style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MeasureTile("Oxygène", WatchMore.spo2?.let { "$it$NNBSP%" }, m == "spo2", Modifier.weight(1f), !busy) { WatchMore.measureSpo2() }
            // Tension et stress : absents de la R60 (mesures gardées dans WatchMore pour d'autres montres MoYoung)
        }
    }
}

@Composable
private fun MeasureTile(title: String, value: String?, running: Boolean, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(Bv.Bg).clickable(enabled = enabled, onClick = onClick).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = Bv.Muted)
        Text(if (running) "…" else value ?: "—", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(if (running) "Mesure" else "Mesurer", style = MaterialTheme.typography.labelSmall, color = if (enabled) Bv.Teal else Bv.Off)
    }
}

// ---------------------------------------------------------------- météo

@Composable
fun WeatherCard() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(Settings.watchWeather(ctx) && WatchMore.hasLocation(ctx)) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        on = ok; Settings.setWatchWeather(ctx, ok); if (ok) WatchMore.sendWeather()
    }
    RowsCard({
        SwitchRow("Météo sur la montre", on, { v ->
            if (v && !WatchMore.hasLocation(ctx)) perm.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            else { on = v; Settings.setWatchWeather(ctx, v); if (v) WatchMore.sendWeather() }
        }, BvIcons.Sparkle, WatchMore.weather?.let { "Envoyée : $it" } ?: "Prévisions 7 jours (Open-Meteo, position approximative), mises à jour toutes les 30${NBSP}min")
    })
}

// ---------------------------------------------------------------- réveils

@Composable
fun AlarmsCard() {
    val ctx = LocalContext.current
    fun edit(a: WatchAlarm) {
        TimePickerDialog(ctx, { _, h, m -> WatchMore.setAlarm(a.copy(hour = h, minute = m, enabled = true)) }, a.hour, a.minute, true).show()
    }
    BvCard {
        Text("Réveils", style = MaterialTheme.typography.titleMedium)
        if (WatchMore.alarms.isEmpty()) Text(if (Watch.ready) "Aucun réveil lu sur la montre" else "Connectez la montre", style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
        for (a in WatchMore.alarms.toList()) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Bv.Bg).clickable(enabled = Watch.ready) { edit(a) }
                .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("%02d:%02d".format(a.hour, a.minute), fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = if (a.enabled) Bv.Text else Bv.Muted)
                    Text(a.days, style = MaterialTheme.typography.labelMedium, color = Bv.Muted)
                }
                Text(if (a.type == 1 || a.mask == 127) "Chaque jour" else "Une fois", style = MaterialTheme.typography.labelMedium, color = Bv.Teal,
                    modifier = Modifier.clickable(enabled = Watch.ready) {
                        val daily = !(a.type == 1 || a.mask == 127)
                        WatchMore.setAlarm(a.copy(type = if (daily) 1 else 0, mask = if (daily) 127 else 0, date = if (daily) 0 else todayCode()))
                    }.padding(8.dp))
                Switch(a.enabled, { WatchMore.setAlarm(a.copy(enabled = it, date = if (a.mask == 0 && a.type == 0) todayCode() else a.date)) }, enabled = Watch.ready,
                    colors = SwitchDefaults.colors(checkedTrackColor = Bv.Teal))
            }
        }
        if (WatchMore.alarms.size < 3 && Watch.ready) SecondaryButton("Ajouter un réveil", {
            val id = (0..9).first { i -> WatchMore.alarms.none { it.id == i } }
            edit(WatchAlarm(id, true, 1, 7, 0, 0, 127))
        }, Modifier.fillMaxWidth(), icon = BvIcons.Clock)
    }
}

/** Date d'un réveil « une fois » : ((année − 2015) << 12) | (mois << 8) | jour. */
private fun todayCode(): Int { val d = java.time.LocalDate.now(); return ((d.year - 2015) shl 12) or (d.monthValue shl 8) or d.dayOfMonth }

// ---------------------------------------------------------------- affichage et rappels

@Composable
fun WatchDisplayCard() {
    BvCard {
        Text("Écran et vibration", style = MaterialTheme.typography.titleMedium)
        WatchMore.brightness?.let { b ->
            Label("Luminosité")
            Pick((1..WatchMore.brightnessMax).toList(), b, { "$it" }) { WatchMore.setBrightness(it) }
        }
        Label("Écran allumé")
        Pick(listOf(5, 10, 15, 30), WatchMore.screenOn, { "$it${NNBSP}s" }) { WatchMore.setScreenOn(it) }
        Label("Lever le poignet actif")
        val periods = listOf((0 to 1439), (7 * 60 to 22 * 60), (8 * 60 to 20 * 60))
        val curP = WatchMore.raisePeriod?.let { periods.indexOf(it).takeIf { i -> i >= 0 } ?: -1 }
        Pick(listOf(0, 1, 2), curP, { listOf("Toujours", "7 h → 22 h", "8 h → 20 h")[it] }) { WatchMore.changeRaisePeriod(periods[it].first, periods[it].second) }
        WatchMore.raisePeriod?.takeIf { curP == -1 }?.let { Text("Actuellement ${hhmm(it.first)} → ${hhmm(it.second)}", style = MaterialTheme.typography.labelMedium, color = Bv.Muted) }
        Label("Montre portée au poignet")
        Pick(listOf(0, 1), WatchMore.hand, { if (it == 0) "Gauche" else "Droit" }) { WatchMore.changeHand(it) }
        Label("Vibration")
        Pick(listOf(1, 2, 3), WatchMore.vibration, { listOf("", "Faible", "Moyenne", "Forte")[it] }) { WatchMore.setVibration(it) }
    }
    RowsCard(
        { SwitchRow("Lever le poignet pour allumer", WatchMore.raiseToWake == true, { WatchMore.setRaise(it) }, BvIcons.Touch, enabled = Watch.ready && WatchMore.raiseToWake != null) },
        { SwitchRow("Format 24${NNBSP}h", WatchMore.h24 != false, { WatchMore.setH24(it) }, BvIcons.Clock, enabled = Watch.ready) },
    )
}

@Composable
fun WatchRemindersCard() {
    val dnd = WatchMore.dnd
    val dndOn = dnd != null && dnd.first != dnd.second
    RowsCard(
        { SwitchRow("Ne pas déranger", dndOn, { WatchMore.changeDnd(if (it) (22 * 60) to (7 * 60) else null) }, BvIcons.Bell,
            if (dndOn) "${hhmm(dnd!!.first)} → ${hhmm(dnd.second)} : pas de vibration" else "Arrêt (22:00 → 07:00 si activé)", enabled = Watch.ready) },
        { SwitchRow("Rappel de bouger", WatchMore.sedentary == true, { WatchMore.setSedentary(it) }, BvIcons.Timer,
            "La montre vibre après une longue période assise", enabled = Watch.ready && WatchMore.sedentary != null) },
    )
    BvCard {
        Text("Objectif de pas", style = MaterialTheme.typography.titleMedium)
        Pick(listOf(5000, 8000, 10000, 12000), WatchMore.goal, { "${it / 1000}${NNBSP}k" }) { WatchMore.setGoal(it) }
    }
}
