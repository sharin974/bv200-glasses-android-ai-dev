package com.bvlab.app

import android.net.Network
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Relais RTSP : le téléphone écoute sur :8554 et relaie vers rtsp://<lunettes>:8554/ch0
 * en passant par le réseau Wi-Fi des lunettes.
 *
 *  - lecteur intégré : rtsp://127.0.0.1:8554/ch0
 *  - PC en USB       : adb forward tcp:8554 tcp:8554  puis rtsp://127.0.0.1:8554/ch0
 *  - PC sur le LAN   : rtsp://<ip du téléphone>:8554/ch0
 *
 * Le client doit utiliser RTSP sur TCP (interleaved), comme l'appli officielle (--rtsp-tcp).
 *
 * Correctif SDP : les lunettes (serveur « AW RTSP Streaming ») n'annoncent ni `sprop-parameter-sets`
 * (SPS/PPS H.264) ni `config` AAC dans leur SDP ; ils ne sont envoyés que dans le flux. FFmpeg/OBS/VLC
 * s'en accommodent, mais Media3 (lecteur intégré) refuse le flux. Le relais ouvre donc une courte
 * session de sondage pour lire SPS/PPS dans le flux et les injecte dans le SDP. La piste audio
 * (AAC 8 kHz sans config) est retirée pour le lecteur intégré uniquement.
 */
object RtspProxy {
    private const val GLASSES_PORT = 8554
    private var server: ServerSocket? = null
    @Volatile private var running = false
    private val sockets = mutableListOf<Socket>()
    private val ISO = Charsets.ISO_8859_1
    /** SPS / PPS lus dans le flux des lunettes (remis à zéro à chaque démarrage du live). */
    @Volatile private var paramSets: Pair<ByteArray, ByteArray>? = null

    fun start(network: Network, glassIp: String, port: Int = 8554) {
        stop()
        paramSets = null
        running = true
        thread(name = "rtsp-accept", isDaemon = true) {
            try {
                val ss = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
                server = ss
                Log.d("Relais RTSP en écoute sur :$port → $glassIp:$GLASSES_PORT")
                while (running) {
                    val client = ss.accept()
                    handle(client, network, glassIp, port)
                }
            } catch (e: Exception) {
                if (running) Log.d("Relais RTSP arrêté : $e")
            }
        }
    }

    fun stop() {
        running = false
        try { server?.close() } catch (_: Exception) {}
        server = null
        synchronized(sockets) { sockets.forEach { closeQuietly(it) }; sockets.clear() }
    }

    private fun handle(client: Socket, network: Network, glassIp: String, port: Int) = thread(isDaemon = true) {
        var up: Socket? = null
        try {
            up = network.socketFactory.createSocket(glassIp, GLASSES_PORT)
            up.tcpNoDelay = true; client.tcpNoDelay = true
            synchronized(sockets) { sockets += client; sockets += up }
            Log.d("Client RTSP : ${client.inetAddress.hostAddress}")
            var clientHost = "127.0.0.1:$port"
            var isMedia3 = false
            val upstream = up
            thread(isDaemon = true) {
                try {
                    pump(client.getInputStream(), upstream.getOutputStream(), "client→lunettes", rewrite = { t ->
                        Regex("rtsp://([^/\\s]+)").find(t)?.let { clientHost = it.groupValues[1] }
                        if (t.contains("AndroidXMedia3")) isMedia3 = true
                        t.replace(Regex("rtsp://[^/\\s]+"), "rtsp://$glassIp:$GLASSES_PORT")
                    })
                } catch (_: Exception) {
                } finally { closeQuietly(upstream); closeQuietly(client) }
            }
            pump(up.getInputStream(), client.getOutputStream(), "lunettes→client", { t ->
                t.replace("rtsp://$glassIp:$GLASSES_PORT", "rtsp://$clientHost")
                    .replace("rtsp://$glassIp/", "rtsp://$clientHost/")
            }, sdpFix = { sdp -> fixSdp(sdp, network, glassIp, dropAudio = isMedia3) })
        } catch (e: Exception) {
            if (running) Log.d("Session RTSP terminée : ${e.message}")
        } finally {
            up?.let { closeQuietly(it) }; closeQuietly(client)
        }
    }

