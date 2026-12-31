package com.alexandre.rstfitness

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceManager
import nodomain.freeyourgadget.gadgetbridge.devices.xiaomi.XiaomiCoordinator
import nodomain.freeyourgadget.gadgetbridge.devices.xiaomi.XiaomiFWHelper
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.model.ActivitySample
import nodomain.freeyourgadget.gadgetbridge.model.ActivityUser
import nodomain.freeyourgadget.gadgetbridge.model.DeviceService
import nodomain.freeyourgadget.gadgetbridge.service.devices.xiaomi.services.XiaomiWatchfaceService
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

enum class Lien { Absente, Deconnectee, Connexion, Connectee }

data class Montre(val nom: String = "", val lien: Lien = Lien.Absente, val batterie: Int = -1, val occupee: Boolean = false)

data class Cadran(
    val id: String, val nom: String, val fichier: File?, val apercu: File?,
    val surMontre: Boolean, val actif: Boolean, val supprimable: Boolean,
)

private const val HABITUDE = 7L

class Modele(app: Application) : AndroidViewModel(app) {
    var montre by mutableStateOf(Montre()); private set
    var aujourdhui: LocalDate by mutableStateOf(LocalDate.now()); private set
    var jour: LocalDate by mutableStateOf(LocalDate.now()); private set
    var premierJour: LocalDate? by mutableStateOf(null); private set
    var pas by mutableStateOf<Int?>(null); private set
    var butPas by mutableStateOf(8000); private set
    var direct by mutableStateOf<Int?>(null); private set
    var message by mutableStateOf<String?>(null)

    val nuits = mutableStateMapOf<LocalDate, Nuit>()
    val details = mutableStateMapOf<LocalDate, DetailNuit>()
    val repos = mutableStateMapOf<LocalDate, Int>()
    val moisCharges = mutableStateListOf<YearMonth>()
    val coeurs = mutableStateMapOf<LocalDate, JourCoeur>()

    private val stock = CadransPerso(app)
    private val persos = MutableStateFlow<List<CadranPerso>?>(null)

