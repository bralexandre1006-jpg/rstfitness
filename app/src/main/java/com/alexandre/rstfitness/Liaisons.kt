package com.alexandre.rstfitness

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.database.DBHelper
import nodomain.freeyourgadget.gadgetbridge.entities.HealthConnectSyncStateDao
import nodomain.freeyourgadget.gadgetbridge.model.weather.Weather
import nodomain.freeyourgadget.gadgetbridge.util.GBPrefs
import nodomain.freeyourgadget.gadgetbridge.util.healthconnect.HealthConnectPermissionManager
import nodomain.freeyourgadget.gadgetbridge.util.healthconnect.HealthConnectSyncWorker
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/** Focus lit les données dans Santé Connect ; Breezy Weather envoie la météo par diffusion. */
class Liaisons(private val contexte: Context, private val adresse: () -> String?, private val demander: (Set<String>) -> Unit) {
    var focus by mutableStateOf(false); private set
    var meteo by mutableStateOf(true); private set
    var texteFocus by mutableStateOf(""); private set
    var texteMeteo by mutableStateOf(""); private set

    val telephone = Telephone(contexte, adresse)

    private val prefs get() = GBApplication.getPrefs().preferences

    suspend fun relire() {
        telephone.relire()
        meteo = meteoActive(contexte)
        texteMeteo = if (!meteo) "Pas de météo sur la montre" else Weather.getWeatherSpec()?.let {
            listOfNotNull(
                "${(it.currentTemp - 273.15).roundToInt()}°", it.currentCondition?.takeIf(String::isNotBlank)?.lowercase(),
                "reçu ${quand(it.timestamp * 1000L)}",
            ).joinToString(", ")
        } ?: if (installe("org.breezyweather")) "Active RST Fitness dans Breezy Weather, rubrique partage de données" else "Breezy Weather n'est pas installé"

        val dispo = HealthConnectClient.getSdkStatus(contexte) == HealthConnectClient.SDK_AVAILABLE
        focus = dispo && HealthConnectPermissionManager.isHealthConnectEnabled(contexte)
        texteFocus = when {
            !dispo -> "Santé Connect n'est pas disponible"
            !focus -> "Active pour lui envoyer tes pas"
            else -> dernierEnvoi()?.let { "Pas envoyés, à jour ${quand(it)}" } ?: "Premier envoi à la prochaine synchro"
        }
    }

    private suspend fun dernierEnvoi(): Long? = withContext(Dispatchers.IO) {
        runCatching {
            val montre = GBApplication.app().deviceManagerInstance.getDeviceByAddress(adresse() ?: return@runCatching null) ?: return@runCatching null
            GBApplication.acquireDbReadOnly().use { db ->
                val id = DBHelper.findDevice(montre, db.daoSession)?.id ?: return@use null
                db.daoSession.healthConnectSyncStateDao.queryBuilder().where(
                    HealthConnectSyncStateDao.Properties.DeviceId.eq(id),
                    HealthConnectSyncStateDao.Properties.DataType.eq(HealthConnectPermissionManager.HealthConnectDataType.ACTIVITY.name),
                ).unique()?.lastSyncTimestamp?.let { if (it < 100_000_000_000L) it * 1000 else it }
            }
        }.getOrNull()
    }

    private fun quand(t: Long): String {
        val d = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault())
        val h = heure(d.hour * 60 + d.minute)
        return if (d.toLocalDate() == LocalDate.now()) "à $h" else "le ${jourDuMois.format(d)} à $h"
    }

    private fun installe(paquet: String) = runCatching { contexte.packageManager.getPackageInfo(paquet, 0) }.isSuccess

    fun basculerFocus() {
        if (focus) {
            prefs.edit { putBoolean(GBPrefs.HEALTH_CONNECT_ENABLED, false) }
            focus = false
            texteFocus = "Ne reçoit plus tes données"
        } else if (HealthConnectClient.getSdkStatus(contexte) == HealthConnectClient.SDK_AVAILABLE) demander(PERMISSIONS)
    }

    fun permissionsRecues(accordees: Set<String>) {
        val adresse = adresse()?.uppercase()
        val oui = HealthConnectPermissionManager.handlePermissionsResult(contexte, accordees).success && adresse != null
        prefs.edit {
            putBoolean(GBPrefs.HEALTH_CONNECT_ENABLED, oui)
            putBoolean(GBPrefs.HEALTH_CONNECT_SYNC_ON_EVENT, true)
            if (adresse != null) putStringSet(GBPrefs.HEALTH_CONNECT_DEVICE_SELECTION, setOf(adresse))
        }
        focus = oui
        texteFocus = if (oui) "Premier envoi en cours" else "Autorisation refusée dans Santé Connect"
        if (oui) WorkManager.getInstance(contexte).enqueue(OneTimeWorkRequestBuilder<HealthConnectSyncWorker>().build())
    }

    fun basculerMeteo() {
        meteo = !meteo
        contexte.getSharedPreferences("rst", Context.MODE_PRIVATE).edit { putBoolean("meteo", meteo) }
    }

    companion object {
        private val PERMISSIONS = setOf(
            HealthPermission.getWritePermission(StepsRecord::class), HealthPermission.getWritePermission(HeartRateRecord::class),
            HealthPermission.getWritePermission(SleepSessionRecord::class), HealthPermission.getWritePermission(RestingHeartRateRecord::class),
        )

        @JvmStatic
        fun meteoActive(contexte: Context) = contexte.getSharedPreferences("rst", Context.MODE_PRIVATE).getBoolean("meteo", true)

        /** Prévient Focus que Santé Connect contient de nouvelles données. */
        @JvmStatic
        fun prevenirFocus(contexte: Context) =
            contexte.sendBroadcast(Intent("com.alexandre.rstfitness.DONNEES").setPackage("com.alexandre.focus"))
    }
}
