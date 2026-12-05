package com.bvlab.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/** Fond d'écran du cadran : recadrage à la taille de l'écran de la montre et encodage au format qu'elle annonce. */
object FaceImage {

    /** Charge une image et la recadre au centre aux dimensions demandées. */
    fun load(c: Context, uri: Uri, w: Int, h: Int): Bitmap? {
        val src = c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return null
        return crop(src, w, h)
    }

    fun crop(src: Bitmap, w: Int, h: Int): Bitmap {
        val scale = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val m = Matrix().apply { postScale(scale, scale); postTranslate((w - src.width * scale) / 2f, (h - src.height * scale) / 2f) }
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** MD5 (32 caractères hexa) d'un PNG de l'image, comme l'appli officielle. */
    fun md5(b: Bitmap): String {
        val png = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        return MessageDigest.getInstance("MD5").digest(png).joinToString("") { "%02x".format(it) }
    }

    /** Encode le fond (+ vignette si la montre en veut une) ; null si le format n'est pas encore pris en charge. */
    fun encode(bg: Bitmap, l: FaceLayout): ByteArray? {
        val imgs = buildList {
            add(bg)
            if (l.thumbWidth > 0 && l.thumbHeight > 0) add(Bitmap.createScaledBitmap(bg, l.thumbWidth, l.thumbHeight, true))
        }
        return when (l.compression) {
            0xFF -> imgs.fold(ByteArray(0)) { a, b -> a + rgb565(b, bigEndian = true) }
            4 -> imgs.fold(ByteArray(0)) { a, b ->
                val head = byteArrayOf(0, 0, b.width.toByte(), (b.width shr 8).toByte(), b.height.toByte(), (b.height shr 8).toByte(), 0, 0)
                a + head + rgb565(b, bigEndian = false)
            }
            2 -> imgs.fold(ByteArray(0)) { a, b -> a + rgbLine(b) }
            else -> null
        }
    }

    private fun px565(argb: Int) = FaceLayout.rgb565(argb)

    fun rgb565(b: Bitmap, bigEndian: Boolean): ByteArray {
        val w = b.width; val h = b.height
        val px = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
        val out = ByteArray(w * h * 2)
        for (i in px.indices) {
            val c = px565(px[i])
            if (bigEndian) { out[2 * i] = (c shr 8).toByte(); out[2 * i + 1] = c.toByte() }
            else { out[2 * i] = c.toByte(); out[2 * i + 1] = (c shr 8).toByte() }
        }
        return out
    }

    /**
     * « RGB par ligne » : `08 21`, longueur en octets de chaque ligne (u16 BE), puis des paires
     * [couleur u16 BE, répétitions u8]. Brut gros-boutiste si ce n'est pas plus petit.
     */
    fun rgbLine(b: Bitmap): ByteArray {
        val w = b.width; val h = b.height
        val px = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
        val rows = ArrayList<ByteArray>(h)
        for (y in 0 until h) {
            val r = ByteArrayOutputStream()
            var x = 0
            while (x < w) {
                val c = px565(px[y * w + x]); var n = 1
                while (x + n < w && n < 255 && px565(px[y * w + x + n]) == c) n++
                r.write(c shr 8); r.write(c and 0xFF); r.write(n)
                x += n
            }
            rows.add(r.toByteArray())
        }
        val total = 2 + 2 * h + rows.sumOf { it.size }
        if (w < 30 || total > 0xFFFF || total >= w * h * 2) return rgb565(b, bigEndian = true)
        val out = ByteArrayOutputStream()
        out.write(0x08); out.write(0x21)
        rows.forEach { out.write(it.size shr 8); out.write(it.size and 0xFF) }
        rows.forEach { out.write(it) }
        return out.toByteArray()
    }
}
