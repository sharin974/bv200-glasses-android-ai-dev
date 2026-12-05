package com.bvlab.app

/**
 * Cadran personnalisable de la montre MoYoung (lecture 0x39 / écriture 0x38, voir docs/montre-r60.md).
 * 37 octets : position de l'heure | info au-dessus | info en dessous | couleur RGB565 (gros-boutiste) |
 * MD5 du fond (32 chiffres hexa, un par octet, 00 = fond d'origine) ; puis, en lecture seulement,
 * la taille de l'écran et le format d'image attendu.
 */
data class FaceLayout(
    val timePosition: Int,     // 0 haut, 1 bas
    val top: Int,              // infos : 0 rien, 1 date, 2 sommeil, 3 FC, 4 pas
    val bottom: Int,
    val color565: Int,
    val md5: String,           // 32 caractères hexa ; que des 0 = fond d'origine
    val width: Int = 240,
    val height: Int = 240,
    val thumbWidth: Int = 0,
    val thumbHeight: Int = 0,
    val compression: Int = 0xFF,   // 0 LZO, 1 dédoublonnage RGB, 2 RGB par ligne, 3 Bluetrum, 4 RTK 8773, 5 Jieli, FE Sifli, FF brut
) {
    fun toBytes(): ByteArray {
        val c = if (color565 == 0x0821) 0x0822 else color565
        val b = ByteArray(37)
        b[0] = timePosition.toByte(); b[1] = top.toByte(); b[2] = bottom.toByte()
        b[3] = (c shr 8).toByte(); b[4] = c.toByte()
        val h = md5.padEnd(32, '0')
        for (i in 0 until 32) b[5 + i] = Character.digit(h[i], 16).coerceAtLeast(0).toByte()
        return b
    }

    val defaultBackground get() = md5.all { it == '0' }

    /** Couleur en ARGB (affichage dans l'appli). */
    val argb: Int get() {
        val r = (color565 shr 11) and 0x1F; val g = (color565 shr 5) and 0x3F; val bl = color565 and 0x1F
        return (0xFF shl 24) or ((r * 255 / 31) shl 16) or ((g * 255 / 63) shl 8) or (bl * 255 / 31)
    }

    val compressionName get() = when (compression) {
        0 -> "LZO"; 1 -> "RGB dédoublonné"; 2 -> "RGB par ligne"; 3 -> "Bluetrum"; 4 -> "RTK 8773"
        5 -> "Jieli"; 0xFE -> "Sifli"; 0xFF -> "brut"; else -> "inconnu ($compression)"
    }

    companion object {
        const val ZERO_MD5 = "00000000000000000000000000000000"
        val CONTENTS = listOf(0 to "Rien", 1 to "Date", 3 to "Cardio", 4 to "Pas", 2 to "Sommeil")
        /** Palette de l'appli officielle (RGB565). */
        val PALETTE = listOf(0xFFFF, 0x0000, 0xFEC3, 0xFC49, 0xF800, 0xFDDC, 0x001F, 0x3C53, 0x07E0)

        fun rgb565(argb: Int): Int {
            val r = (argb shr 16) and 0xFF; val g = (argb shr 8) and 0xFF; val b = argb and 0xFF
            return ((r shr 3) shl 11) or ((g shr 2) shl 5) or (b shr 3)
        }

        private fun be16(p: ByteArray, o: Int) = ((p[o].toInt() and 0xFF) shl 8) or (p[o + 1].toInt() and 0xFF)

        fun parse(p: ByteArray): FaceLayout? {
            if (p.size < 37) return null
            val md5 = (5 until 37).joinToString("") { Integer.toHexString(p[it].toInt() and 0x0F) }
            val base = FaceLayout(p[0].toInt() and 0xFF, p[1].toInt() and 0xFF, p[2].toInt() and 0xFF, be16(p, 3), md5)
            return when (p.size - 37) {
                4 -> base.copy(width = be16(p, 37), height = be16(p, 37), thumbWidth = be16(p, 39), thumbHeight = be16(p, 39), compression = 0)
                9 -> base.copy(width = be16(p, 37), thumbWidth = be16(p, 39), height = be16(p, 41), thumbHeight = be16(p, 43), compression = p[45].toInt() and 0xFF)
                else -> base
            }
        }
    }
}
