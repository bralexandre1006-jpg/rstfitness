package com.alexandre.rstfitness

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.devices.xiaomi.XiaomiCoordinator
import org.slf4j.LoggerFactory
import java.time.LocalTime
import java.time.format.DateTimeFormatter

data class SuiviFocus(val envoye: String? = null, val recu: String? = null, val inconnues: String? = null, val demande: String? = null)

/** Messages entre l'app Focus du téléphone et l'app Focus de la montre (.rpk), de même identifiant. */
object MessagesFocus {
    const val APP = "com.alexandre.focus"
    const val VERS_MONTRE = "com.alexandre.rstfitness.VERS_MONTRE"
    const val DE_MONTRE = "com.alexandre.rstfitness.DE_MONTRE"
    const val TAILLE_MAX = 8 * 1024
    private const val OUVERTE = 5 * 60_000L
    private val journal = LoggerFactory.getLogger(MessagesFocus::class.java)

    val suivi = MutableStateFlow(SuiviFocus())
    @Volatile private var vue = 0L

    private val prefs get() = GBApplication.app().getSharedPreferences("rst", Context.MODE_PRIVATE)
    private fun montre() = GBApplication.app().deviceManagerInstance.devices.firstOrNull { it.deviceCoordinator is XiaomiCoordinator }

    fun charger() {
        suivi.value = prefs.run { SuiviFocus(getString("focus_envoye", null), getString("focus_recu", null), inconnuesUtiles(getString("focus_inconnues", null)), getString("focus_demande", null)) }
        // La 1.4 y gardait un message pour la reconnexion.
        prefs.edit { remove("focus_attente") }
    }

    /** La 1.5 comptait la commande 9 comme inconnue. */
    private fun inconnuesUtiles(texte: String?) = texte?.takeUnless { "9" in it.substringBefore(" (").split(", ") }

    fun deFocus(appId: String?, payload: String?) {
        if (appId != APP || payload.isNullOrEmpty()) return
        val taille = payload.toByteArray().size
        if (taille > TAILLE_MAX) {
            noterEnvoi("refusé, trop gros ($taille octets, maximum $TAILLE_MAX)", null)
            return
        }
        val m = montre()
        if (m?.isInitialized != true) { noterEnvoi("abandonné, montre déconnectée", payload); return }
        GBApplication.app().deviceServiceInstance.forDevice(m).onSendWatchAppMessage(APP, payload.toByteArray())
    }

    @JvmStatic
    fun concerne(appId: String?) = appId == APP

    /** La montre ne signale pas la fermeture de l'app : au-delà de ce délai sans nouvelles, on la suppose fermée. */
    @JvmStatic
    fun ouverte() = vue != 0L && SystemClock.elapsedRealtime() - vue < OUVERTE

    @JvmStatic
    fun lancee() { vue = SystemClock.elapsedRealtime() }

    @JvmStatic
    fun envoye(payload: ByteArray, detail: String) = noterEnvoi(detail, String(payload))

    /** La montre demande si l'app du téléphone est là. */
    @JvmStatic
    fun demandee() = noter { it.copy(demande = "${seconde()}, sans réponse") }

    @JvmStatic
    fun repondue() = noter { it.copy(demande = "${it.demande?.substringBefore(",")}, réponse à ${seconde()}") }

    private fun seconde() = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))

    @JvmStatic
    fun absente() = noterEnvoi("app Focus absente de la montre", null)

    @JvmStatic
    fun deMontre(appId: String, payload: ByteArray) {
        if (appId != APP) { journal.debug("Message ignoré de l'app {}", appId); return }
        lancee()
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
        prefs.edit { putString("focus_envoye", s.envoye); putString("focus_recu", s.recu); putString("focus_inconnues", s.inconnues); putString("focus_demande", s.demande) }
    }
}

class RecepteurFocus : BroadcastReceiver() {
    override fun onReceive(contexte: Context, intent: Intent) {
        if (intent.action == MessagesFocus.VERS_MONTRE) MessagesFocus.deFocus(intent.getStringExtra("appId"), intent.getStringExtra("payload"))
    }
}
