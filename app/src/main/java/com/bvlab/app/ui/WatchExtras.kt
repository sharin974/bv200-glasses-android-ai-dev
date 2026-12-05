package com.bvlab.app.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.bvlab.app.FaceImage
import com.bvlab.app.FaceLayout
import com.bvlab.app.Settings
import com.bvlab.app.Watch
import com.bvlab.app.WatchNotify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------- pas

@Composable
fun StepsCard() {
    BvCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconBadge(BvIcons.Touch)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(Watch.steps?.let { "%,d".format(it).replace(',', NNBSP) } ?: "—", fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = Bv.Text)
                    Text("${NNBSP}pas", style = MaterialTheme.typography.bodyLarge, color = Bv.Muted, modifier = Modifier.padding(bottom = 5.dp))
                }
                val d = Watch.distance; val k = Watch.calories
                Text(listOfNotNull(d?.let { "%.2f${NNBSP}km".format(it / 1000f) }, k?.let { "$it${NNBSP}kcal" }).joinToString(" · ").ifEmpty { "Aujourd’hui" },
                    style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
            }
        }
    }
}

// ---------------------------------------------------------------- notifications

@Composable
fun NotifyCard(openApps: () -> Unit) {
    val ctx = LocalContext.current
    var access by remember { mutableStateOf(WatchNotify.hasAccess(ctx)) }
    var calls by remember { mutableStateOf(Settings.notifyCalls(ctx)) }
    val count = Settings.notifyApps(ctx).size
    // Revérifie l'accès au retour des réglages Android
    LaunchedEffect(Unit) { while (true) { access = WatchNotify.hasAccess(ctx); kotlinx.coroutines.delay(1500) } }
    if (!access) {
        BvCard {
            Text("Accès aux notifications", style = MaterialTheme.typography.titleMedium)
            Text("Pour relayer vos notifications et appels à la montre, autorisez BV Lab à les lire (Android le demande une seule fois).",
                style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
            PrimaryButton("Autoriser", { WatchNotify.openAccessSettings(ctx) }, Modifier.fillMaxWidth(), icon = BvIcons.Bell)
        }
    }
    RowsCard(
        { ListRow("Applis relayées", BvIcons.Bell, if (count == 0) "Aucune pour l’instant" else "$count appli${if (count > 1) "s" else ""}", onClick = openApps) { ChevronEnd() } },
        { SwitchRow("Appels", calls, { calls = it; Settings.setNotifyCalls(ctx, it) }, BvIcons.Headset, "Appel entrant (nom ou numéro) et appel manqué") },
        { ListRow("Envoyer un test", BvIcons.Upload, "Message d’essai sur la montre",
            onClick = if (Watch.ready) ({ Watch.pushMessage(0x80, "BV Lab", "Les notifications arrivent bien sur la montre.") }) else null) },
    )
}

private class AppItem(val pkg: String, val label: String, val icon: Bitmap?)

/** Choix libre des applis dont les notifications vont à la montre. */
@Composable
fun NotifyAppsPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler { onBack() }
    var apps by remember { mutableStateOf<List<AppItem>?>(null) }
    var chosen by remember { mutableStateOf(Settings.notifyApps(ctx)) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL)
                .map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }
                .filter { it.packageName != ctx.packageName }
                .map { ai -> AppItem(ai.packageName, pm.getApplicationLabel(ai).toString(),
                    runCatching { pm.getApplicationIcon(ai).toBitmap(72, 72) }.getOrNull()) }
                .sortedBy { it.label.lowercase() }
        }
    }
    fun toggle(pkg: String) {
        chosen = if (pkg in chosen) chosen - pkg else chosen + pkg
        Settings.setNotifyApps(ctx, chosen)
        if (chosen.isNotEmpty()) Watch.send(0x1C, byteArrayOf(1))   // « autres applis » activé sur la montre
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Notifications montre", onBack = onBack)
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp), singleLine = true,
            placeholder = { Text("Rechercher une appli") })
        val list = apps
        if (list == null) Text("Chargement des applis…", Modifier.padding(20.dp), color = Bv.Muted)
        else {
            val shown = list.filter { query.isBlank() || it.label.contains(query, true) || it.pkg.contains(query, true) }
                .sortedByDescending { it.pkg in chosen }
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
                items(shown, key = { it.pkg }) { a ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Checkbox) { toggle(a.pkg) }
                            .heightIn(min = 56.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        a.icon?.let { Image(it.asImageBitmap(), null, Modifier.size(36.dp)) } ?: Spacer(Modifier.size(36.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.label, style = MaterialTheme.typography.bodyLarge)
                            Text(a.pkg, style = MaterialTheme.typography.labelMedium, color = Bv.Muted, maxLines = 1)
                        }
                        Checkbox(a.pkg in chosen, null, colors = CheckboxDefaults.colors(checkedColor = Bv.Teal))
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- cadran

@Composable
private fun Choice(options: List<Pair<Int, String>>, selected: Int, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((v, label) in options) {
            val sel = v == selected
            Box(
                Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp)).background(if (sel) Bv.Teal else Bv.Bg)
                    .clickable(role = Role.RadioButton) { onPick(v) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (sel) Bv.Bg else Bv.Text, textAlign = TextAlign.Center, maxLines = 1)
            }
        }
    }
}