    val cadrans = combine(persos, CadransMontre.liste, CadransMontre.masques) { a, b, c -> if (a == null) null else reunir(a, b.orEmpty(), c) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val envoi = CadransMontre.envoi

    private var appareil: GBDevice? = null
    private var ecoute = false
    private var listeDemandee = false
    private var garde: Job? = null
    private var releve: Job? = null
    private var pasBase: Int? = null

    private val recepteur = object : BroadcastReceiver() {
        override fun onReceive(contexte: Context, intent: Intent) {
            when (intent.action) {
                GBApplication.ACTION_NEW_DATA -> rafraichir()
                DeviceService.ACTION_REALTIME_SAMPLES -> {
                    val mesure = IntentCompat.getSerializableExtra(intent, DeviceService.EXTRA_REALTIME_SAMPLE, java.io.Serializable::class.java)
                    (mesure as? ActivitySample)?.heartRate?.takeIf { ecoute && it in 25..230 }?.let { direct = it }
                }
                else -> lireMontre()
            }
        }
    }

    init {
        LocalBroadcastManager.getInstance(app).registerReceiver(recepteur, IntentFilter().apply {
            addAction(GBDevice.ACTION_DEVICE_CHANGED)
            addAction(DeviceManager.ACTION_DEVICES_CHANGED)
            addAction(GBApplication.ACTION_NEW_DATA)
            addAction(DeviceService.ACTION_REALTIME_SAMPLES)
        })
        CadransMontre.charger(app)
        PasMontre.charger()
        viewModelScope.launch { PasMontre.dernier.collect { majPas() } }
        relireFichiers()
        lireMontre()
    }

    override fun onCleared() {
        ecouter(false)
        LocalBroadcastManager.getInstance(getApplication()).unregisterReceiver(recepteur)
    }

    private fun lireMontre() {
        val tous = GBApplication.app().deviceManagerInstance.devices
        val nouvelle = tous.firstOrNull { it.deviceCoordinator is XiaomiCoordinator } ?: tous.firstOrNull()
        val change = nouvelle?.address != appareil?.address
        appareil = nouvelle
        montre = if (nouvelle == null) Montre() else Montre(
            Avis.nom(nouvelle),
            when {
                nouvelle.isInitialized -> Lien.Connectee
                nouvelle.state <= GBDevice.State.WAITING_FOR_SCAN -> Lien.Deconnectee
                else -> Lien.Connexion
            },
            nouvelle.getBatteryLevel(0), nouvelle.isBusy,
        )
        if (change) {
            nuits.clear(); details.clear(); repos.clear(); moisCharges.clear(); coeurs.clear()
            pasBase = null; pas = null; premierJour = null
            rafraichir()
        }
        if (montre.lien == Lien.Connectee) {
            if (!listeDemandee) { listeDemandee = true; service()?.onAppInfoReq(); releverPas() }
        } else {
            listeDemandee = false
            if (ecoute) { ecoute = false; direct = null }
        }
    }

    private fun service(): DeviceService? = appareil?.let { GBApplication.app().deviceServiceInstance.forDevice(it) }

    /** Appelé à chaque retour dans l'app. */
    fun revenir() {
        val suivi = jour == aujourdhui
        aujourdhui = LocalDate.now()
        if (suivi) jour = aujourdhui
        lireMontre()
        rafraichir()
        releverPas()
        if (appareil != null) Synchro.lancer(getApplication())
    }

    fun rafraichir() {
        butPas = ActivityUser().stepsGoal.coerceAtLeast(1)
        val a = appareil ?: return
        val jours = setOf(aujourdhui, aujourdhui.minusDays(1), jour)
        viewModelScope.launch {
            val total = lire { Donnees.pas(a, aujourdhui) }
            if (total != null) { pasBase = total; majPas() }
            if (premierJour == null) premierJour = lire { Donnees.premierJour(a) }
            ((jours + jour.minusDays(HABITUDE)).map { YearMonth.from(it) } + moisCharges).distinct().forEach { mois(it, true) }
            detail(jour, true)
            jours.forEach { coeur(it, true) }
        }
    }

    private suspend fun <T> lire(bloc: () -> T): T? = withContext(Dispatchers.IO) {
        runCatching(bloc).onFailure { journal.error("Lecture impossible", it) }.getOrNull()
    }

    private suspend fun mois(m: YearMonth, encore: Boolean = false) {
        val a = appareil ?: return
        if (!encore && m in moisCharges) return
        val fin = minOf(m.atEndOfMonth(), aujourdhui)
        if (fin < m.atDay(1)) return
        val n = lire { Donnees.nuits(a, m.atDay(1), fin) } ?: return
        val r = lire { Donnees.repos(a, m.atDay(1), fin) }.orEmpty()
        if (a.address != appareil?.address) return
        nuits.putAll(n); repos.putAll(r)
        if (m !in moisCharges) moisCharges.add(m)
    }

    private suspend fun coeur(j: LocalDate, encore: Boolean = false) {
        val a = appareil ?: return
        if (!encore && j in coeurs) return
        val c = lire { Donnees.coeur(a, j) } ?: return
        if (a.address == appareil?.address) coeurs[j] = c
    }

    private suspend fun detail(j: LocalDate, encore: Boolean = false) {
        val a = appareil ?: return
        val n = nuits[j] ?: return
        if (!encore && j in details) return
        val d = lire { Donnees.detail(a, n) } ?: return
        if (a.address == appareil?.address) details[j] = d
    }

    /** Les nuits d'avant [j], pour comparer. */
    fun habitude(j: LocalDate): List<Nuit> = (1..HABITUDE).mapNotNull { nuits[j.minusDays(it)] }.takeIf { it.size >= 3 }.orEmpty()

    fun chargerMois(m: YearMonth) { viewModelScope.launch { mois(m) } }

    fun choisir(j: LocalDate) {
        jour = j.coerceIn(minOf(premierJour ?: aujourdhui, aujourdhui), aujourdhui)
        val lundi = jour.minusDays(jour.dayOfWeek.value - 1L)
        viewModelScope.launch {
            coeur(jour)
            listOf(jour, jour.minusDays(HABITUDE), lundi, jour, lundi.plusDays(6)).map { YearMonth.from(it) }.distinct().forEach { mois(it) }
            detail(jour)
        }
    }

    /** Mesure en direct : la montre ne mesure en continu que tant que la page Cœur est ouverte sur aujourd'hui. */
    fun ecouter(oui: Boolean) {
        if (oui == ecoute || (oui && montre.lien != Lien.Connectee)) return
        ecoute = oui
        if (!oui) direct = null
        service()?.onEnableRealtimeHeartRateMeasurement(oui)
    }

    private fun majPas() {
        val compteur = PasMontre.duJour(appareil?.address, aujourdhui)
        pas = listOfNotNull(pasBase, compteur).maxOrNull()
    }

    /** Le compteur du jour n'arrive qu'avec la mesure en direct : on l'ouvre le temps d'une réponse. */
    private fun releverPas() {
        if (ecoute || releve?.isActive == true || montre.lien != Lien.Connectee) return
        val s = service() ?: return
        releve = viewModelScope.launch {
            val recu = CompletableDeferred<Unit>()
            PasMontre.surReponse = { recu.complete(Unit) }
            try {
                s.onEnableRealtimeHeartRateMeasurement(true)
                withTimeoutOrNull(10_000) { recu.await() }
            } finally {
                PasMontre.surReponse = null
                if (!ecoute) s.onEnableRealtimeHeartRateMeasurement(false)
            }
        }
    }

    private fun reunir(persos: List<CadranPerso>, montre: List<CadranMontre>, masques: Set<String>): List<Cadran> {
        val parId = persos.associateBy { it.id }
        val ids = montre.map { it.id }.toSet()
        return montre.filter { it.actif || it.id !in masques }.map { m ->
            val p = parId[m.id]
            Cadran(m.id, m.nom.ifBlank { p?.nom ?: "Cadran ${m.id}" }, p?.fichier, p?.apercu ?: stock.apercuFourni(m.id), true, m.actif, m.supprimable)
        } + persos.filter { it.id !in ids }.map { Cadran(it.id, it.nom, it.fichier, it.apercu ?: stock.apercuFourni(it.id), false, false, false) }
    }

    private fun relireFichiers() { viewModelScope.launch { persos.value = withContext(Dispatchers.IO) { stock.lister() } } }

    fun ajouter(uris: List<Uri>, fini: (String?) -> Unit) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val ids = uris.map { lire { stock.ajouter(it) } }
            persos.value = withContext(Dispatchers.IO) { stock.lister() }
            val rates = ids.count { it == null }
            message = when {
                rates == 0 -> null
                uris.size == 1 -> "Ce fichier n'est pas un cadran .face lisible."
                else -> "$rates fichiers sur ${uris.size} ne sont pas des cadrans .face lisibles."
            }
            fini(ids.lastOrNull { it != null })
        }
    }

    fun mettre(c: Cadran) {
        val s = service()
        if (s == null || montre.lien != Lien.Connectee) { message = "Ta montre n'est pas connectée."; return }
        when {
            c.surMontre -> s.onAppStart(XiaomiWatchfaceService.toWatchfaceUUID(c.id), true)
            AppsMontre.occupe -> message = "Attends la fin de l'installation de l'appli."
            c.fichier != null -> {
                CadransMontre.progression(c.id, 0)
                s.onInstallApp(Uri.fromFile(c.fichier), Bundle.EMPTY)
                surveiller(c.id)
            }
        }
    }

    private fun surveiller(id: String) {
        garde?.cancel()
        garde = viewModelScope.launch {
            var vu: Envoi? = null
            var depuis = SystemClock.elapsedRealtime()
            while (true) {
                delay(1000)
                val e = envoi.value
                if (e !is Envoi.EnCours || e.id != id) break
                if (e != vu) { vu = e; depuis = SystemClock.elapsedRealtime() }
                if (SystemClock.elapsedRealtime() - depuis > 45_000 || montre.lien != Lien.Connectee) { CadransMontre.termine(id, false); break }
            }
            if (envoi.value is Envoi.Echec) message = "La montre n'a pas accepté le cadran. Vérifie sa batterie et la place libre, puis réessaie."
            CadransMontre.envoi.value = null
        }
    }

    fun relireApplis() { service()?.onAppInfoReq() }

    fun installerAppli(uri: Uri, erreur: (String?) -> Unit) {
        erreur(null)
        if (AppsMontre.occupe) return
        viewModelScope.launch {
            val fichier = File(getApplication<Application>().cacheDir, "appli.rpk")
            val lu = withContext(Dispatchers.IO) {
                runCatching { XiaomiFWHelper(uri, getApplication()).takeIf { it.isValid && it.isRpk }?.also { fichier.writeBytes(it.bytes) } }.getOrNull()
            }
            val s = service()
            when {
                lu == null -> erreur("Ce fichier n'est pas une appli .rpk lisible.")
                s == null || montre.lien != Lien.Connectee -> erreur("Ta montre n'est pas connectée.")
                CadransMontre.envoi.value is Envoi.EnCours || montre.occupee -> erreur("Ta montre est occupée. Réessaie dans un instant.")
                else -> {
                    AppsMontre.pose.value = PoseAppli(lu.id, lu.name.takeUnless { it.isBlank() || it.startsWith("$") } ?: lu.id)
                    s.onInstallApp(Uri.fromFile(fichier), Bundle.EMPTY)
                    surveillerAppli()
                }
            }
        }
    }

    private suspend fun surveillerAppli() {
        var vu: PoseAppli? = null
        var depuis = SystemClock.elapsedRealtime()
        while (AppsMontre.occupe) {
            delay(1000)
            val p = AppsMontre.pose.value
            if (p != vu) { vu = p; depuis = SystemClock.elapsedRealtime() }
            if (SystemClock.elapsedRealtime() - depuis > 45_000 || montre.lien != Lien.Connectee) AppsMontre.sansReponse()
        }
        relireApplis()
    }

    fun supprimerAppli(a: AppliMontre) {
        service()?.onAppDelete(java.util.UUID.nameUUIDFromBytes(a.id.toByteArray()))
    }

    /** Pour les cadrans que la montre refuse de supprimer : ils y restent, l'app ne les montre plus. */
    fun masquer(c: Cadran) {
        if (c.actif) { message = "Choisis d'abord un autre cadran sur ta montre."; return }
        CadransMontre.masquer(getApplication(), CadransMontre.masques.value + c.id)
        message = "${c.nom} est masqué. Tu peux le réafficher depuis la roue crantée."
    }

    fun reafficher() = CadransMontre.masquer(getApplication(), emptySet())

    fun supprimer(c: Cadran) {
        if (c.surMontre && c.supprimable) {
            if (montre.lien != Lien.Connectee) { message = "Connecte ta montre pour supprimer ce cadran."; return }
            if (c.actif) { message = "Choisis d'abord un autre cadran sur ta montre."; return }
            service()?.onAppDelete(XiaomiWatchfaceService.toWatchfaceUUID(c.id))
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { stock.supprimer(c.id) }
            relireFichiers()
        }
    }

    fun adresse(): String? = appareil?.address

    companion object {
        private val journal = org.slf4j.LoggerFactory.getLogger(Modele::class.java)
    }
}