    /** Copie un flux RTSP : messages texte (réécrits) et paquets binaires « $ » (copiés tels quels). */
    private fun pump(
        input: InputStream, output: OutputStream, dir: String,
        rewrite: (String) -> String, sdpFix: ((String) -> String)? = null,
    ) {
        val inp = DataInputStream(BufferedInputStream(input, 64 * 1024))
        val out = BufferedOutputStream(output, 64 * 1024)
        while (true) {
            val first = inp.read()
            if (first < 0) break
            if (first == 0x24) { // '$' : RTP/RTCP entrelacé
                val ch = inp.readUnsignedByte()
                val len = inp.readUnsignedShort()
                val buf = ByteArray(len); inp.readFully(buf)
                out.write(0x24); out.write(ch); out.write(len shr 8); out.write(len and 0xFF); out.write(buf)
            } else {
                val hdr = ByteArrayOutputStream(); hdr.write(first)
                var last = first
                while (true) {
                    val b = inp.read(); if (b < 0) return
                    hdr.write(b)
                    last = (last shl 8) or b
                    if (last == 0x0D0A0D0A) break
                }
                val headers = hdr.toString("ISO-8859-1")
                val cl = Regex("(?im)^Content-Length:\\s*(\\d+)").find(headers)?.groupValues?.get(1)?.toInt() ?: 0
                val body = ByteArray(cl).also { inp.readFully(it) }
                var bodyText = rewrite(String(body, ISO))
                if (sdpFix != null && headers.contains("application/sdp", ignoreCase = true)) {
                    bodyText = try { sdpFix(bodyText) } catch (e: Exception) { Log.d("Correctif SDP échoué : $e"); bodyText }
                }
                val newBody = bodyText.toByteArray(ISO)
                var newHdr = rewrite(headers)
                if (cl > 0) newHdr = newHdr.replace(Regex("(?im)^Content-Length:\\s*\\d+"), "Content-Length: ${newBody.size}")
                Log.d("RTSP $dir : ${headers.lineSequence().first()}")
                out.write(newHdr.toByteArray(ISO)); out.write(newBody)
            }
            if (inp.available() == 0) out.flush()
        }
        out.flush()
    }

    // ---------------------------------------------------------------- correctif SDP

