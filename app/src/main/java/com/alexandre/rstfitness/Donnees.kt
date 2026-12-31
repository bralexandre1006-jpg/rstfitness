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

/** [depart] : minutes entre minuit du jour du réveil et le début de la nuit, négatif si elle commence la veille. */
class Nuit(val debut: Long, val depart: Int, val couche: Int, val total: Int, val morceaux: List<Morceau>, val siestes: List<Pair<Int, Int>>) {
    val parPhase: IntArray = IntArray(4) { p -> morceaux.sumOf { if (it.phase.ordinal == p) it.fin - it.debut else 0 } }
    val sommeil: Int = parPhase.drop(1).sum()
    val efficacite: Int = (sommeil * 100f / total.coerceAtLeast(1)).roundToInt()

    /** Éveils entourés de sommeil : le premier et le dernier passage ne comptent pas. */
    val reveils: Int = morceaux.drop(1).dropLast(1).count { it.phase == Phase.Eveil }
    val premierProfond: Int? = morceaux.firstOrNull { it.phase == Phase.Profond }?.debut

    /** Estimation : un cycle se termine par du sommeil paradoxal ; deux passages à moins de 30 min sont le même cycle. */
    val cycles: Int = morceaux.filter { it.phase == Phase.Paradoxal }.let { p -> p.indices.count { it == 0 || p[it].debut - p[it - 1].fin >= 30 } }

    fun phaseA(minute: Int): Morceau? = morceaux.firstOrNull { minute >= it.debut && minute < it.fin }
}

/** Mesures prises pendant la nuit ; [minutes] comptées depuis son début. */
class DetailNuit(val minutes: IntArray, val bpm: IntArray, val souffle: Float?, val oxygene: Int?, val oxygeneBas: Int?) {
    val moyenne: Int? = if (bpm.isEmpty()) null else bpm.average().roundToInt()
    val bas: Int? = bpm.minOrNull()
    val haut: Int? = bpm.maxOrNull()
    val minuteBas: Int? = bas?.let { minutes[bpm.indexOf(it)] }

    /** Moyenne par tranche de 5 minutes : (minute du milieu, bpm). */
    val courbe: List<Pair<Float, Float>> = bpm.indices.groupBy { minutes[it] / 5 }.toSortedMap()
        .map { (t, i) -> t * 5 + 2.5f to i.map { bpm[it] }.average().toFloat() }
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
                .groupBy(::jourDuReveil)
                .mapValues { nuit(it.value) }
        }
    }

    private fun jourDuReveil(s: SleepSession): LocalDate =
        Instant.ofEpochMilli((s.startTime + s.endTime) / 2).atZone(zone).toLocalDateTime().plusHours(6).toLocalDate()

    fun detail(montre: GBDevice, nuit: Nuit): DetailNuit {
        val fin = nuit.debut + nuit.total * 60_000L
        return GBApplication.acquireDbReadOnly().use { db ->
            val c = montre.deviceCoordinator
            val coeur = c.getSampleProvider(montre, db.daoSession)!!
                .getAllActivitySamples((nuit.debut / 1000).toInt(), (fin / 1000).toInt()).filter { it.heartRate in 25..230 }
            val souffles = c.getRespiratoryRateSampleProvider(montre, db.daoSession)?.getAllSamples(nuit.debut, fin).orEmpty()
                .map { it.respiratoryRate }.filter { it > 0 }
            val oxygene = c.getSpo2SampleProvider(montre, db.daoSession)?.getAllSamples(nuit.debut, fin).orEmpty()
                .map { it.spo2 }.filter { it in 50..100 }
            DetailNuit(
                IntArray(coeur.size) { ((coeur[it].timestamp - nuit.debut / 1000) / 60).toInt() }, IntArray(coeur.size) { coeur[it].heartRate },
                if (souffles.isEmpty()) null else souffles.average().toFloat(),
                if (oxygene.isEmpty()) null else oxygene.average().roundToInt(), oxygene.minOrNull(),
            )
        }
    }

    fun nuit(sessions: List<SleepSession>): Nuit {
        val nuit = sessions.maxBy { it.totalSleepDuration }
        fun min(t: Long) = ((t - nuit.startTime) / 60000.0).roundToInt()
        fun horloge(t: Long) = Instant.ofEpochMilli(t).atZone(zone).let { it.hour * 60 + it.minute }
        return Nuit(
            debut = nuit.startTime,
            depart = ((nuit.startTime / 1000 - debut(jourDuReveil(nuit))) / 60).toInt(),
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
