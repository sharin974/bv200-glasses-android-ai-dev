package com.bvlab.app

import android.content.ContentValues
import android.content.Context
import android.net.Network
import android.net.Uri
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.net.HttpURLConnection
import java.net.URL

/** Récupère la liste des médias des lunettes et les enregistre dans la Galerie. */
object MediaSync {

    fun run(ctx: Context, net: Network, ip: String) {
        try {
            val listUrl = "http://$ip/files/media.config"
            Log.d("GET $listUrl")
            // Liste vide : les lunettes ferment la connexion sans réponse (« unexpected end of stream »).
            val text = try { open(net, listUrl).inputStream.bufferedReader().use { it.readText() } }
                catch (e: java.io.IOException) { if (e.message?.contains("end of stream") == true) "" else throw e }
            val names = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            Log.d("media.config : ${names.size} entrée(s)")
            names.take(5).forEach { Log.d("   · $it") }

            val prefs = ctx.getSharedPreferences("sync", Context.MODE_PRIVATE)
            val done = prefs.getStringSet("done", emptySet())!!.toMutableSet()
            var count = 0
            for (name in names) {
                if (name in done) continue
                ui { AppState.syncStatus = "Téléchargement ${count + 1}… ($name)" }
                if (download(ctx, net, "http://$ip/files/${Uri.encode(name, "/")}", name.substringAfterLast('/'))) {
                    done += name; count++
                    prefs.edit().putStringSet("done", done.toSet()).apply()
                }
            }
            Log.d("✅ Synchro terminée : $count nouveau(x) fichier(s)")
            ui { AppState.syncStatus = "$count nouveau(x) fichier(s)" }
        } catch (e: Exception) {
            Log.d("Synchro erreur : $e")
            ui { AppState.syncStatus = "Erreur : ${e.message}" }
        }
    }

    /** Enregistre une image reçue en mémoire dans Pictures/BV200. Renvoie le nom ou null. */
    fun saveImage(ctx: Context, bytes: ByteArray, fileName: String): String? = try {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/BV200")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)!!
        ctx.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
        ui { AppState.mediaVersion++ }
        fileName
    } catch (e: Exception) { Log.d("Enregistrement $fileName échoué : $e"); null }

    fun resetHistory(ctx: Context) {
        ctx.getSharedPreferences("sync", Context.MODE_PRIVATE).edit().clear().apply()
        Log.d("Historique de synchro effacé (tout sera re-téléchargé)")
    }

    private fun open(net: Network, url: String): HttpURLConnection =
        (net.openConnection(URL(url)) as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 15_000
        }

    private fun download(ctx: Context, net: Network, url: String, fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        val (collection, dir) = when {
            mime.startsWith("image/") -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Pictures/BV200"
            mime.startsWith("video/") -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Movies/BV200"
            else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to "Download/BV200"
        }
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, dir)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: return false
        return try {
            val t0 = System.currentTimeMillis()
            val conn = open(net, url)
            var bytes = 0L
            resolver.openOutputStream(uri)!!.use { out ->
                conn.inputStream.use { inp ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = inp.read(buf); if (n < 0) break
                        out.write(buf, 0, n); bytes += n
                    }
                }
            }
            values.clear(); values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            ui { AppState.mediaVersion++ }
            val s = (System.currentTimeMillis() - t0).coerceAtLeast(1) / 1000.0
            Log.d("⬇ $fileName : %.1f Mo en %.1f s (%.1f Mo/s) → $dir".format(bytes / 1e6, s, bytes / 1e6 / s))
            true
        } catch (e: Exception) {
            Log.d("Échec $fileName : $e")
            resolver.delete(uri, null, null)
            false
        }
    }
}
