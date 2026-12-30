package com.alexandre.rstfitness

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.service.receivers.GBAutoFetchReceiver
import nodomain.freeyourgadget.gadgetbridge.util.GBPrefs
import org.slf4j.LoggerFactory

/** Relève la montre toutes les 5 minutes environ quand le téléphone est utilisé ([PauseNuit]), et relance la connexion si elle est tombée. */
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
            PauseNuit.demarrer(contexte)
            MessagesFocus.charger()
        }
    }
}

/**
 * Relever la montre pendant le sommeil lui fait archiver une nuit pas finie, qui peut se retrouver coupée en morceaux.
 * Les heures de coucher varient : la relève automatique n'a lieu que téléphone déverrouillé, et attend d'autant plus
 * qu'il est resté longtemps inutilisé (coup d'œil en pleine nuit, réveil). Rien non plus tant que la montre signale le sommeil.
 */
object PauseNuit : BroadcastReceiver() {
    const val OUVERTURE = "com.alexandre.rstfitness.OUVERTURE"
    private const val MINUTE = 60_000L
    private const val SOMMEIL_MAX = 14 * 60 * MINUTE

    internal var heure: () -> Long = System::currentTimeMillis
    @Volatile private var endormi = 0L
    @Volatile private var utilise = false

    private val prefs get() = GBApplication.app().getSharedPreferences("rst", Context.MODE_PRIVATE)

    fun demarrer(contexte: Context) {
        contexte.registerReceiver(this, IntentFilter(Intent.ACTION_USER_PRESENT).apply { addAction(Intent.ACTION_SCREEN_OFF) })
    }

    override fun onReceive(contexte: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_USER_PRESENT) debloque(heure())
        else if (utilise) {
            utilise = false
            prefs.edit { putLong("tel_fin", heure()) }
        }
    }

    private fun debloque(t: Long) {
        if (utilise) return
        utilise = true
        val repos = t - prefs.getLong("tel_fin", 0)
        val attente = if (repos in 0 until 60 * MINUTE) 0 else if (repos in 0 until 180 * MINUTE) 5 * MINUTE else 30 * MINUTE
        prefs.edit { putLong("tel_pret", maxOf(t + attente, pret(t))) }
    }

    /** Un changement d'heure du téléphone ne doit pas bloquer la relève. */
    private fun pret(t: Long) = prefs.getLong("tel_pret", 0).takeIf { it <= t + 30 * MINUTE } ?: 0

    @JvmStatic
    fun sommeil(oui: Boolean) {
        if (!oui) endormi = 0 else if (endormi == 0L) endormi = SystemClock.elapsedRealtime()
    }

    @JvmStatic
    fun enPause(origine: String?): Boolean {
        if (origine == OUVERTURE) return false
        val app = GBApplication.app()
        if (app.getSystemService(PowerManager::class.java)?.isInteractive != true || app.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) return true
        val t = heure()
        debloque(t)
        if (endormi != 0L && SystemClock.elapsedRealtime() - endormi < SOMMEIL_MAX) return true
        return t < pret(t)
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
