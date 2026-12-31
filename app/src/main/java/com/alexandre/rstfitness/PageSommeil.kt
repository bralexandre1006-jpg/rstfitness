package com.alexandre.rstfitness

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private val COULEURS = listOf(Color(0xFFFF9A62), Color(0xFFDAD5FF), Color(0xFFA79BFF), Color(0xFF6554F0))
private val VOIE = 40.dp
private val ETIQUETTE = 84.dp
private val POULS = 74.dp

private fun claire(p: Phase) = if (p == Phase.Profond) Color(0xFF9D90FF) else COULEURS[p.ordinal]

private fun grandeDuree(m: Int): AnnotatedString = buildAnnotatedString {
    val petit = SpanStyle(Teinte.doux, 26.sp)
    if (m < 60) { append("$m"); withStyle(petit) { append(" min") } }
    else { append("${m / 60}"); withStyle(petit) { append(" h ") }; append(deux(m % 60)) }
}

@Composable
fun PageSommeil(m: Modele, marges: PaddingValues, calendrier: () -> Unit) = Page(marges) {
    Titre("Sommeil")
    BarreJour(m, Teinte.nuit, calendrier)
    val nuit = m.nuits[m.jour]
    val charge = YearMonth.from(m.jour) in m.moisCharges
    if (nuit != null) {
        val detail = m.details[m.jour]
        val avant = m.habitude(m.jour)
        var phase by remember(m.jour) { mutableStateOf<Phase?>(null) }
        var vise by remember(m.jour) { mutableStateOf<Int?>(null) }
        EnTete(nuit, detail, avant, phase, vise)
        Trace(nuit, detail, phase, vise, { phase = if (phase == it) null else it }) { vise = it }
        if (nuit.siestes.isNotEmpty()) Texte(
            "Sieste " + nuit.siestes.joinToString(", ") { "${heure(it.first)} à ${heure(it.second)}" },
            Modifier.padding(top = 14.dp), 15, 700, Teinte.nuit,
        )
        Repartition(nuit, avant)
        Chiffres(nuit, detail, m.repos[m.jour])
    } else if (charge || m.montre.lien == Lien.Absente) {
        Vide(
            if (m.montre.lien == Lien.Absente) "Aucune montre reliée" else if (m.jour == m.aujourdhui) "Pas encore de nuit enregistrée" else "Pas de nuit ce jour-là",
            if (m.montre.lien == Lien.Absente) "Relie ta montre depuis la page Cadrans." else "Porte ta montre en dormant, la nuit arrive ici à la synchro du matin.",
        )
    } else Spacer(Modifier.fillMaxWidth().height(380.dp))
    Semaine(m)
}

@Composable
private fun EnTete(nuit: Nuit, detail: DetailNuit?, avant: List<Nuit>, phase: Phase?, vise: Int?) {
    val passage = vise?.let { nuit.phaseA(it) }
    val vue = passage?.phase ?: phase
    val bpm = vise?.let { v -> detail?.courbe?.minByOrNull { abs(it.first - v) }?.takeIf { abs(it.first - v) < 15 }?.second?.roundToInt() }
    val ligne = when {
        passage != null -> "${heure(nuit.couche + passage.debut)} à ${heure(nuit.couche + passage.fin)}" + if (bpm != null) ", $bpm bpm" else ""
        phase != null -> nuit.morceaux.count { it.phase == phase }.let { if (it > 1) "en $it passages" else "en un seul passage" }
        else -> "${heure(nuit.couche)} à ${heure(nuit.couche + nuit.total)}"
    }
    Row(Modifier.padding(top = 18.dp, bottom = 12.dp).fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Texte(vue?.nom ?: "Temps dormi", taille = 15, gras = 700, couleur = vue?.let(::claire) ?: Teinte.doux, lignes = 1)
            Texte(grandeDuree(passage?.let { it.fin - it.debut } ?: phase?.let { nuit.parPhase[it.ordinal] } ?: nuit.sommeil), taille = 52, gras = 800, serre = -.05f, lignes = 1)
        }
        Column(Modifier.padding(bottom = 9.dp), horizontalAlignment = Alignment.End) {
            Texte(ligne, taille = 15, gras = 700, lignes = 1)
            if (vue == null && avant.isNotEmpty()) {
                val ecart = nuit.sommeil - avant.map { it.sommeil }.average().roundToInt()
                Texte(if (abs(ecart) < 5) "comme d'habitude" else "${duree(abs(ecart))} de ${if (ecart > 0) "plus" else "moins"} que d'habitude", taille = 14, couleur = Teinte.doux, lignes = 1)
            }
        }
    }
}

