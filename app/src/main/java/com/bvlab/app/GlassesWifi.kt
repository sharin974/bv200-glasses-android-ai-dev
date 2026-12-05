package com.bvlab.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Connexion au hotspot des lunettes via WifiNetworkSpecifier :
 * réseau local à l'appli, la 4G / le Wi-Fi maison restent actifs pour le reste du téléphone.
 */
object GlassesWifi {
    @Volatile var network: Network? = null
    private var callback: ConnectivityManager.NetworkCallback? = null

    fun connect(ctx: Context, ssid: String, pass: String, onOk: (Network) -> Unit, onFail: (String) -> Unit) {
        disconnect(ctx)
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val spec = WifiNetworkSpecifier.Builder().setSsid(ssid).setWpa2Passphrase(pass).build()
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(spec)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) {
                network = n
                Log.d("Wi-Fi lunettes connecté (passerelle : ${gateway(ctx) ?: "?"})")
                ui { onOk(n) }
            }
            override fun onUnavailable() { Log.d("Wi-Fi lunettes indisponible"); ui { onFail("indisponible / refusé") } }
            override fun onLost(n: Network) { if (network == n) network = null; Log.d("Wi-Fi lunettes perdu"); ui { AppState.wifiState = "Perdu" } }
        }
        callback = cb
        Log.d("Connexion au hotspot « $ssid »…")
        cm.requestNetwork(req, cb, 30_000)
    }

    fun disconnect(ctx: Context) {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        callback?.let { try { cm.unregisterNetworkCallback(it) } catch (_: Exception) {} }
        callback = null
        network = null
    }

    /** Adresse des lunettes vue comme passerelle / serveur DHCP de leur hotspot. */
    fun gateway(ctx: Context): String? {
        val n = network ?: return null
        val lp = ctx.getSystemService(ConnectivityManager::class.java).getLinkProperties(n) ?: return null
        if (Build.VERSION.SDK_INT >= 30) lp.dhcpServerAddress?.hostAddress?.let { return it }
        return lp.routes.firstOrNull { it.gateway is Inet4Address && !it.gateway!!.isAnyLocalAddress }?.gateway?.hostAddress
    }

    /** IP du téléphone sur le Wi-Fi maison (pour OBS sur le réseau local). */
    fun phoneLanIp(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && it.name.startsWith("wlan") }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    } catch (_: Exception) { null }
}
