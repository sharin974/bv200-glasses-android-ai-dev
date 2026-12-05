package com.bvlab.app

import java.util.UUID

/**
 * Protocole BLE des lunettes (plateforme HeyCyan / GlassStudio), retrouvé
 * dans l'APK com.glasssutdio.wear. À valider sur les vraies lunettes.
 *
 * Trame : BC | cmd | longueur (u16 LE) | CRC16-MODBUS du contenu (u16 LE) | contenu
 * (sans contenu : longueur = 0 et CRC = FF FF)
 */
object Proto {
    val SERVICE: UUID = UUID.fromString("de5bf728-d711-4e47-af26-65e3012a5dc7")
    val NOTIFY: UUID = UUID.fromString("de5bf729-d711-4e47-af26-65e3012a5dc7")
    val WRITE: UUID = UUID.fromString("de5bf72a-d711-4e47-af26-65e3012a5dc7")

    // Second service type "UART" (protocole court 16 octets) — on l'écoute juste pour le journal
    val UART_SERVICE: UUID = UUID.fromString("6e40fff0-b5a3-f393-e0a9-e50e24dcca9e")
    val UART_NOTIFY: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
    val UART_WRITE: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")

    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val CMD_GLASSES = 0x41   // commandes appareil (photo, vidéo, Wi-Fi, live…)
    const val CMD_SYNC = 0x42      // envoyé par l'appli officielle (contenu 00 00)
    const val CMD_NOTIFY = 0x73    // notifications envoyées par les lunettes
    const val CMD_VOICE = 0x59     // micro (bouton IA) : 1 trame = 1 paquet Opus 16 kHz mono 20 ms

    // Contenus connus pour CMD_GLASSES
    val PHOTO = byteArrayOf(2, 1, 1)
    val VIDEO_START = byteArrayOf(2, 1, 2)
    val WIFI_P2P = byteArrayOf(2, 1, 4, 1)
    val WIFI_HOTSPOT = byteArrayOf(2, 1, 4, 2)
    val LIVE_P2P = byteArrayOf(2, 1, 20, 1)
    val LIVE_HOTSPOT = byteArrayOf(2, 1, 20, 2)
    val LIVE_STOP = byteArrayOf(2, 1, 21, 1)

    /** Requêtes envoyées par l'écran "Réglages d'enregistrement" de l'appli officielle. */
    val READ_SETTINGS = listOf(
        byteArrayOf(1, 2), byteArrayOf(1, 6),
        byteArrayOf(1, 8, 1), byteArrayOf(1, 8, 2), byteArrayOf(1, 8, 4), byteArrayOf(1, 8, 7),
    )

    const val HOTSPOT_PASSWORD = "123456789"

    fun crc16(data: ByteArray): Int {
        if (data.isEmpty()) return 0xFFFF
        var crc = 0xFFFF
        for (b in data) {
            crc = crc xor (b.toInt() and 0xFF)
            repeat(8) {
                crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1
            }
        }
        return crc and 0xFFFF
    }

    fun frame(cmd: Int, payload: ByteArray?): ByteArray {
        val p = payload ?: ByteArray(0)
        val out = ByteArray(p.size + 6)
        out[0] = 0xBC.toByte()
        out[1] = cmd.toByte()
        if (p.isEmpty()) {
            out[4] = 0xFF.toByte(); out[5] = 0xFF.toByte()
        } else {
            out[2] = (p.size and 0xFF).toByte(); out[3] = ((p.size shr 8) and 0xFF).toByte()
            val crc = crc16(p)
            out[4] = (crc and 0xFF).toByte(); out[5] = ((crc shr 8) and 0xFF).toByte()
            System.arraycopy(p, 0, out, 6, p.size)
        }
        return out
    }

    /** SSID du hotspot, reconstruit comme dans l'appli officielle : <nom>_<MAC sans ":"> */
    fun hotspotSsid(deviceName: String?, address: String): String {
        var name = deviceName ?: "Glasses"
        val mac = address.replace(":", "")
        if (name.contains("_")) {
            val parts = name.split("_").take(6)
            if (parts.last().equals(mac.takeLast(4), ignoreCase = true)) {
                name = if (parts.size > 2) parts.dropLast(1).joinToString("_") else parts[0]
            }
        }
        if (name.length > 20) name = name.substring(0, 20)
        return name + "_" + mac
    }