    private fun fixSdp(sdp: String, network: Network, glassIp: String, dropAudio: Boolean): String {
        val lines = sdp.split("\r\n", "\n").filter { it.isNotEmpty() }
        // Découpe en sections : session, puis une par « m= »
        val sections = mutableListOf(mutableListOf<String>())
        for (l in lines) { if (l.startsWith("m=")) sections += mutableListOf<String>(); sections.last() += l }
        val out = mutableListOf<String>()
        for (sec in sections) {
            val m = sec.firstOrNull() ?: continue
            if (dropAudio && m.startsWith("m=audio")) { Log.d("SDP : piste audio retirée pour le lecteur intégré"); continue }
            val h264 = sec.firstNotNullOfOrNull { Regex("^a=rtpmap:(\\d+) H264/", RegexOption.IGNORE_CASE).find(it) }
            if (m.startsWith("m=video") && h264 != null && sec.none { it.contains("sprop-parameter-sets") }) {
                val pt = h264.groupValues[1]
                val ps = paramSets ?: probeParamSets(network, glassIp)?.also { paramSets = it }
                if (ps != null) {
                    val (sps, pps) = ps
                    val old = sec.firstOrNull { it.startsWith("a=fmtp:$pt ") }?.substringAfter(' ')?.trim()?.trimEnd(';')
                    val b64 = { b: ByteArray -> android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP) }
                    val fmtp = listOfNotNull(
                        old?.takeIf { it.isNotEmpty() },
                        "packetization-mode=1".takeIf { old?.contains("packetization-mode") != true },
                        "profile-level-id=%02X%02X%02X".format(sps[1], sps[2], sps[3]).takeIf { old?.contains("profile-level-id") != true },
                        "sprop-parameter-sets=${b64(sps)},${b64(pps)}",
                    ).joinToString(";")
                    sec.removeAll { it.startsWith("a=fmtp:$pt ") }
                    sec.add(sec.indexOfFirst { it.startsWith("a=rtpmap:$pt ") } + 1, "a=fmtp:$pt $fmtp")
                    Log.d("SDP : SPS/PPS injectés (profile-level-id %02X%02X%02X)".format(sps[1], sps[2], sps[3]))
                } else Log.d("⚠ SDP : SPS/PPS introuvables dans le flux, le lecteur intégré risque d'échouer")
            }
            out += sec
        }
        return out.joinToString("\r\n", postfix = "\r\n")
    }

    /** Ouvre une session RTSP courte sur la piste vidéo et récupère SPS/PPS dans les paquets RTP. */
    private fun probeParamSets(network: Network, glassIp: String): Pair<ByteArray, ByteArray>? {
        val base = "rtsp://$glassIp:$GLASSES_PORT/ch0"
        val t0 = System.currentTimeMillis()
        var sock: Socket? = null
        try {
            sock = network.socketFactory.createSocket(glassIp, GLASSES_PORT).apply { soTimeout = 4_000 }
            val inp = DataInputStream(BufferedInputStream(sock.getInputStream()))
            val out = sock.getOutputStream()
            fun request(r: String): String {
                out.write(r.toByteArray(ISO)); out.flush()
                while (true) { val msg = readMessage(inp); if (msg != null) return msg }
            }
            val setup = request("SETUP $base/track1 RTSP/1.0\r\nCSeq: 1\r\nTransport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n\r\n")
            val session = Regex("(?im)^Session:\\s*([^;\\r\\n]+)").find(setup)?.groupValues?.get(1)?.trim()
                ?: run { Log.d("Sondage RTSP : pas de Session (${setup.lineSequence().first()})"); return null }
            out.write("PLAY $base/ RTSP/1.0\r\nCSeq: 2\r\nSession: $session\r\nRange: npt=0.000-\r\n\r\n".toByteArray(ISO)); out.flush()
            var sps: ByteArray? = null; var pps: ByteArray? = null
            fun nal(n: ByteArray) {
                if (n.isEmpty()) return
                when (n[0].toInt() and 0x1F) { 7 -> if (sps == null) sps = n; 8 -> if (pps == null) pps = n }
            }
            while ((sps == null || pps == null) && System.currentTimeMillis() - t0 < 6_000) {
                val first = inp.read(); if (first < 0) break
                if (first != 0x24) { readMessage(inp, first); continue }
                val ch = inp.readUnsignedByte(); val len = inp.readUnsignedShort()
                val pkt = ByteArray(len); inp.readFully(pkt)
                if (ch != 0 || len < 13) continue
                var off = 12 + (pkt[0].toInt() and 0x0F) * 4
                if (pkt[0].toInt() and 0x10 != 0 && off + 4 <= len) off += 4 + (((pkt[off + 2].toInt() and 0xFF) shl 8) or (pkt[off + 3].toInt() and 0xFF)) * 4
                if (off >= len) continue
                val payload = pkt.copyOfRange(off, len)
                when (payload[0].toInt() and 0x1F) {
                    24 -> { // STAP-A
                        var i = 1
                        while (i + 2 <= payload.size) {
                            val sz = ((payload[i].toInt() and 0xFF) shl 8) or (payload[i + 1].toInt() and 0xFF); i += 2
                            if (i + sz > payload.size) break
                            nal(payload.copyOfRange(i, i + sz)); i += sz
                        }
                    }
                    in 1..23 -> nal(payload)
                }
            }
            try { out.write("TEARDOWN $base/ RTSP/1.0\r\nCSeq: 3\r\nSession: $session\r\n\r\n".toByteArray(ISO)); out.flush() } catch (_: Exception) {}
            val s = sps; val p = pps
            Log.d("Sondage RTSP : SPS ${if (s != null) "OK" else "absent"}, PPS ${if (p != null) "OK" else "absent"} (${System.currentTimeMillis() - t0} ms)")
            return if (s != null && p != null) s to p else null
        } catch (e: Exception) {
            Log.d("Sondage RTSP échoué : $e")
            return null
        } finally { sock?.let { closeQuietly(it) } }
    }

    /** Lit un message RTSP texte (en-têtes + corps). Renvoie null si c'est un paquet « $ » (ignoré). */
    private fun readMessage(inp: DataInputStream, firstByte: Int = inp.read()): String? {
        if (firstByte < 0) throw java.io.EOFException()
        if (firstByte == 0x24) { inp.readUnsignedByte(); inp.readFully(ByteArray(inp.readUnsignedShort())); return null }
        val hdr = ByteArrayOutputStream(); hdr.write(firstByte)
        var last = firstByte
        while (last != 0x0D0A0D0A) { val b = inp.read(); if (b < 0) throw java.io.EOFException(); hdr.write(b); last = (last shl 8) or b }
        val h = hdr.toString("ISO-8859-1")
        val cl = Regex("(?im)^Content-Length:\\s*(\\d+)").find(h)?.groupValues?.get(1)?.toInt() ?: 0
        if (cl > 0) inp.readFully(ByteArray(cl))
        return h
    }

    private fun closeQuietly(s: Socket) { try { s.close() } catch (_: Exception) {} }
}
