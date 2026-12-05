package com.bvlab.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context

/**
 * Reconnexion du Bluetooth « classique » (appels A2DP/HFP) des lunettes côté téléphone, après
 * `0x49 02 01`. Comme l'appli officielle : `connect(device)` caché sur les profils A2DP et casque
 * (peut être refusé selon la version d'Android), puis `fetchUuidsWithSdp()` (API publique) qui
 * ouvre une liaison et pousse souvent Android à reconnecter les profils.
 */
@SuppressLint("MissingPermission")
object ClassicAudio {

    fun isConnected(ctx: Context, address: String): Boolean = try {
        val dev = adapter(ctx)?.getRemoteDevice(address)
        dev != null && BluetoothDevice::class.java.getMethod("isConnected").invoke(dev) as Boolean
    } catch (_: Exception) { false }

    fun reconnect(ctx: Context, address: String) {
        val ad = adapter(ctx) ?: return
        val dev = ad.getRemoteDevice(address)
        if (dev.bondState != BluetoothDevice.BOND_BONDED) {
            Log.d("Audio : lunettes non appairées en Bluetooth classique (à faire dans les réglages Android)")
            return
        }
        for (profile in listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)) {
            ad.getProfileProxy(ctx, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                    val name = if (p == BluetoothProfile.A2DP) "musique (A2DP)" else "appels (HFP)"
                    try {
                        if (proxy.getConnectionState(dev) == BluetoothProfile.STATE_CONNECTED) {
                            Log.d("Audio $name : déjà connecté")
                        } else {
                            val ok = proxy.javaClass.getMethod("connect", BluetoothDevice::class.java).invoke(proxy, dev)
                            Log.d("Audio $name : connexion demandée ($ok)")
                        }
                    } catch (e: Exception) {
                        Log.d("Audio $name : connexion directe refusée par Android (${(e.cause ?: e).javaClass.simpleName})")
                    } finally { ad.closeProfileProxy(p, proxy) }
                }
                override fun onServiceDisconnected(p: Int) {}
            }, profile)
        }
        // Repli (API publique) : une requête SDP ouvre une liaison classique avec les lunettes.
        try { Log.d("Audio : requête SDP (${dev.fetchUuidsWithSdp()})") } catch (e: Exception) { Log.d("Audio : SDP impossible ($e)") }
    }

    private fun adapter(ctx: Context) = ctx.getSystemService(BluetoothManager::class.java)?.adapter
}
