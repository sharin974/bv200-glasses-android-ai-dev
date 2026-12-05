package com.bvlab.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Réveil de la montre (enregistrement de 8 octets). */
data class WatchAlarm(val id: Int, val enabled: Boolean, val type: Int, val hour: Int, val minute: Int, val date: Int, val mask: Int) {
    fun bytes() = byteArrayOf(id.toByte(), (if (enabled) 1 else 0).toByte(), type.toByte(), hour.toByte(), minute.toByte(),
        (date shr 8).toByte(), date.toByte(), mask.toByte())
    val days: String get() = when {
        type == 1 || mask == 127 -> "Tous les jours"
        mask == 0 -> "Une fois"
        mask == 0b0111110 -> "En semaine"
        else -> listOf("D", "L", "Ma", "Me", "J", "V", "S").filterIndexed { i, _ -> mask shr i and 1 == 1 }.joinToString(" ")
    }
    companion object {
        fun parse(p: ByteArray, o: Int, fallbackId: Int) = WatchAlarm(
            (p[o].toInt() and 0xFF).takeIf { it != 0 } ?: fallbackId, p[o + 1].toInt() == 1, p[o + 2].toInt() and 0xFF,
            p[o + 3].toInt() and 0xFF, p[o + 4].toInt() and 0xFF, ((p[o + 5].toInt() and 0xFF) shl 8) or (p[o + 6].toInt() and 0xFF), p[o + 7].toInt() and 0xFF)
    }
}

/**
 * Réglages et fonctions secondaires de la montre MoYoung (voir docs/montre-r60.md) :
 * affichage, rappels, réveils, météo, mesures SpO2 / tension / stress.
 */
object WatchMore {
    private lateinit var ctx: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    fun init(c: Context) { ctx = c.applicationContext }

    // ---------------------------------------------------------------- état lu sur la montre
    var h24 by mutableStateOf<Boolean?>(null)
    var raiseToWake by mutableStateOf<Boolean?>(null)
    var brightness by mutableStateOf<Int?>(null)
    var brightnessMax by mutableStateOf(5)
    var screenOn by mutableStateOf<Int?>(null)          // s
    var vibration by mutableStateOf<Int?>(null)         // 1 faible, 2 moyenne, 3 forte
    var dnd by mutableStateOf<Pair<Int, Int>?>(null)     // minutes du jour début / fin (égales = arrêt)
    var sedentary by mutableStateOf<Boolean?>(null)
    var goal by mutableStateOf<Int?>(null)
    var raisePeriod by mutableStateOf<Pair<Int, Int>?>(null)   // créneau du lever de poignet (min du jour)
    var hand by mutableStateOf<Int?>(null)              // poignet porté : 0 gauche, 1 droit (supposé)
    var screens by mutableStateOf<List<Int>>(emptyList())  // écrans de la montre (6 tension, 7 SpO2, 8 météo…)
    val alarms = mutableStateListOf<WatchAlarm>()
    private var newAlarms = false                        // la montre répond au format « B9 15 »
    var spo2 by mutableStateOf<Int?>(null)
    var bp by mutableStateOf<Pair<Int, Int>?>(null)
    var stress by mutableStateOf<Int?>(null)
    var measuring by mutableStateOf<String?>(null)       // "spo2", "bp", "stress"
    var weather by mutableStateOf<String?>(null)          // résumé de la dernière météo envoyée

    fun queryAll() {
        val s = { c: Int, b: ByteArray -> Watch.send(c, b) }
        s(0x27, ByteArray(0)); s(0x28, ByteArray(0)); s(0x7F, ByteArray(0)); s(0x8D, ByteArray(0))
        s(0xB8, byteArrayOf(1)); s(0x81, ByteArray(0)); s(0x2D, ByteArray(0)); s(0x26, ByteArray(0))
        s(0x25, byteArrayOf(0xFF.toByte())); s(0x24, ByteArray(0)); s(0x82, ByteArray(0)); s(0x21, ByteArray(0)); s(0xB9, byteArrayOf(0x15, 4))
        if (Settings.watchWeather(ctx)) sendWeather()
    }

