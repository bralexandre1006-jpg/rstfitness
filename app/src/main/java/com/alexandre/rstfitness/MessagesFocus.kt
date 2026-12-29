package com.alexandre.rstfitness

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.core.content.edit
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import kotlinx.coroutines.flow.MutableStateFlow
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.devices.xiaomi.XiaomiCoordinator
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import org.slf4j.LoggerFactory
import java.time.LocalTime

data class SuiviFocus(val envoye: String? = null, val recu: String? = null, val inconnues: String? = null)

/** Messages entre l'app Focus du téléphone et l'app Focus de la montre (.rpk), de même identifiant. */
object MessagesFocus {
    const val APP = "com.alexandre.focus"
    const val VERS_MONTRE = "com.alexandre.rstfitness.VERS_MONTRE"
    const val DE_MONTRE = "com.alexandre.rstfitness.DE_MONTRE"
    const val TAILLE_MAX = 8 * 1024
    private const val OUVERTE = 10_000L
    private const val ATTENTE = "focus_attente"
    private val journal = LoggerFactory.getLogger(MessagesFocus::class.java)

    val suivi = MutableStateFlow(SuiviFocus())
    private var connectee = false
    @Volatile private var entendue = 0L

    private val prefs get() = GBApplication.app().getSharedPreferences("rst", Context.MODE_PRIVATE)
    private fun montre() = GBApplication.app().deviceManagerInstance.devices.firstOrNull { it.deviceCoordinator is XiaomiCoordinator }

    fun demarrer(contexte: Context) {
        suivi.value = prefs.run { SuiviFocus(getString("focus_envoye", null), getString("focus_recu", null), getString("focus_inconnues", null)) }
        LocalBroadcastManager.getInstance(contexte).registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val avant = connectee
                connectee = montre()?.isInitialized == true
                if (connectee && !avant) transmettre()
            }
        }, IntentFilter(GBDevice.ACTION_DEVICE_CHANGED))
    }

    fun deFocus(appId: String?, payload: String?) {
        if (appId != APP || payload.isNullOrEmpty()) return
        val taille = payload.toByteArray().size
        if (taille > TAILLE_MAX) {
            noterEnvoi("refusé, trop gros ($taille octets, maximum $TAILLE_MAX)", null)
            return
        }
        prefs.edit { putString(ATTENTE, payload) }
        if (montre()?.isInitialized == true) transmettre() else noterEnvoi("en attente de la montre", payload)
    }

    private fun transmettre() {
        val payload = prefs.getString(ATTENTE, null) ?: return
        val m = montre() ?: return
        GBApplication.app().deviceServiceInstance.forDevice(m).onSendWatchAppMessage(APP, payload.toByteArray())
    }

    @JvmStatic
    fun concerne(appId: String?) = appId == APP

    /** L'app vient de parler : elle est ouverte. La relancer pour lui répondre pourrait la redémarrer. */
    @JvmStatic
    fun ouverte() = entendue != 0L && SystemClock.elapsedRealtime() - entendue < OUVERTE

    @JvmStatic
    fun envoye(payload: ByteArray, detail: String) {
        val texte = String(payload)
        // Un message plus récent a pu arriver entre-temps : lui reste à envoyer.
        if (prefs.getString(ATTENTE, null) == texte) prefs.edit { remove(ATTENTE) }
        noterEnvoi(detail, texte)
    }

    @JvmStatic
    fun absente() = noterEnvoi("app Focus absente de la montre", null)

    @JvmStatic
    fun deMontre(appId: String, payload: ByteArray) {
        if (appId != APP) { journal.debug("Message ignoré de l'app {}", appId); return }
        entendue = SystemClock.elapsedRealtime()
        val texte = String(payload)
        GBApplication.app().sendBroadcast(Intent(DE_MONTRE).setPackage(APP).putExtra("appId", appId).putExtra("payload", texte))
        noter { it.copy(recu = ligne("", texte)) }
    }

    @JvmStatic
    fun inconnue(commande: Int) = noter {
        val deja = it.inconnues?.substringBefore(" (")?.split(", ").orEmpty()
        it.copy(inconnues = "${(deja - "$commande" + "$commande").takeLast(6).joinToString(", ")} (${maintenant()})")
    }

    private fun maintenant() = LocalTime.now().let { heure(it.hour * 60 + it.minute) }
    private fun ligne(detail: String, payload: String?) =
        listOfNotNull(maintenant(), detail.ifEmpty { null }, payload?.let { if (it.length > 60) it.take(60) + "…" else it }).joinToString(" · ")
    private fun noterEnvoi(detail: String, payload: String?) = noter { it.copy(envoye = ligne(detail, payload)) }

    @Synchronized
    private fun noter(suite: (SuiviFocus) -> SuiviFocus) {
        val s = suite(suivi.value)
        suivi.value = s
        prefs.edit { putString("focus_envoye", s.envoye); putString("focus_recu", s.recu); putString("focus_inconnues", s.inconnues) }
    }
}

class RecepteurFocus : BroadcastReceiver() {
    override fun onReceive(contexte: Context, intent: Intent) {
        if (intent.action == MessagesFocus.VERS_MONTRE) MessagesFocus.deFocus(intent.getStringExtra("appId"), intent.getStringExtra("payload"))
    }
}
