package com.alexandre.rstfitness

import android.app.AlarmManager
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.service.receivers.GBAutoFetchReceiver
import nodomain.freeyourgadget.gadgetbridge.util.GBPrefs
import org.slf4j.LoggerFactory
import java.time.ZonedDateTime

/** Relève la montre toutes les 5 minutes environ, écran éteint compris mais pas la nuit ([PauseNuit]), et relance la connexion si elle est tombée. */
class Synchro : BroadcastReceiver() {
    override fun onReceive(contexte: Context, intent: Intent) {
        programmer(contexte)
        lancer(contexte, "com.alexandre.rstfitness.SYNCHRO")
    }

    companion object {
        private val journal = LoggerFactory.getLogger(Synchro::class.java)
        private const val INTERVALLE = 5 * 60 * 1000L
        private const val ECART_MIN = "3"

        @JvmStatic
        fun programmer(contexte: Context) {
            val alarmes = contexte.getSystemService(AlarmManager::class.java) ?: return
            val suite = PendingIntent.getBroadcast(
                contexte, 1515, Intent(contexte, Synchro::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val quand = SystemClock.elapsedRealtime() + INTERVALLE
            // Téléphone en veille, Android limite les alarmes approximatives à environ 7 par heure ; les exactes passent.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmes.canScheduleExactAlarms()) {
                alarmes.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, quand, suite)
            } else {
                alarmes.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, quand, suite)
            }
        }

        fun lancer(contexte: Context, origine: String = PauseNuit.OUVERTURE) {
            if (contexte.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled != true) return
            VeilleConnexion.repartir()
            val app = GBApplication.app()
            for (montre in app.deviceManagerInstance.devices) {
                if (montre.state > GBDevice.State.WAITING_FOR_RECONNECT) continue
                if (!GBApplication.getPrefs().getAutoReconnect(montre)) continue
                runCatching { app.deviceServiceInstance.forDevice(montre).connect() }
                    .onFailure { journal.warn("Reconnexion impossible pour le moment", it) }
            }
            // Une relève pendant un envoi à la montre pourrait le faire échouer.
            if (AppsMontre.occupe || CadransMontre.envoi.value is Envoi.EnCours) return
            GBAutoFetchReceiver().onReceive(contexte, Intent(origine))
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
                putString(GBPrefs.PREF_AUTO_FETCH_INTERVAL_LIMIT, ECART_MIN)
                putString("pref_key_theme", contexte.getString(nodomain.freeyourgadget.gadgetbridge.R.string.pref_theme_value_dark))
            }
            // Réglage posé par les versions 1.0 et 1.1, trop long pour une relève toutes les 5 minutes.
            else if (prefs.getString(GBPrefs.PREF_AUTO_FETCH_INTERVAL_LIMIT, null) == "10") prefs.edit {
                putString(GBPrefs.PREF_AUTO_FETCH_INTERVAL_LIMIT, ECART_MIN)
            }
            programmer(contexte)
            VeilleConnexion.demarrer(contexte)
            MessagesFocus.charger()
        }
    }
}

/**
 * Relever la montre pendant le sommeil lui fait archiver une nuit pas finie, qui peut se retrouver coupée en morceaux.
 * Pas de relève automatique de 22 h jusqu'à une demi-heure après le premier déverrouillage du matin, ni tant que la montre signale le sommeil.
 */
object PauseNuit {
    const val OUVERTURE = "com.alexandre.rstfitness.OUVERTURE"
    private const val SOIR = 22
    private const val MATIN = 6
    private const val FIN = 11
    private const val REPIT = 30 * 60_000L
    private const val SOMMEIL_MAX = 14 * 3_600_000L

    @Volatile private var endormi = 0L

    private val prefs get() = GBApplication.app().getSharedPreferences("rst", Context.MODE_PRIVATE)

    @JvmStatic
    fun sommeil(oui: Boolean) {
        if (!oui) endormi = 0 else if (endormi == 0L) endormi = SystemClock.elapsedRealtime()
    }

    @JvmStatic
    @JvmOverloads
    fun enPause(origine: String?, maintenant: ZonedDateTime = ZonedDateTime.now()): Boolean {
        if (origine == OUVERTURE) return false
        val h = maintenant.hour
        val t = maintenant.toInstant().toEpochMilli()
        val debut = maintenant.toLocalDate().atTime(MATIN, 0).atZone(maintenant.zone).toInstant().toEpochMilli()
        var reveil = prefs.getLong("reveil", 0).takeIf { it in debut..t }
        if (origine == Intent.ACTION_USER_PRESENT && reveil == null && h in MATIN until FIN) {
            reveil = t
            prefs.edit { putLong("reveil", t) }
        }
        if (endormi != 0L && SystemClock.elapsedRealtime() - endormi < SOMMEIL_MAX) return true
        return when (h) {
            in FIN until SOIR -> false
            in MATIN until FIN -> reveil == null || t - reveil < REPIT
            else -> true
        }
    }
}

/** Relance une connexion restée sans réponse : sans ça, l'app attendrait la montre sans fin et refuserait tout nouvel essai. */
object VeilleConnexion : BroadcastReceiver() {
    const val PATIENCE = 60_000L
    private const val PAUSE = 3_000L
    private const val ESSAIS_MAX = 5

    private val horloge = Handler(Looper.getMainLooper())
    private val attentes = HashMap<String, Runnable>()
    private val essais = HashMap<String, Int>()

    fun demarrer(contexte: Context) =
        LocalBroadcastManager.getInstance(contexte).registerReceiver(this, IntentFilter(GBDevice.ACTION_DEVICE_CHANGED))

    /** Redonne tous ses essais à la montre, à l'ouverture de l'app ou à la synchro. */
    fun repartir() = essais.clear()

    private fun montre(adresse: String) = GBApplication.app().deviceManagerInstance.getDeviceByAddress(adresse)

    private fun enAttente(m: GBDevice) = m.state in setOf(
        GBDevice.State.CONNECTING, GBDevice.State.CONNECTED, GBDevice.State.INITIALIZING, GBDevice.State.AUTHENTICATING,
    )

    override fun onReceive(contexte: Context, intent: Intent) {
        val adresse = IntentCompat.getParcelableExtra(intent, GBDevice.EXTRA_DEVICE, GBDevice::class.java)?.address ?: return
        // Une montre en cours d'ajout n'est pas encore dans la liste : elle peut attendre un accord au poignet.
        val m = montre(adresse) ?: return
        if (!enAttente(m)) {
            attentes.remove(adresse)?.let(horloge::removeCallbacks)
            if (m.isInitialized) essais.remove(adresse)
        } else if (adresse !in attentes) {
            val fin = Runnable { attentes.remove(adresse); relancer(adresse) }
            attentes[adresse] = fin
            horloge.postDelayed(fin, PATIENCE)
        }
    }

    private fun relancer(adresse: String) {
        val m = montre(adresse)?.takeIf(::enAttente) ?: return
        val n = (essais[adresse] ?: 0) + 1
        essais[adresse] = n
        val service = GBApplication.app().deviceServiceInstance
        service.forDevice(m).disconnect()
        if (n < ESSAIS_MAX) horloge.postDelayed({
            montre(adresse)?.takeIf { it.state <= GBDevice.State.WAITING_FOR_RECONNECT }?.let { service.forDevice(it).connect() }
        }, PAUSE)
    }
}