    /** Trames non traitées par Watch. Renvoie vrai si reconnue. */
    fun onFrame(cmd: Int, p: ByteArray): Boolean {
        fun b(i: Int) = p[i].toInt() and 0xFF
        when (cmd) {
            0x27 -> if (p.isNotEmpty()) h24 = b(0) == 1
            0x28 -> if (p.isNotEmpty()) raiseToWake = b(0) == 1
            0x8F -> if (p.size >= 2) { brightness = b(0); brightnessMax = b(1).coerceIn(1, 10) } else if (p.isNotEmpty()) brightness = b(0)
            0x8D -> if (p.isNotEmpty()) screenOn = b(0)
            0xB8 -> if (p.size >= 2 && b(0) == 1) vibration = b(1)
            0x81 -> if (p.size >= 4) dnd = (b(0) or (b(1) shl 8)) to (b(2) or (b(3) shl 8))
            0x2D -> if (p.isNotEmpty()) sedentary = b(0) == 1
            0x82 -> if (p.size >= 4) { raisePeriod = (b(0) or (b(1) shl 8)) to (b(2) or (b(3) shl 8)); Log.d("⌚ Créneau lever du poignet : ${Proto.hex(p)}") }
            0x24 -> if (p.isNotEmpty()) { hand = b(0); Log.d("⌚ Poignet : ${b(0)}") }
            0x26 -> goal = when {
                p.size == 2 -> b(0) or (b(1) shl 8)
                p.size >= 4 && (b(2) == 0 || b(3) == 0) -> b(0) or (b(1) shl 8) or (b(2) shl 16)
                p.size >= 4 -> (b(1) shl 16) or (b(2) shl 8) or b(3)
                else -> goal
            }
            0x25 -> screens = if (p.isNotEmpty() && b(0) == 0xFF) p.drop(1).map { it.toInt() and 0xFF }.filter { it > 0 } else p.map { it.toInt() and 0xFF }.filter { it > 0 }
            0x21 -> if (!newAlarms && p.size >= 8) { alarms.clear(); alarms.addAll((0 until p.size / 8).map { WatchAlarm.parse(p, it * 8, it) }) }
            0xB9 -> when {
                p.size >= 3 && b(0) == 0x15 -> {
                    newAlarms = true; alarms.clear()
                    alarms.addAll((0 until (p.size - 3) / 8).map { WatchAlarm.parse(p, 3 + it * 8, it) })
                }
                p.size >= 3 && b(0) == 0x11 && b(1) == 0 -> { stress = b(2); if (measuring == "stress") measuring = null }
                else -> return false
            }
            0x6B -> if (p.isNotEmpty()) { val v = b(0); if (v in 70..100) spo2 = v; if (measuring == "spo2") measuring = null }
            0x69 -> if (p.size >= 3) { if (b(1) in 60..250) bp = b(1) to b(2); if (measuring == "bp") measuring = null }
            0x64 -> sendWeather()
            else -> return false
        }
        Log.d("⌚ Réglage 0x%02X lu".format(cmd))
        return true
    }

    // ---------------------------------------------------------------- réglages
    fun setH24(v: Boolean) { Watch.send(0x17, byteArrayOf(if (v) 1 else 0)); h24 = v }
    fun setRaise(v: Boolean) { Watch.send(0x18, byteArrayOf(if (v) 1 else 0)); raiseToWake = v }
    fun setBrightness(v: Int) { Watch.send(0x7F, byteArrayOf(v.toByte())); brightness = v }
    fun setScreenOn(s: Int) { Watch.send(0x7D, byteArrayOf(s.toByte())); screenOn = s }
    fun setVibration(l: Int) { Watch.send(0xB8, byteArrayOf(0, l.toByte())); vibration = l }
    /** Créneau du lever de poignet (minutes du jour). */
    fun changeRaisePeriod(a: Int, z: Int) {
        Watch.send(0x72, byteArrayOf((a / 60).toByte(), (a % 60).toByte(), (z / 60).toByte(), (z % 60).toByte()))
        raisePeriod = a to z
    }
    fun changeHand(v: Int) { Watch.send(0x14, byteArrayOf(v.toByte())); hand = v }
    fun setSedentary(v: Boolean) { Watch.send(0x1D, byteArrayOf(if (v) 1 else 0)); sedentary = v }
    fun setGoal(steps: Int) { Watch.send(0x16, byteArrayOf((steps shr 24).toByte(), (steps shr 16).toByte(), (steps shr 8).toByte(), steps.toByte())); goal = steps }
    /** Ne pas déranger : début / fin en minutes du jour ; null = arrêt. */
    fun changeDnd(range: Pair<Int, Int>?) {
        val (a, z) = range ?: (0 to 0)
        Watch.send(0x71, byteArrayOf((a / 60).toByte(), (a % 60).toByte(), (z / 60).toByte(), (z % 60).toByte()))
        dnd = a to z
    }