/** Phases sur quatre voies et rythme cardiaque dessous, sur la même échelle de temps. */
@Composable
private fun Trace(nuit: Nuit, detail: DetailNuit?, phase: Phase?, vise: Int?, choisir: (Phase) -> Unit, viser: (Int?) -> Unit) = Row(Modifier.fillMaxWidth()) {
    val pouls = detail?.courbe.orEmpty().size > 1
    Column(Modifier.width(ETIQUETTE)) {
        Phase.entries.forEach { p ->
            Column(Modifier.fillMaxWidth().height(VOIE).appui(description = "${p.nom}, ${duree(nuit.parPhase[p.ordinal])}") { choisir(p) }, Arrangement.Center) {
                Texte(p.nom, taille = 14, gras = 800, couleur = if (phase == null || phase == p) claire(p) else Teinte.doux, lignes = 1)
                Texte(duree(nuit.parPhase[p.ordinal]), taille = 13, couleur = Teinte.doux, lignes = 1)
            }
        }
        if (pouls) Column(Modifier.height(POULS), Arrangement.Center) {
            Texte("Cœur", taille = 14, gras = 800, couleur = Teinte.coeur, lignes = 1)
            Texte("${detail!!.bas} à ${detail.haut}", taille = 13, couleur = Teinte.doux, lignes = 1)
        }
    }
    val mesure = rememberTextMeasurer()
    val entree = remember(nuit.debut) { Animatable(0f) }
    LaunchedEffect(nuit.debut) { entree.animateTo(1f, tween(1100, easing = Doucement)) }
    var doigt by remember { mutableStateOf(false) }
    LaunchedEffect(vise, doigt) { if (vise != null && !doigt) { delay(2200); viser(null) } }
    val estompe by animateFloatAsState(if (phase != null) .2f else 1f, tween(250), label = "phase")
    val hauteur = VOIE * 4 + (if (pouls) POULS else 0.dp) + 24.dp
    Canvas(
        Modifier.weight(1f).height(hauteur)
            .semantics { contentDescription = "Nuit de ${duree(nuit.sommeil)}, de ${heure(nuit.couche)} à ${heure(nuit.couche + nuit.total)}" }
            .pointerInput(nuit) {
                fun minute(x: Float) = (x / size.width * nuit.total).toInt().coerceIn(0, nuit.total - 1)
                detectHorizontalDragGestures({ doigt = true; viser(minute(it.x)) }, { doigt = false }, { doigt = false }) { e, _ -> e.consume(); viser(minute(e.position.x)) }
            }
            .pointerInput(nuit) { detectTapGestures { viser((it.x / size.width * nuit.total).toInt().coerceIn(0, nuit.total - 1)) } },
    ) {
        val u = 1.dp.toPx()
        val voie = VOIE.toPx()
        val sol = size.height - 24 * u
        fun x(minute: Number) = minute.toFloat() / nuit.total * size.width
        for (i in 1..4) drawLine(Color(0xFF1D1D25), Offset(0f, i * voie), Offset(size.width, i * voie), u)
        val premiere = (60 - nuit.couche % 60) % 60
        val pas = if (nuit.total > 330) 120 else 60
        for (t in premiere until nuit.total step 60) {
            val h = (nuit.couche + t) / 60 % 24
            if (h % (pas / 60) != 0) continue
            drawLine(Color(0xFF1D1D25), Offset(x(t), 0f), Offset(x(t), sol), u)
            val mot = mesure.measure("$h h", style(13, 600, Teinte.doux))
            drawText(mot, topLeft = Offset((x(t) - mot.size.width / 2f).coerceIn(0f, size.width - mot.size.width), sol + 6 * u))
        }
        clipRect(right = size.width * entree.value) {
            nuit.morceaux.zipWithNext { a, b ->
                val (haut, bas) = listOf(a.phase.ordinal, b.phase.ordinal).sorted()
                drawLine(Color(0xFF3A3A48).copy(alpha = estompe), Offset(x(b.debut), haut * voie + voie / 2), Offset(x(b.debut), bas * voie + voie / 2), 1.5f * u)
            }
            nuit.morceaux.forEach { q ->
                val large = maxOf(3 * u, x(q.fin - q.debut))
                drawRoundRect(
                    COULEURS[q.phase.ordinal].copy(alpha = if (phase == null || phase == q.phase) 1f else estompe),
                    Offset(x(q.debut), q.phase.ordinal * voie + 8 * u), Size(large, voie - 16 * u), CornerRadius(minOf(5 * u, large / 2)),
                )
            }
            if (pouls) {
                val points = detail!!.courbe
                val bas = points.minOf { it.second }
                val etendue = maxOf(12f, points.maxOf { it.second } - bas)
                fun y(b: Float) = sol - 14 * u - (b - bas) / etendue * (POULS.toPx() - 28 * u)
                val ligne = Path()
                points.forEachIndexed { i, (t, b) -> if (i == 0 || t - points[i - 1].first > 20) ligne.moveTo(x(t), y(b)) else ligne.lineTo(x(t), y(b)) }
                drawPath(ligne, Teinte.coeur, style = Stroke(2 * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        if (vise != null) drawLine(Color.White, Offset(x(vise), 0f), Offset(x(vise), sol), 1.5f * u)
    }
}

@Composable
private fun Repartition(nuit: Nuit, avant: List<Nuit>) = Carte {
    SousTitre("Répartition")
    val total = nuit.total.coerceAtLeast(1)
    Row(Modifier.padding(top = 14.dp, bottom = 4.dp).fillMaxWidth().height(28.dp), Arrangement.spacedBy(3.dp)) {
        Phase.entries.reversed().forEach { p ->
            val n = nuit.parPhase[p.ordinal]
            if (n > 0) Box(Modifier.weight(maxOf(n.toFloat(), total * .015f)).fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(COULEURS[p.ordinal]))
        }
    }
    Phase.entries.reversed().forEach { p ->
        Row(Modifier.padding(top = 12.dp).fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).clip(RoundedCornerShape(4.dp)).background(COULEURS[p.ordinal]))
            Texte(p.nom, taille = 15, lignes = 1)
            val ecart = if (avant.isEmpty()) null else nuit.parPhase[p.ordinal] - avant.map { it.parPhase[p.ordinal] }.average().roundToInt()
            Texte(
                if (ecart == null) "" else if (abs(ecart) < 5) "comme d'habitude" else "${duree(abs(ecart))} de ${if (ecart > 0) "plus" else "moins"}",
                Modifier.weight(1f), 14, couleur = Teinte.doux, alignement = TextAlign.End, lignes = 1,
            )
            Texte("${(nuit.parPhase[p.ordinal] * 100f / total).roundToInt()} %", Modifier.width(52.dp), 16, 800, alignement = TextAlign.End, lignes = 1)
        }
    }
}

@Composable
private fun Chiffres(nuit: Nuit, detail: DetailNuit?, repos: Int?) = Carte {
    SousTitre("En détail")
    val cases = buildList {
        add(Triple("Efficacité", "${nuit.efficacite} %", "du temps passé à dormir"))
        add(Triple("Réveils", "${nuit.reveils}", if (nuit.parPhase[0] > 0) "${duree(nuit.parPhase[0])} en tout" else "aucun éveil mesuré"))
        if (nuit.cycles > 0) add(Triple("Cycles", "${nuit.cycles}", "estimation"))
        nuit.premierProfond?.let { add(Triple("Premier profond", duree(it), "après l'endormissement")) }
        detail?.moyenne?.let { add(Triple("Cœur en dormant", "$it bpm", if (repos != null) "$repos au repos ce jour-là" else "en moyenne")) }
        detail?.bas?.let { add(Triple("Cœur au plus bas", "$it bpm", "à ${heure(nuit.couche + detail.minuteBas!!)}")) }
        detail?.souffle?.let { add(Triple("Respiration", String.format(Locale.FRANCE, "%.1f", it), "souffles par minute")) }
        detail?.oxygene?.let { add(Triple("Oxygène", "$it %", "${detail.oxygeneBas} % au plus bas")) }
    }
    cases.chunked(2).forEachIndexed { i, rang ->
        if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Teinte.ligne))
        Row(Modifier.padding(vertical = 13.dp).fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
            rang.forEach { (nom, valeur, note) ->
                Column(Modifier.weight(1f)) {
                    Texte(nom, taille = 14, couleur = Teinte.doux, lignes = 1)
                    Texte(valeur, taille = 26, gras = 800, serre = -.04f, lignes = 1)
                    Texte(note, taille = 13, couleur = Teinte.doux, lignes = 2)
                }
            }
            if (rang.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun Semaine(m: Modele) {
    val lundi = m.jour.minusDays(m.jour.dayOfWeek.value - 1L)
    val jours = List(7) { lundi.plusDays(it.toLong()) }
    val dormies = jours.mapNotNull { m.nuits[it]?.sommeil }
    if (dormies.isEmpty()) return
    val echelle = maxOf(600, dormies.max())
    Carte {
        var horaires by rememberSaveable { mutableStateOf(false) }
        SousTitre(if (m.aujourdhui in jours) "Cette semaine" else "Semaine du ${jourDuMois.format(lundi)}")
        Row(Modifier.padding(top = 12.dp).fillMaxWidth().height(44.dp).clip(RoundedCornerShape(15.dp)).background(Teinte.carte2).padding(4.dp)) {
            listOf(false to "Durée", true to "Horaires").forEach { (h, nom) ->
                val fond by animateColorAsState(if (h == horaires) Teinte.nuit else Color.Transparent, tween(250), label = "onglet")
                Box(
                    Modifier.weight(1f).fillMaxHeight().semantics { selected = h == horaires }.appui(role = Role.Tab) { horaires = h }
                        .clip(RoundedCornerShape(12.dp)).background(fond),
                    Alignment.Center,
                ) { Texte(nom, taille = 15, gras = 800, couleur = if (h == horaires) Teinte.fond else Teinte.doux, lignes = 1) }
            }
        }
        if (horaires) { Horaires(m, jours); return@Carte }
        Texte("${duree(dormies.average().roundToInt())} par nuit en moyenne", Modifier.padding(top = 12.dp), 14, couleur = Teinte.doux)
        Row(Modifier.padding(top = 6.dp).fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
            jours.forEach { j ->
                val n = m.nuits[j]
                val ici = j == m.jour
                val monte = remember(lundi) { Animatable(0f) }
                LaunchedEffect(lundi, n != null) { if (n != null) monte.animateTo(1f, tween(700, easing = Doucement)) }
                Column(
                    Modifier.weight(1f).height(196.dp).appui(n != null, description = n?.let { "${nomJour(j, m.aujourdhui)}, ${duree(it.sommeil)}" }) { m.choisir(j) }
                        .clip(RoundedCornerShape(14.dp)).background(if (ici) Teinte.carte2 else Color.Transparent).padding(vertical = 8.dp),
                    Arrangement.Bottom, Alignment.CenterHorizontally,
                ) {
                    val c = if (ici) Color.White else Teinte.doux
                    if (n != null) {
                        Texte("${n.sommeil / 60}h${deux(n.sommeil % 60)}", taille = 12, couleur = c, serre = -.03f, lignes = 1)
                        listOf(Phase.Paradoxal, Phase.Leger, Phase.Profond).forEach { p ->
                            Box(
                                Modifier.padding(top = 2.dp).width(22.dp).height((n.parPhase[p.ordinal] * 122f / echelle * monte.value).dp)
                                    .clip(RoundedCornerShape(4.dp)).background(COULEURS[p.ordinal])
                            )
                        }
                    }
                    Texte(jourCourt.format(j).removeSuffix("."), Modifier.padding(top = 6.dp), 13, couleur = c, lignes = 1)
                }
            }
        }
    }
}

/** Du coucher au lever, chaque jour sur la même échelle d'heures. */
@Composable
private fun Horaires(m: Modele, jours: List<LocalDate>) {
    val nuits = jours.mapNotNull { m.nuits[it] }
    val coucher = nuits.map { it.depart }.average()
    val lever = nuits.map { it.depart + it.total }.average()
    val ecart = nuits.map { abs(it.depart - coucher) }.average().roundToInt()
    fun moment(minutes: Double) = heure(minutes.roundToInt().mod(1440))
    Texte(
        "${moment(coucher)} à ${moment(lever)} en moyenne" + if (nuits.size < 2) "" else ", coucher à ${duree(ecart)} près",
        Modifier.padding(top = 12.dp), 14, couleur = Teinte.doux,
    )
    val haut = nuits.minOf { it.depart }.floorDiv(60) * 60
    val bas = -(-nuits.maxOf { it.depart + it.total }).floorDiv(60) * 60
    val mesure = rememberTextMeasurer()
    val entree = remember(jours.first()) { Animatable(0f) }
    LaunchedEffect(jours.first()) { entree.animateTo(1f, tween(700, easing = Doucement)) }
    Canvas(
        Modifier.padding(top = 14.dp).fillMaxWidth().height(188.dp)
            .semantics { contentDescription = "Horaires de la semaine, coucher vers ${moment(coucher)}, lever vers ${moment(lever)}" }
            .pointerInput(jours) {
                detectTapGestures {
                    val i = ((it.x - 38.dp.toPx()) / (size.width - 38.dp.toPx()) * 7).toInt()
                    jours.getOrNull(i)?.takeIf { j -> it.x > 38.dp.toPx() && m.nuits[j] != null }?.let(m::choisir)
                }
            },
    ) {
        val u = 1.dp.toPx()
        val marge = 38 * u
        val sol = size.height - 26 * u
        fun y(minute: Int) = 8 * u + (minute - haut) / (bas - haut).toFloat() * (sol - 8 * u)
        val pas = if (bas - haut > 720) 240 else if (bas - haut > 360) 120 else 60
        for (t in haut..bas step pas) {
            drawLine(Teinte.ligne, Offset(marge, y(t)), Offset(size.width, y(t)), u)
            val mot = mesure.measure("${t.mod(1440) / 60} h", style(13, 600, Teinte.doux))
            drawText(mot, topLeft = Offset(0f, y(t) - mot.size.height / 2))
        }
        val large = (size.width - marge) / 7
        jours.forEachIndexed { i, j ->
            val ici = j == m.jour
            val centre = marge + (i + .5f) * large
            m.nuits[j]?.let { n ->
                val a = y(n.depart)
                drawRoundRect(if (ici) Teinte.nuit else Color(0xFF4F4A78), Offset(centre - 11 * u, a), Size(22 * u, (y(n.depart + n.total) - a) * entree.value), CornerRadius(6 * u))
            }
            val mot = mesure.measure(jourCourt.format(j).removeSuffix("."), style(13, 600, if (ici) Color.White else Teinte.doux))
            drawText(mot, topLeft = Offset(centre - mot.size.width / 2f, size.height - mot.size.height))
        }
    }
}
