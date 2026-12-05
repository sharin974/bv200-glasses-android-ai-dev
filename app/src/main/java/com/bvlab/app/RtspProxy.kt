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
 */
object RtspProxy {
    private const val GLASSES_PORT = 8554
    private var server: ServerSocket? = null
    @Volatile private var running = false
    private val sockets = mutableListOf<Socket>()
    private val ISO = Charsets.ISO_8859_1

    fun start(network: Network, glassIp: String, port: Int = 8554) {
        stop()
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
            val upstream = up
            thread(isDaemon = true) {
                try {
                    pump(client.getInputStream(), upstream.getOutputStream(), "client→lunettes") { t ->
                        Regex("rtsp://([^/\\s]+)").find(t)?.let { clientHost = it.groupValues[1] }
                        t.replace(Regex("rtsp://[^/\\s]+"), "rtsp://$glassIp:$GLASSES_PORT")
                    }
                } catch (_: Exception) {
                } finally { closeQuietly(upstream); closeQuietly(client) }
            }
            pump(up.getInputStream(), client.getOutputStream(), "lunettes→client") { t ->
                t.replace("rtsp://$glassIp:$GLASSES_PORT", "rtsp://$clientHost")
                    .replace("rtsp://$glassIp/", "rtsp://$clientHost/")
            }
        } catch (e: Exception) {
            if (running) Log.d("Session RTSP terminée : ${e.message}")
        } finally {
            up?.let { closeQuietly(it) }; closeQuietly(client)
        }
    }

    /** Copie un flux RTSP : messages texte (réécrits) et paquets binaires « $ » (copiés tels quels). */
    private fun pump(input: InputStream, output: OutputStream, dir: String, rewrite: (String) -> String) {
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
                val newBody = rewrite(String(body, ISO)).toByteArray(ISO)
                var newHdr = rewrite(headers)
                if (cl > 0) newHdr = newHdr.replace(Regex("(?im)^Content-Length:\\s*\\d+"), "Content-Length: ${newBody.size}")
                Log.d("RTSP $dir : ${headers.lineSequence().first()}")
                out.write(newHdr.toByteArray(ISO)); out.write(newBody)
            }
            if (inp.available() == 0) out.flush()
        }
        out.flush()
    }

    private fun closeQuietly(s: Socket) { try { s.close() } catch (_: Exception) {} }
}