    fun setAlarm(a: WatchAlarm) {
        if (newAlarms) Watch.send(0xB9, byteArrayOf(5, 0) + a.bytes()) else Watch.send(0x11, a.bytes())
        val i = alarms.indexOfFirst { it.id == a.id }
        if (i >= 0) alarms[i] = a else alarms.add(a)
    }

    // ---------------------------------------------------------------- mesures
    fun measureSpo2() { measuring = "spo2"; Watch.send(0x6B, byteArrayOf(0)); timeout("spo2") { Watch.send(0x6B, byteArrayOf(0xFF.toByte())) } }
    fun measureBp() { measuring = "bp"; Watch.send(0x69, byteArrayOf(0, 0, 0)); timeout("bp") { Watch.send(0x69, byteArrayOf(-1, -1, -1)) } }
    fun measureStress() { measuring = "stress"; Watch.send(0xB9, byteArrayOf(1, 0, 0)); timeout("stress") { Watch.send(0xB9, byteArrayOf(1, 0, -1)) } }
    private fun timeout(what: String, stop: () -> Unit) {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (measuring == what) { stop(); measuring = null } }, 90_000)
    }

    // ---------------------------------------------------------------- météo (Open-Meteo, sans clé)

    fun hasLocation(c: Context) = c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Code météo WMO → code MoYoung (0 nuageux, 1 brouillard, 2 couvert, 3 pluie, 4 neige, 5 soleil, 6 sable, 7 brume). */
    private fun code(wmo: Int) = when (wmo) {
        0, 1 -> 5; 2 -> 0; 3 -> 2; 45, 48 -> 1
        in 71..77, 85, 86 -> 4
        in 51..67, in 80..82, in 95..99 -> 3
        else -> 0
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun sendWeather() {
        if (!::ctx.isInitialized || !Settings.watchWeather(ctx) || !hasLocation(ctx)) return
        scope.launch {
            try {
                val lm = ctx.getSystemService(LocationManager::class.java)
                val loc = lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
                    ?: run { Log.d("⌚ Météo : position inconnue"); return@launch }
                val url = "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f".format(Locale.US, loc.latitude, loc.longitude) +
                    "&current=temperature_2m,weather_code&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset&timezone=auto&forecast_days=7"
                val c = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 10_000; readTimeout = 15_000 }
                val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                val cur = j.getJSONObject("current"); val d = j.getJSONObject("daily")
                val temp = Math.round(cur.getDouble("temperature_2m")).toInt()
                val id = code(cur.getInt("weather_code"))
                fun hm(s: String) = s.substringAfter('T').split(":").let { it[0].toInt() to it[1].toInt() }
                val (srH, srM) = hm(d.getJSONArray("sunrise").getString(0)); val (ssH, ssM) = hm(d.getJSONArray("sunset").getString(0))
                val city = runCatching {
                    @Suppress("DEPRECATION") Geocoder(ctx, Locale.getDefault()).getFromLocation(loc.latitude, loc.longitude, 1)
                        ?.firstOrNull()?.let { it.locality ?: it.subAdminArea }
                }.getOrNull().orEmpty()
                var cityS = city; while (cityS.toByteArray(Charsets.UTF_8).size > 25) cityS = cityS.dropLast(1)
                val cityB = cityS.toByteArray(Charsets.UTF_8)
                Watch.send(0xB5, byteArrayOf(0, id.toByte(), temp.toByte(), 0, 0, srH.toByte(), srM.toByte(), ssH.toByte(), ssM.toByte()) + cityB)
                val fut = ByteArray(21)
                for (i in 0 until 7) {
                    fut[3 * i] = code(d.getJSONArray("weather_code").getInt(i)).toByte()
                    fut[3 * i + 1] = Math.round(d.getJSONArray("temperature_2m_min").getDouble(i)).toInt().toByte()
                    fut[3 * i + 2] = Math.round(d.getJSONArray("temperature_2m_max").getDouble(i)).toInt().toByte()
                }
                Watch.send(0x42, fut)
                weather = "$temp${' '}°C${if (city.isNotEmpty()) " · $city" else ""}"
                Log.d("⌚ Météo envoyée : $weather (code $id)")
            } catch (e: Exception) { Log.d("⌚ Météo : échec $e") }
        }
    }
}