@Composable
fun FaceCard() {
    val ctx = LocalContext.current
    val cur = Watch.face
    if (cur == null) {
        BvCard {
            Text("Cadran personnalisé", style = MaterialTheme.typography.titleMedium)
            Text(if (Watch.ready) "Lecture du cadran de la montre…" else "Connectez la montre pour régler son cadran.",
                style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
            if (Watch.ready) SecondaryButton("Relire", { Watch.send(0x39) }, Modifier.fillMaxWidth(), icon = BvIcons.Refresh)
        }
        return
    }
    var edit by remember(cur) { mutableStateOf(cur) }
    var bg by remember { mutableStateOf<Bitmap?>(null) }
    var resetBg by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) { bg = FaceImage.load(ctx, uri, cur.width, cur.height); resetBg = false }
    }
    val canImage = FaceImage.encode(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), cur.copy(thumbWidth = 0)) != null
    BvCard {
        Text("Cadran personnalisé", style = MaterialTheme.typography.titleMedium)
        Text("Écran ${cur.width}×${cur.height}, image au format ${cur.compressionName}. Choisissez ensuite ce cadran sur la montre (appui long sur l’écran).",
            style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
        // Aperçu fidèle au rendu de la R60 : bloc aligné à gauche, en bas (ou en haut), petites infos autour de l'heure
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val wDp = 200.dp * cur.width / maxOf(cur.width, cur.height)
            val hDp = 200.dp * cur.height / maxOf(cur.width, cur.height)
            Box(Modifier.size(wDp, hDp).clip(RoundedCornerShape(26.dp)).background(Color(0xFF101418))
                .border(1.dp, Bv.Muted.copy(alpha = .3f), RoundedCornerShape(26.dp))) {
                bg?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                val col = Color(edit.argb)
                val label = { v: Int -> when (v) { 1 -> "12/05 VEN"; 2 -> "7H20"; 3 -> "♥ ${Watch.hr ?: 72}BPM"; 4 -> "👣 ${Watch.steps ?: 4321}"; else -> "" } }
                Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 18.dp), horizontalAlignment = Alignment.Start,
                    verticalArrangement = if (edit.timePosition == 0) Arrangement.Top else Arrangement.Bottom) {
                    if (edit.top != 0) Text(label(edit.top), color = col, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    Text("22:58", color = col, fontSize = 34.sp, fontWeight = FontWeight.Bold, lineHeight = 36.sp)
                    if (edit.bottom != 0) Text(label(edit.bottom), color = col, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Text("Heure", style = MaterialTheme.typography.labelLarge, color = Bv.Muted)
        Choice(listOf(0 to "En haut à gauche", 1 to "En bas à gauche"), edit.timePosition) { edit = edit.copy(timePosition = it) }
        Text("Au-dessus de l’heure", style = MaterialTheme.typography.labelLarge, color = Bv.Muted)
        Choice(FaceLayout.CONTENTS, edit.top) { edit = edit.copy(top = it) }
        Text("Sous l’heure", style = MaterialTheme.typography.labelLarge, color = Bv.Muted)
        Choice(FaceLayout.CONTENTS, edit.bottom) { edit = edit.copy(bottom = it) }
        Text("Couleur du texte", style = MaterialTheme.typography.labelLarge, color = Bv.Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (c in FaceLayout.PALETTE) {
                val sel = c == edit.color565
                Box(Modifier.size(30.dp).clip(CircleShape).background(Color(edit.copy(color565 = c).argb))
                    .border(if (sel) 3.dp else 1.dp, if (sel) Bv.Teal else Bv.Muted.copy(alpha = .5f), CircleShape)
                    .clickable(role = Role.RadioButton) { edit = edit.copy(color565 = c) })
            }
        }
        Text("Fond d’écran", style = MaterialTheme.typography.labelLarge, color = Bv.Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton("Choisir une image", { pick.launch("image/*") }, Modifier.weight(1f), enabled = canImage)
            SecondaryButton("Fond d’origine", { bg = null; resetBg = true }, Modifier.weight(1f))
        }
        if (!canImage) WarningNote("L’envoi d’image au format ${cur.compressionName} n’est pas encore pris en charge : couleurs et infos seulement.")
        Watch.faceProgress?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Bv.Muted) }
        PrimaryButton("Appliquer sur la montre", {
            val b = bg
            if (b != null) {
                val l = edit.copy(md5 = FaceImage.md5(b))
                FaceImage.encode(b, l)?.let { Watch.sendFace(l, it) }
            } else Watch.setFaceLayout(if (resetBg) edit.copy(md5 = FaceLayout.ZERO_MD5) else edit)
        }, Modifier.fillMaxWidth(), icon = BvIcons.Upload, enabled = Watch.ready && Watch.faceProgress?.startsWith("Envoi") != true)
    }
}
