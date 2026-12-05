package com.bvlab.app

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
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
    val permissions = setOf(HealthPermission.getWritePermission(HeartRateRecord::class))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun available(c: Context) = HealthConnectClient.getSdkStatus(c) == HealthConnectClient.SDK_AVAILABLE

    suspend fun granted(c: Context): Boolean = available(c) &&
        HealthConnectClient.getOrCreate(c).permissionController.getGrantedPermissions().containsAll(permissions)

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
}
