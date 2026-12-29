package com.alexandre.rstfitness

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import java.time.LocalDate

/** Total du jour compté par la montre : il inclut les pas déjà relevés par une autre app, absents de la base. */
object PasMontre {
    data class Releve(val adresse: String, val jour: Long, val pas: Int)

    @Volatile var surReponse: (() -> Unit)? = null
    val dernier = MutableStateFlow<Releve?>(null)

    private val prefs get() = GBApplication.app().getSharedPreferences("rst", Context.MODE_PRIVATE)

    fun charger() {
        val p = prefs
        dernier.value = p.getString("pas_montre", null)?.let { Releve(it, p.getLong("pas_jour", 0), p.getInt("pas_total", 0)) }
    }

    @JvmStatic
    fun recu(adresse: String, pas: Int) {
        val r = Releve(adresse, LocalDate.now().toEpochDay(), pas)
        surReponse?.invoke()
        if (r == dernier.value) return
        dernier.value = r
        prefs.edit { putString("pas_montre", adresse).putLong("pas_jour", r.jour).putInt("pas_total", pas) }
    }

    fun duJour(adresse: String?, jour: LocalDate) = dernier.value?.takeIf { it.adresse == adresse && it.jour == jour.toEpochDay() }?.pas
}
