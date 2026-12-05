package com.bvlab.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bvlab.app.AppState
import com.bvlab.app.Glasses
import com.bvlab.app.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@Composable
fun GalleryScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val all by produceState<List<MediaEntry>?>(null, AppState.mediaVersion) { value = withContext(Dispatchers.IO) { MediaLibrary.load(ctx) } }
    var filter by rememberSaveable { mutableStateOf<MediaKind?>(null) }
    val shown = all.orEmpty().filter { filter == null || it.kind == filter }
    val groups = shown.groupBy { dayLabel(it.dateMs) }

    LazyVerticalGrid(
        GridCells.Fixed(3), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ScreenHeader("Galerie", actions = { IconButton(onClick = { go(Screen.Settings) }) { Icon(BvIcons.Gear, "Réglages", tint = Bv.Muted) } })
                TransferCard()
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val list = all.orEmpty()
                    Chip("Tout · ${list.size}", filter == null) { filter = null }
                    Chip("Photos", filter == MediaKind.PHOTO, BvIcons.Camera) { filter = MediaKind.PHOTO }
                    Chip("Vidéos", filter == MediaKind.VIDEO, BvIcons.Live) { filter = MediaKind.VIDEO }
                    Chip("Audio", filter == MediaKind.AUDIO, BvIcons.Wave) { filter = MediaKind.AUDIO }
                }
            }
        }
        if (all != null && shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                IconBadge(BvIcons.Gallery, size = 56.dp)
                Text("Aucun média pour l’instant", style = MaterialTheme.typography.titleMedium)
                Text("Prenez une photo ou une vidéo avec les lunettes$NNBSP: elle arrivera ici après le transfert.",
                    style = MaterialTheme.typography.bodySmall, color = Bv.Muted, textAlign = TextAlign.Center)
            }
        }
        for ((day, entries) in groups) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(day, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
            }
            items(entries, key = { it.uri.toString() }) { MediaThumb(it, Modifier.aspectRatio(1f), corner = 10) }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(BvIcons.Folder, null, tint = Bv.Muted, modifier = Modifier.size(14.dp))
                Text("Sur le téléphone$NNBSP: Pictures/BV200, Movies/BV200, Download/BV200", style = MaterialTheme.typography.labelMedium, color = Bv.Muted)
            }
        }
    }
}

@Composable
private fun TransferCard() {
    val ctx = LocalContext.current
    val ready = connState() == Conn.READY
    val pending = AppState.pendingPhotos + AppState.pendingVideos + AppState.pendingAudios
    BvCard(padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(if (AppState.syncing) BvIcons.Download else if (pending > 0) BvIcons.Upload else BvIcons.Check)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val title = when {
                    AppState.syncing -> "Transfert en cours"
                    pending > 0 -> "$pending média${if (pending > 1) "s" else ""} sur les lunettes"
                    else -> "Tout est transféré"
                }
                val sub = when {
                    AppState.syncing -> AppState.syncStatus
                    !ready -> "Lunettes déconnectées"
                    pending > 0 && Settings.autoSync(ctx) -> "Transfert automatique dans quelques secondes"
                    AppState.lastSyncAt > 0 -> "Dernier transfert ${ago(AppState.lastSyncAt)}"
                    else -> "Les nouveaux médias sont transférés automatiquement"
                }
                Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
                Text(sub, style = MaterialTheme.typography.bodySmall, color = Bv.Muted, maxLines = 2)
            }
            if (!AppState.syncing) SecondaryButton("Transférer", { Glasses.syncMedia() }, enabled = ready && !AppState.liveRunning)
        }
        if (AppState.syncing) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Bv.Teal, trackColor = Bv.Track)
            Text("Le Wi-Fi des lunettes s’éteindra à la fin du transfert.", style = MaterialTheme.typography.labelMedium, color = Bv.Muted)
        }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    FilterChip(
        selected, onClick, label = { Text(text) },
        leadingIcon = icon?.let { { Icon(it, null, Modifier.size(16.dp)) } },
        shape = androidx.compose.foundation.shape.CircleShape,
        modifier = Modifier.padding(vertical = 2.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Bv.Surface, labelColor = Bv.Text, iconColor = Bv.Muted,
            selectedContainerColor = Bv.Teal, selectedLabelColor = Bv.Bg, selectedLeadingIconColor = Bv.Bg,
        ),
        border = null,
    )
}

private fun dayLabel(ms: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = ms }
    val today = Calendar.getInstance()
    fun same(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    if (same(c, today)) return "Aujourd’hui"
    today.add(Calendar.DAY_OF_YEAR, -1)
    if (same(c, today)) return "Hier"
    return SimpleDateFormat("EEEE d MMMM", Locale.FRANCE).format(c.time).replaceFirstChar { it.uppercase() }
}
