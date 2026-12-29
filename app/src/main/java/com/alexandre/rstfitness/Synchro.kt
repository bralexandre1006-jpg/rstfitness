package com.alexandre.rstfitness

import android.app.AlarmManager
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.edit
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.service.receivers.GBAutoFetchReceiver
import nodomain.freeyourgadget.gadgetbridge.util.GBPrefs
import org.slf4j.LoggerFactory

/** Relève la montre toutes les 15 minutes environ, écran éteint compris, et relance la connexion si elle est tombée. */
class Synchro : BroadcastReceiver() {
    override fun onReceive(contexte: Context, intent: Intent) {
        programmer(contexte)
        lancer(contexte)
    }

    companion object {
        private val journal = LoggerFactory.getLogger(Synchro::class.java)
        private const val INTERVALLE = 15 * 60 * 1000L

        @JvmStatic
        fun programmer(contexte: Context) {
            val alarmes = contexte.getSystemService(AlarmManager::class.java) ?: return
            val suite = PendingIntent.getBroadcast(
                contexte, 1515, Intent(contexte, Synchro::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            alarmes.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + INTERVALLE, suite)
        }

        fun lancer(contexte: Context) {
            if (contexte.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled != true) return
            val app = GBApplication.app()
            for (montre in app.deviceManagerInstance.devices) {
                if (montre.state > GBDevice.State.WAITING_FOR_RECONNECT) continue
                if (!GBApplication.getPrefs().getAutoReconnect(montre)) continue
                runCatching { app.deviceServiceInstance.forDevice(montre).connect() }
                    .onFailure { journal.warn("Reconnexion impossible pour le moment", it) }
            }
            GBAutoFetchReceiver().onReceive(contexte, Intent("com.alexandre.rstfitness.SYNCHRO"))
        }

        /** Réglages de départ, posés une seule fois. */
        @JvmStatic
        fun preparer(contexte: Context) {
            val prefs = GBApplication.getPrefs().preferences
            if (!prefs.getBoolean("rst_pret", false)) prefs.edit {
                putBoolean("rst_pret", true)
                putBoolean(GBPrefs.PREF_AUTO_FETCH_ENABLED, true)
                putBoolean(GBPrefs.AUTO_CONNECT_BLUETOOTH, true)
                putBoolean("notifications_generic_whenscreenon", true)
                putString(GBPrefs.PREF_AUTO_FETCH_INTERVAL_LIMIT, "10")
                putString("pref_key_theme", contexte.getString(nodomain.freeyourgadget.gadgetbridge.R.string.pref_theme_value_dark))
            }
            programmer(contexte)
        }
    }
}
