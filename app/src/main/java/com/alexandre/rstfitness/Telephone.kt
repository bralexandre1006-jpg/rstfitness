package com.alexandre.rstfitness

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.activities.PermissionsActivity
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst
import nodomain.freeyourgadget.gadgetbridge.activities.notifications.apps.NotificationAppListActivity
import nodomain.freeyourgadget.gadgetbridge.externalevents.NotificationListener
import nodomain.freeyourgadget.gadgetbridge.util.AutoStartUtils
import nodomain.freeyourgadget.gadgetbridge.util.PermissionsUtils

/** Notifications envoyées à la montre et connexion au démarrage du téléphone. */
class Telephone(private val contexte: Context, private val adresse: () -> String?) {
    enum class Demarrage { Pret, SansDemarrage, SansArrierePlan }

    var acces by mutableStateOf(false); private set
    var notifications by mutableStateOf(false); private set
    var demarrage by mutableStateOf(Demarrage.Pret); private set

    var appelsLisibles by mutableStateOf(false); private set
    var appels by mutableStateOf(false); private set

    private val reglages get() = adresse()?.let { GBApplication.getDeviceSpecificSharedPrefs(it) }

    fun relire() {
        acces = PermissionsUtils.checkPermission(contexte, PermissionsUtils.CUSTOM_PERM_NOTIFICATION_LISTENER)
        notifications = acces && reglages?.getBoolean(DeviceSettingsPreferenceConst.PREF_SEND_APP_NOTIFICATIONS, true) != false
        appelsLisibles = contexte.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        appels = appelsLisibles && GBApplication.getPrefs().getString(APPELS, "always") != "never"
        demarrage = when {
            !AutoStartUtils.isAllowed(contexte) -> Demarrage.SansDemarrage
            !PermissionsUtils.checkPermission(contexte, PermissionsUtils.CUSTOM_PERM_IGNORE_BATT_OPTIM) -> Demarrage.SansArrierePlan
            else -> Demarrage.Pret
        }
    }

    fun envoyer(oui: Boolean) {
        reglages?.edit { putBoolean(DeviceSettingsPreferenceConst.PREF_SEND_APP_NOTIFICATIONS, oui) }
        relire()
    }

    fun basculerAppels() {
        if (!appelsLisibles) { ouvrir(Intent(contexte, PermissionsActivity::class.java)); return }
        GBApplication.getPrefs().preferences.edit { putString(APPELS, if (appels) "never" else "always") }
        relire()
    }

    fun ouvrirAcces() {
        val service = ComponentName(contexte, NotificationListener::class.java).flattenToString()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
            !ouvrir(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, service))
        ) ouvrir(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    fun ouvrirInfos() = ouvrir(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, paquet))

    fun reglagesAvances() = ouvrir(Intent(contexte, NotificationAppListActivity::class.java))

    fun autoriserDemarrage() {
        when (demarrage) {
            Demarrage.SansDemarrage -> {
                AutoStartUtils.getSettingsIntent(contexte)?.let(::ouvrir)
                AutoStartUtils.pageOuverte()
            }
            Demarrage.SansArrierePlan -> ouvrir(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, paquet))
            Demarrage.Pret -> Unit
        }
    }

    private val paquet get() = Uri.parse("package:${contexte.packageName}")

    private fun ouvrir(intent: Intent) = runCatching { contexte.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

    private companion object { const val APPELS = "notification_mode_calls" }
}