    fun describe(f: Frame): String {
        val p = f.payload
        val head = if (f.cmd < 0) "[${f.src}] brut" else "[${f.src}] 0x%02X".format(f.cmd)
        val base = "$head len=${p.size} : ${hex(if (f.cmd < 0) f.raw else p)}"
        val extra = when {
            f.cmd == CMD_NOTIFY && p.isNotEmpty() -> when (u8(p, 0)) {
                1 -> if (p.size >= 8) "→ MÉDIAS : photos=${u16(p, 1)} vidéos=${u16(p, 3)} audios=${u16(p, 5)} type=${u8(p, 7)}" else "→ médias"
                // Observé : 05 5E 00 puis 05 5D 00, 05 5C 00… → payload[1] = batterie en %
                5 -> "→ batterie ${if (p.size > 1) u8(p, 1) else -1} % · charge : ${if (p.size > 2 && u8(p, 2) == 1) "OUI" else "non"}"
                2 -> "→ double appui bas : reconnaissance d'image IA ?"
                3 -> "→ début capture voix (bouton IA)"
                10 -> "→ fin capture voix"
                18 -> if (p.size >= 5) "→ volume média ${u8(p, 4)}/${u8(p, 3)}" else "→ volumes"
                8 -> if (p.size >= 5) "→ IP lunettes : ${u8(p, 1)}.${u8(p, 2)}.${u8(p, 3)}.${u8(p, 4)}" else "→ IP"
                9 -> if (p.size >= 3) "→ ERREUR lunettes : ${u8(p, 1)} / ${u8(p, 2)}" else "→ erreur"
                // Toutes les ~3 s, monte de 43 à 54 quand le Wi-Fi est actif → température (°C) ? À confirmer.
                11 -> "→ événement 11 : ${u8(p, 1)} (température °C ?)"
                else -> "→ notification type ${u8(p, 0)} (inconnue, à noter !)"
            }
            f.cmd == CMD_GLASSES && wifiCredentials(p) != null ->
                wifiCredentials(p)!!.let { (s, pw) -> "→ Wi-Fi lunettes ouvert : SSID « $s » · mot de passe « $pw »" }
            f.cmd == CMD_GLASSES && p.size >= 4 ->
                "→ réponse type=${u8(p, 1)} sous-cmd=${u8(p, 2)} code=${u8(p, 3)} état=${if (p.size > 4) u8(p, 4) else -1}"
            else -> ""
        }
        return if (extra.isEmpty()) base else "$base  $extra"
    }

    /**
     * Réponse 0x41 à l'ouverture du Wi-Fi (hotspot `02 01 04 xx` ou live `02 01 14 xx`), observée :
     * `02 01 04 01` | long. SSID u16 | long. mot de passe u16 | SSID | mot de passe.
     */
    fun wifiCredentials(p: ByteArray): Pair<String, String>? {
        if (p.size < 8 || u8(p, 0) != 2 || u8(p, 1) != 1 || (u8(p, 2) != 4 && u8(p, 2) != 20)) return null
        val sl = u16(p, 4); val pl = u16(p, 6)
        if (sl == 0 || 8 + sl + pl != p.size) return null
        return String(p, 8, sl, Charsets.UTF_8) to String(p, 8 + sl, pl, Charsets.UTF_8)
    }

    fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF
    fun u16(b: ByteArray, i: Int) = u8(b, i) or (u8(b, i + 1) shl 8)

    fun hex(b: ByteArray): String = b.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

    fun parseHex(s: String): ByteArray {
        val clean = s.replace(Regex("[^0-9A-Fa-f]"), "")
        require(clean.length % 2 == 0) { "Nombre de caractères hexa impair" }
        return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}

class Frame(val cmd: Int, val payload: ByteArray, val raw: ByteArray, val src: String)

/** Reconstitue les trames BC… qui peuvent arriver en plusieurs notifications. */
class FrameAssembler(private val src: String) {
    private var buf = ByteArray(0)

    fun feed(chunk: ByteArray): List<Frame> {
        buf += chunk
        val out = mutableListOf<Frame>()
        while (buf.isNotEmpty()) {
            if (buf[0] != 0xBC.toByte()) {
                out += Frame(-1, buf, buf, src); buf = ByteArray(0); break
            }
            if (buf.size < 6) break
            val len = Proto.u16(buf, 2)
            if (len > 8192) { out += Frame(-1, buf, buf, src); buf = ByteArray(0); break }
            val total = 6 + len
            if (buf.size < total) break
            out += Frame(Proto.u8(buf, 1), buf.copyOfRange(6, total), buf.copyOfRange(0, total), src)
            buf = buf.copyOfRange(total, buf.size)
        }
        return out
    }

    fun reset() { buf = ByteArray(0) }
}
