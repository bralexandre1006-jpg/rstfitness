package com.alexandre.rstfitness

import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice

/** Textes de la notification permanente. */
object Avis {
    /** Couleur de fond de l'icône dans le volet, là où le téléphone en met une. */
    const val COULEUR = 0xFF17181D.toInt()

    /** Nom choisi par l'utilisateur, sinon « REDMI Watch 6 B46A » devient « Redmi Watch 6 ». */
    @JvmStatic
    fun nom(m: GBDevice): String = m.alias?.takeIf { it.isNotBlank() }
        ?: m.name.orEmpty().replace(Regex("\\s+[0-9A-F]{4}$"), "").replace("REDMI", "Redmi")

    @JvmStatic
    fun etat(m: GBDevice): String {
        val batterie = m.getBatteryLevel(0)
        return when {
            m.isInitialized -> if (batterie in 0..100) "Connectée · $batterie\u00A0%" else "Connectée"
            m.state <= GBDevice.State.WAITING_FOR_SCAN -> "Déconnectée"
            else -> "Connexion…"
        }
    }
}
