package com.alexandre.rstfitness

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

data class AppliMontre(val id: String, val nom: String)

enum class Etape { Demande, Envoi, Installation, Reussie, Refusee, Incertaine }

data class PoseAppli(val id: String, val nom: String, val etape: Etape = Etape.Demande, val pourcent: Int = 0) {
    val enCours get() = etape <= Etape.Installation
}

/** Applis .rpk de la montre, alimentées par XiaomiRpkService. */
object AppsMontre {
    val liste = MutableStateFlow<List<AppliMontre>?>(null)
    val pose = MutableStateFlow<PoseAppli?>(null)

    val occupe get() = pose.value?.enCours == true

    private fun avancer(suite: (PoseAppli) -> PoseAppli) = pose.update { if (it?.enCours == true) suite(it) else it }

    @JvmStatic
    fun recu(applis: List<AppliMontre>) { liste.value = applis }

    @JvmStatic
    fun progression(pourcent: Int) = avancer { it.copy(etape = Etape.Envoi, pourcent = pourcent.coerceIn(0, 100)) }

    @JvmStatic
    fun envoyee(reussi: Boolean) = avancer { it.copy(etape = if (reussi) Etape.Installation else Etape.Refusee, pourcent = 100) }

    @JvmStatic
    fun installee() = avancer { it.copy(etape = Etape.Reussie) }

    @JvmStatic
    fun refusee() = avancer { it.copy(etape = Etape.Refusee) }

    fun sansReponse() = avancer { it.copy(etape = if (it.etape == Etape.Installation) Etape.Incertaine else Etape.Refusee) }
}
