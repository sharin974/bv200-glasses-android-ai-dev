package com.bvlab.app

import android.content.ContentValues
import android.content.Context
import android.net.Network
import android.net.Uri
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.net.HttpURLConnection
import java.net.URL

/**
 * Récupère la liste des médias des lunettes et les enregistre dans la Galerie.
 *
 * Suppression sur les lunettes : l'appli officielle n'envoie AUCUNE commande de suppression (vérifié dans
 * l'APK : fin de transfert = seulement Wi-Fi éteint `0x41 02 01 09`). Ce sont les lunettes qui tiennent le
 * compte : `media.config` ne liste que les fichiers pas encore transférés et la notif `73 01` repasse à 0.
 * Les fichiers restent peut-être sur la mémoire des lunettes : voir `checkStillOnGlasses`.
 */
object MediaSync {

    /** Intervalle mini entre deux mises à jour de la progression (évite d'inonder l'interface). */
    private const val PROGRESS_EVERY_MS = 200L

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
            val todo = names.filter { it !in done }
            // Test : un fichier déjà transféré est-il encore servi par les lunettes ? (une fois par synchro)
            names.firstOrNull { it in done }?.let { checkStillOnGlasses(net, ip, it) }

            var count = 0
            todo.forEachIndexed { i, name ->
                val short = name.substringAfterLast('/')
                ui {
                    AppState.syncIndex = i + 1; AppState.syncTotal = todo.size
                    AppState.syncFile = short; AppState.syncFileProgress = null
                    AppState.syncStatus = "Fichier ${i + 1}/${todo.size} · $short"
                }
                if (download(ctx, net, "http://$ip/files/${Uri.encode(name, "/")}", short, i + 1, todo.size)) {
                    done += name; count++
                    prefs.edit().putStringSet("done", done.toSet()).apply()
                }
            }
            Log.d("✅ Synchro terminée : $count nouveau(x) fichier(s)")
            ui { AppState.syncStatus = "$count nouveau(x) fichier(s)" }
        } catch (e: Exception) {
            Log.d("Synchro erreur : $e")
            ui { AppState.syncStatus = "Erreur : ${e.message}" }
        } finally {
            ui { AppState.syncIndex = 0; AppState.syncTotal = 0; AppState.syncFile = null; AppState.syncFileProgress = null }
        }
    }

    /**
     * Demande l'en-tête d'un fichier déjà transféré : 200 = toujours sur les lunettes (elles ne l'ont pas effacé),
     * 404 = effacé par le firmware après transfert. Sert à savoir s'il faudra une commande de suppression.
     */
    private fun checkStillOnGlasses(net: Network, ip: String, name: String) {
        try {
            val c = open(net, "http://$ip/files/${Uri.encode(name, "/")}").apply { requestMethod = "HEAD" }
            val code = c.responseCode
            c.disconnect()
            Log.d("🔎 Fichier déjà transféré « $name » : HTTP $code " +
                (if (code == 200) "→ toujours sur les lunettes" else "→ plus sur les lunettes"))
        } catch (e: Exception) { Log.d("🔎 Test « $name » sur les lunettes : $e") }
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

    private fun download(ctx: Context, net: Network, url: String, fileName: String, index: Int, total: Int): Boolean {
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
            val size = conn.contentLengthLong   // -1 si les lunettes ne l'envoient pas
            var bytes = 0L
            var lastUi = 0L
            var lastPct = -1
            resolver.openOutputStream(uri)!!.use { out ->
                conn.inputStream.use { inp ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = inp.read(buf); if (n < 0) break
                        out.write(buf, 0, n); bytes += n
                        val now = System.currentTimeMillis()
                        if (now - lastUi >= PROGRESS_EVERY_MS) {
                            lastUi = now
                            val frac = if (size > 0) (bytes.toFloat() / size).coerceIn(0f, 1f) else null
                            val pct = frac?.let { (it * 100).toInt() } ?: -1
                            // Le texte (repris dans la notification) ne change qu'avec le pourcentage
                            val status = if (pct != lastPct || pct < 0)
                                "Fichier $index/$total · " + (if (pct >= 0) "$pct %" else "%.1f Mo".format(bytes / 1e6)) + " · $fileName"
                                else null
                            lastPct = pct
                            ui {
                                AppState.syncFileProgress = frac
                                if (status != null) AppState.syncStatus = status
                            }
                        }
                    }
                }
            }
            // Fichier tronqué (Wi-Fi coupé en route) : on ne le garde pas, il sera retenté à la prochaine synchro.
            if (size > 0 && bytes != size) throw java.io.IOException("incomplet : $bytes / $size octets")
            values.clear(); values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            ui { AppState.syncFileProgress = 1f; AppState.mediaVersion++ }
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
