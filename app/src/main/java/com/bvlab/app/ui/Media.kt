package com.bvlab.app.ui

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class MediaKind { PHOTO, VIDEO, AUDIO }

data class MediaEntry(val uri: Uri, val name: String, val kind: MediaKind, val dateMs: Long, val durationMs: Long, val mime: String) {
    val isAi get() = name.startsWith("IA_")
}

/** Médias transférés par BV Lab : Pictures/BV200, Movies/BV200, Download/BV200 (audio .opus). */
object MediaLibrary {
    private val thumbs = LruCache<Uri, Bitmap>(80)

    fun load(ctx: Context): List<MediaEntry> {
        val out = mutableListOf<MediaEntry>()
        fun q(collection: Uri, dir: String, kind: MediaKind, withDuration: Boolean) {
            val cols = buildList {
                add(MediaStore.MediaColumns._ID); add(MediaStore.MediaColumns.DISPLAY_NAME)
                add(MediaStore.MediaColumns.DATE_ADDED); add(MediaStore.MediaColumns.MIME_TYPE)
                if (withDuration) add(MediaStore.Video.VideoColumns.DURATION)
            }.toTypedArray()
            try {
                ctx.contentResolver.query(
                    collection, cols, "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?", arrayOf("$dir%"),
                    "${MediaStore.MediaColumns.DATE_ADDED} DESC",
                )?.use { c ->
                    while (c.moveToNext()) {
                        val name = c.getString(1) ?: continue
                        val k = if (kind == MediaKind.AUDIO || name.endsWith(".opus", true)) MediaKind.AUDIO else kind
                        out += MediaEntry(
                            ContentUris.withAppendedId(collection, c.getLong(0)), name, k,
                            c.getLong(2) * 1000, if (withDuration) c.getLong(4) else 0L, c.getString(3) ?: "*/*",
                        )
                    }
                }
            } catch (_: Exception) {}
        }
        val vol = MediaStore.VOLUME_EXTERNAL_PRIMARY
        q(MediaStore.Images.Media.getContentUri(vol), "Pictures/BV200", MediaKind.PHOTO, false)
        q(MediaStore.Video.Media.getContentUri(vol), "Movies/BV200", MediaKind.VIDEO, true)
        q(MediaStore.Downloads.getContentUri(vol), "Download/BV200", MediaKind.AUDIO, false)
        return out.sortedByDescending { it.dateMs }
    }

    suspend fun thumbnail(ctx: Context, e: MediaEntry): Bitmap? = thumbs.get(e.uri) ?: withContext(Dispatchers.IO) {
        if (e.kind == MediaKind.AUDIO) return@withContext null
        try { ctx.contentResolver.loadThumbnail(e.uri, Size(320, 320), null).also { thumbs.put(e.uri, it) } } catch (_: Exception) { null }
    }

    fun open(ctx: Context, e: MediaEntry) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(e.uri, e.mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try { ctx.startActivity(i) } catch (_: Exception) {}
    }
}

fun formatDuration(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** Vignette d'un média (photo, vidéo avec durée, audio, badge IA). */
@Composable
fun MediaThumb(e: MediaEntry, modifier: Modifier = Modifier, corner: Int = 12) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(null, e.uri) { value = MediaLibrary.thumbnail(ctx, e) }
    Box(
        modifier.clip(RoundedCornerShape(corner.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF2B4A78), Color(0xFF1A3157))))
            .clickable { MediaLibrary.open(ctx, e) },
    ) {
        bmp?.let { Image(it.asImageBitmap(), e.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (e.kind == MediaKind.AUDIO) Icon(BvIcons.Wave, "Audio", tint = Bv.Teal, modifier = Modifier.align(Alignment.Center).size(28.dp))
        if (e.kind == MediaKind.VIDEO) Icon(BvIcons.Play, "Vidéo", tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.align(Alignment.Center).size(26.dp))
        if (e.kind == MediaKind.VIDEO && e.durationMs > 0) Badge(formatDuration(e.durationMs), Modifier.align(Alignment.BottomStart))
        if (e.isAi) Badge("IA", Modifier.align(Alignment.TopEnd), fg = Bv.Bg, bg = Bv.Teal)
    }
}

@Composable
private fun Badge(text: String, modifier: Modifier, fg: Color = Bv.Text, bg: Color = Color(0xD90B1830)) {
    Text(
        text, color = fg, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 12.sp),
        modifier = modifier.padding(6.dp).clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}
