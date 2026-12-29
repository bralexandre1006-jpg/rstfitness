package com.alexandre.rstfitness

import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.model.ActivityKind
import nodomain.freeyourgadget.gadgetbridge.model.DailyTotals
import nodomain.freeyourgadget.gadgetbridge.model.SleepSession
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.GregorianCalendar
import kotlin.math.roundToInt

enum class Phase(val nom: String) { Eveil("Éveil"), Paradoxal("Paradoxal"), Leger("Léger"), Profond("Profond") }

/** [debut] et [fin] en minutes depuis le début de la nuit. */
data class Morceau(val phase: Phase, val debut: Int, val fin: Int)

class Nuit(val couche: Int, val total: Int, val morceaux: List<Morceau>, val siestes: List<Pair<Int, Int>>) {
    val parPhase: IntArray = IntArray(4) { p -> morceaux.sumOf { if (it.phase.ordinal == p) it.fin - it.debut else 0 } }
    val sommeil: Int = parPhase.drop(1).sum()
}

class JourCoeur(val minutes: IntArray, val bpm: IntArray, val repos: Int?) {
    val vide get() = bpm.isEmpty()
    val moyenne = if (bpm.isEmpty()) 0 else bpm.average().roundToInt()
    val max = bpm.maxOrNull() ?: 0

    /** Minimum et maximum par tranche de 20 minutes, null sans mesure. */
    val tranches: List<IntRange?> = buildList {
        var i = 0
        for (t in 0 until 72) {
            var bas = Int.MAX_VALUE
            var haut = 0
            while (i < bpm.size && minutes[i] < (t + 1) * 20) {
                bas = minOf(bas, bpm[i]); haut = maxOf(haut, bpm[i]); i++
            }
            add(if (haut == 0) null else bas..haut)
        }
    }

    /**
     * Minutes par zone. Une mesure compte jusqu'à la suivante, dans la limite de deux fois l'écart
     * habituel, pour ne pas inventer du temps quand la montre n'était pas portée.
     */
    val zones: IntArray = IntArray(4).also { z ->
        if (bpm.size > 1) {
            val ecarts = IntArray(bpm.size - 1) { minutes[it + 1] - minutes[it] }
            val limite = maxOf(1, ecarts.sorted()[ecarts.size / 2] * 2)
            for (i in bpm.indices) z[zone(bpm[i])] += minOf(ecarts.getOrElse(i) { limite / 2 }, limite)
        }
    }

    companion object {
        fun zone(bpm: Int) = when {
            bpm < 70 -> 0
            bpm < 100 -> 1
            bpm < 140 -> 2
            else -> 3
        }
    }
}

/** Lectures dans la base de Gadgetbridge. À appeler hors du fil d'interface. */
object Donnees {
    private val zone: ZoneId get() = ZoneId.systemDefault()

    private fun debut(jour: LocalDate) = jour.atStartOfDay(zone).toEpochSecond()

    /** Une nuit appartient au jour du réveil : son milieu tombe entre 18 h la veille et 18 h ce jour. */
    fun nuits(montre: GBDevice, de: LocalDate, a: LocalDate): Map<LocalDate, Nuit> {
        val t0 = de.minusDays(1).atTime(18, 0).atZone(zone).toEpochSecond().toInt()
        val t1 = a.atTime(18, 0).atZone(zone).toEpochSecond().toInt()
        return GBApplication.acquireDbReadOnly().use { db ->
            montre.deviceCoordinator.getSleepSessionProvider(montre, db.daoSession).getSleepSessionsCenteredIn(t0, t1)
                .groupBy { Instant.ofEpochMilli((it.startTime + it.endTime) / 2).atZone(zone).toLocalDateTime().plusHours(6).toLocalDate() }
                .mapValues { nuit(it.value) }
        }
    }

    fun nuit(sessions: List<SleepSession>): Nuit {
        val nuit = sessions.maxBy { it.totalSleepDuration }
        fun min(t: Long) = ((t - nuit.startTime) / 60000.0).roundToInt()
        fun horloge(t: Long) = Instant.ofEpochMilli(t).atZone(zone).let { it.hour * 60 + it.minute }
        return Nuit(
            couche = horloge(nuit.startTime),
            total = min(nuit.endTime),
            morceaux = nuit.stages.map { Morceau(phase(it.kind), min(it.startTime), min(it.endTime)) }.filter { it.fin > it.debut },
            siestes = (sessions - nuit).sortedBy { it.startTime }.map { horloge(it.startTime) to horloge(it.endTime) },
        )
    }

    private fun phase(kind: ActivityKind) = when (kind) {
        ActivityKind.AWAKE_SLEEP -> Phase.Eveil
        ActivityKind.REM_SLEEP -> Phase.Paradoxal
        ActivityKind.DEEP_SLEEP -> Phase.Profond
        else -> Phase.Leger
    }

    fun coeur(montre: GBDevice, jour: LocalDate): JourCoeur {
        val t0 = debut(jour)
        val repos = repos(montre, jour, jour)[jour]
        val mesures = GBApplication.acquireDbReadOnly().use { db ->
            montre.deviceCoordinator.getSampleProvider(montre, db.daoSession)!!
                .getAllActivitySamples(t0.toInt(), (debut(jour.plusDays(1)) - 1).toInt())
                .filter { it.heartRate in 25..230 }
                .map { ((it.timestamp - t0) / 60).toInt() to it.heartRate }
        }
        return JourCoeur(IntArray(mesures.size) { mesures[it].first }, IntArray(mesures.size) { mesures[it].second }, repos)
    }

    fun repos(montre: GBDevice, de: LocalDate, a: LocalDate): Map<LocalDate, Int> = GBApplication.acquireDbReadOnly().use { db ->
        montre.deviceCoordinator.getHeartRateRestingSampleProvider(montre, db.daoSession)
            ?.getAllSamples(debut(de) * 1000, debut(a.plusDays(1)) * 1000 - 1).orEmpty()
            .filter { it.heartRate > 0 }
            .associate { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() to it.heartRate }
    }

    fun pas(montre: GBDevice, jour: LocalDate): Int = GBApplication.acquireDbReadOnly().use { db ->
        DailyTotals.getDailyStepsForDevice(montre, GregorianCalendar.from(jour.atStartOfDay(zone)), db).toInt()
    }

    fun premierJour(montre: GBDevice): LocalDate? = GBApplication.acquireDbReadOnly().use { db ->
        montre.deviceCoordinator.getSampleProvider(montre, db.daoSession)?.firstActivitySample
            ?.let { Instant.ofEpochSecond(it.timestamp.toLong()).atZone(zone).toLocalDate() }
    }
}
