package com.bvlab.app

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneOffset

/**
 * Santé Connect (remplaçant de Google Fit, intégré à Android 14+) : BV Lab y écrit la fréquence cardiaque
 * de la montre. Google Fit et les autres applis santé la lisent ensuite.
 */
object HealthSync {
    private val HR = HealthPermission.getWritePermission(HeartRateRecord::class)
    private val STEPS = HealthPermission.getWritePermission(StepsRecord::class)
    private val SLEEP = HealthPermission.getWritePermission(SleepSessionRecord::class)
    val permissions = setOf(HR, STEPS, SLEEP)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun available(c: Context) = HealthConnectClient.getSdkStatus(c) == HealthConnectClient.SDK_AVAILABLE

    suspend fun grantedSet(c: Context): Set<String> =
        if (!available(c)) emptySet() else HealthConnectClient.getOrCreate(c).permissionController.getGrantedPermissions()

    suspend fun granted(c: Context): Boolean = grantedSet(c).contains(HR)

    private var lastSteps = -1
    private var lastStepsAt = 0L

    /**
     * Pas du jour (cumul depuis minuit) : un seul enregistrement par jour, remplacé à chaque mise à jour
     * (même identifiant, version = nombre de pas, qui ne fait que monter). Au plus toutes les 5 min.
     */
    fun writeSteps(c: Context, steps: Int) {
        if (!Settings.healthSync(c) || steps <= 0 || steps == lastSteps) return
        val now = System.currentTimeMillis()
        if (steps > lastSteps && lastSteps > 0 && now - lastStepsAt < 5 * 60_000L) return
        lastSteps = steps; lastStepsAt = now
        scope.launch {
            try {
                if (!grantedSet(c).contains(STEPS)) { Log.d("Santé Connect : autorisation « pas » manquante"); return@launch }
                val zone = java.time.ZoneId.systemDefault()
                val day = java.time.LocalDate.now(zone)
                val start = day.atStartOfDay(zone).toInstant()
                val end = Instant.now().coerceAtLeast(start.plusSeconds(60))
                val device = Device(manufacturer = "Blackview", model = Watch.name ?: "Montre", type = Device.TYPE_WATCH)
                val r = StepsRecord(
                    startTime = start, startZoneOffset = zone.rules.getOffset(start),
                    endTime = end, endZoneOffset = zone.rules.getOffset(end), count = steps.toLong(),
                    metadata = Metadata(clientRecordId = "r60-steps-${day.toString().replace("-", "")}", clientRecordVersion = steps.toLong(),
                        device = device, recordingMethod = Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED),
                )
                HealthConnectClient.getOrCreate(c).insertRecords(listOf(r))
                Log.d("Santé Connect : $steps pas enregistrés")
            } catch (e: Exception) { Log.d("Santé Connect (pas) : échec $e") }
        }
    }

    /**
     * Écrit des mesures (instant, bpm). `id` = identifiant stable par mesure : réécrire la même mesure
     * remplace l'ancienne au lieu de la dupliquer.
     */
    fun writeHeartRate(c: Context, samples: List<Triple<Instant, Int, String>>) {
        if (samples.isEmpty() || !Settings.healthSync(c)) return
        scope.launch {
            try {
                if (!granted(c)) { Log.d("Santé Connect : autorisation manquante"); return@launch }
                val device = Device(manufacturer = "Blackview", model = Watch.name ?: "Montre", type = Device.TYPE_WATCH)
                val records = samples.map { (t, bpm, id) ->
                    HeartRateRecord(
                        startTime = t, startZoneOffset = ZoneOffset.systemDefault().rules.getOffset(t),
                        endTime = t.plusSeconds(1), endZoneOffset = ZoneOffset.systemDefault().rules.getOffset(t),
                        samples = listOf(HeartRateRecord.Sample(t, bpm.toLong())),
                        metadata = Metadata(clientRecordId = id, clientRecordVersion = 1, device = device, recordingMethod = Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED),
                    )
                }
                HealthConnectClient.getOrCreate(c).insertRecords(records)
                Log.d("Santé Connect : ${records.size} mesure(s) de FC enregistrée(s)")
            } catch (e: Exception) { Log.d("Santé Connect : échec $e") }
        }
    }

    /** Nuit de sommeil avec ses phases ; un enregistrement par nuit (version = minutes de sommeil). */
    fun writeSleep(c: Context, n: SleepNight) {
        if (!Settings.healthSync(c) || n.segs.isEmpty()) return
        scope.launch {
            try {
                if (!grantedSet(c).contains(SLEEP)) { Log.d("Santé Connect : autorisation « sommeil » manquante"); return@launch }
                val zone = java.time.ZoneId.systemDefault()
                fun inst(t: java.time.LocalDateTime) = t.atZone(zone).toInstant()
                val start = inst(n.start!!); val end = inst(n.end!!)
                val stages = n.segs.map { s ->
                    SleepSessionRecord.Stage(inst(s.start), inst(s.end), when (s.state) {
                        0 -> SleepSessionRecord.STAGE_TYPE_AWAKE; 1 -> SleepSessionRecord.STAGE_TYPE_LIGHT
                        2 -> SleepSessionRecord.STAGE_TYPE_DEEP; else -> SleepSessionRecord.STAGE_TYPE_REM
                    })
                }
                val device = Device(manufacturer = "Blackview", model = Watch.name ?: "Montre", type = Device.TYPE_WATCH)
                val r = SleepSessionRecord(
                    startTime = start, startZoneOffset = zone.rules.getOffset(start),
                    endTime = end, endZoneOffset = zone.rules.getOffset(end), stages = stages,
                    metadata = Metadata(clientRecordId = "r60-sleep-${n.date.toString().replace("-", "")}", clientRecordVersion = n.asleep.toLong(),
                        device = device, recordingMethod = Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED),
                )
                HealthConnectClient.getOrCreate(c).insertRecords(listOf(r))
                Log.d("Santé Connect : nuit de ${n.asleep} min enregistrée")
            } catch (e: Exception) { Log.d("Santé Connect (sommeil) : échec $e") }
        }
    }
}
