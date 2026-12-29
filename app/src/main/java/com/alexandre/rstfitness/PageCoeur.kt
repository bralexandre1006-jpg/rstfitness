package com.alexandre.rstfitness

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private class Zone(val nom: String, val plage: String, val couleur: Color)

private val ZONES = listOf(
    Zone("Repos", "moins de 70", Color(0xFF5C5C6E)), Zone("Actif", "70 à 99", Color(0xFFFFB3A8)),
    Zone("Cardio", "100 à 139", Color(0xFFFF5F6D)), Zone("Intense", "140 et plus", Color.White),
)

@Composable
fun PageCoeur(m: Modele, marges: PaddingValues, visible: Boolean, calendrier: () -> Unit) = PageFixe(marges, 760.dp) {
    Titre("Cœur")
    BarreJour(m, Teinte.coeur, calendrier)
    val c = m.coeurs[m.jour]
    val auj = m.jour == m.aujourdhui
    val bpm = if (auj) m.direct ?: c?.bpm?.lastOrNull() else c?.moyenne?.takeIf { it > 0 }
    val legende = when {
        bpm == null -> "Pas de mesure"
        !auj -> "bpm en moyenne"
        m.direct != null -> "bpm en ce moment"
        else -> "bpm à ${heure(c!!.minutes.last())}"
    }
    BoxWithConstraints(Modifier.deborder(16.dp).fillMaxWidth().weight(1f).padding(horizontal = 16.dp)) {
        val k = (maxHeight / 292.dp).coerceIn(.3f, 1.1f)
        CoeurEnFil(bpm ?: 0, visible, Modifier.align(Alignment.CenterEnd).offset(x = 30.dp * k).size(345.dp * k))
        Column(Modifier.align(Alignment.BottomStart).padding(bottom = 14.dp)) {
            if (bpm != null) Texte("$bpm", taille = (140 * k).roundToInt().coerceIn(48, 100), gras = 800, serre = -.06f, lignes = 1)
            Texte(legende, taille = 14, couleur = Teinte.doux)
        }
    }
    if (c == null || c.vide) {
        if (c != null || m.montre.lien == Lien.Absente) Vide(
            if (m.montre.lien == Lien.Absente) "Aucune montre reliée" else "Aucune mesure ce jour-là",
            if (m.montre.lien == Lien.Absente) "Relie ta montre depuis la page Cadrans." else "Les mesures arrivent à chaque synchro, environ toutes les 15 minutes.",
        )
        return@PageFixe
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Teinte.ligne))
    Row(Modifier.padding(vertical = 14.dp).fillMaxWidth()) {
        listOf("Au repos" to c.repos, "Moyenne" to c.moyenne, "Maximum" to c.max).forEachIndexed { i, (nom, v) ->
            val vu by animateIntAsState(v ?: 0, tween(800, easing = Doucement), label = nom)
            Row(Modifier.weight(1f)) {
                if (i > 0) Box(Modifier.padding(end = 15.dp).width(1.dp).height(54.dp).background(Teinte.ligne))
                Column {
                    Texte(nom, taille = 14, couleur = Teinte.doux, lignes = 1)
                    Texte(if (v == null) "–" else "$vu", taille = 28, gras = 800, serre = -.04f, lignes = 1)
                }
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Teinte.ligne))
    var vue by rememberSaveable { mutableIntStateOf(0) }
    Carte {
        Onglets(vue) { vue = it }
        Column(Modifier.padding(top = 12.dp).height(178.dp)) {
            when (vue) {
                0 -> Journee(c)
                1 -> Zones(c)
                else -> AuRepos(m)
            }
        }
    }
}

@Composable
private fun Onglets(vue: Int, choisir: (Int) -> Unit) =
    Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(15.dp)).background(Teinte.carte2).padding(4.dp)) {
        listOf("Journée", "Zones", "7 jours").forEachIndexed { i, nom ->
            val fond by animateColorAsState(if (i == vue) Teinte.coeur else Color.Transparent, tween(250), label = "onglet")
            Box(
                Modifier.weight(1f).fillMaxHeight().semantics { selected = i == vue }.appui(role = Role.Tab) { choisir(i) }
                    .clip(RoundedCornerShape(12.dp)).background(fond),
                Alignment.Center,
            ) { Texte(nom, taille = 15, gras = 800, couleur = if (i == vue) Teinte.fond else Teinte.doux, lignes = 1) }
        }
    }

@Composable
private fun Zones(c: JourCoeur) {
    val total = c.zones.sum()
    Row(Modifier.padding(bottom = 6.dp).fillMaxWidth().height(34.dp), Arrangement.spacedBy(3.dp)) {
        c.zones.forEachIndexed { i, z ->
            if (z > 0) Box(Modifier.weight(maxOf(z.toFloat(), total * .025f)).fillMaxHeight().clip(RoundedCornerShape(7.dp)).background(ZONES[i].couleur))
        }
    }
    ZONES.forEachIndexed { i, z ->
        Row(Modifier.padding(top = 11.dp).fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).clip(RoundedCornerShape(4.dp)).background(z.couleur))
            Texte(z.nom, Modifier.weight(1f), 15)
            Texte(z.plage, taille = 14, couleur = Teinte.doux)
            Texte(duree(c.zones[i]), Modifier.width(78.dp), 15, 800, alignement = androidx.compose.ui.text.style.TextAlign.End, lignes = 1)
        }
    }
}

@Composable
private fun ColumnScope.Journee(c: JourCoeur) {
    val pic = c.tranches.withIndex().filter { it.value != null }.maxBy { it.value!!.last }
    var vise by remember(c) { mutableStateOf<Int?>(null) }
    val v = vise
    Texte(
        if (v != null) c.tranches[v]?.let { "${heure(v * 20)} : entre ${it.first} et ${it.last} bpm" } ?: "${heure(v * 20)} : pas de mesure"
        else "Pic à ${pic.value!!.last} bpm vers ${heure(pic.index * 20)}",
        Modifier.padding(bottom = 8.dp), 15, 700, Teinte.doux, lignes = 1,
    )
    val mesure = rememberTextMeasurer()
    val entree = remember(c) { Animatable(0f) }
    LaunchedEffect(c) { entree.animateTo(1f, tween(1100, easing = LinearEasing)) }
    val bas = minOf(45, c.tranches.filterNotNull().minOf { it.first } - 5)
    val haut = maxOf(150, c.max + 10)
    Canvas(
        Modifier.fillMaxWidth().weight(1f).semantics { contentDescription = "Rythme cardiaque de la journée, de ${c.bpm.min()} à ${c.max} bpm" }
            .pointerInput(c) {
                fun tranche(x: Float) = (x / (size.width - 32.dp.toPx()) * 72).toInt().coerceIn(0, 71)
                detectHorizontalDragGestures({ vise = tranche(it.x) }, { vise = null }, { vise = null }) { e, _ -> e.consume(); vise = tranche(e.position.x) }
            }
            .pointerInput(c) { detectTapGestures(onPress = { vise = (it.x / (size.width - 32.dp.toPx()) * 72).toInt().coerceIn(0, 71); tryAwaitRelease(); vise = null }) },
    ) {
        val l = size.width - 32.dp.toPx()
        val h = size.height - 28.dp.toPx()
        fun y(b: Number) = h - (b.toFloat() - bas) / (haut - bas) * (h - 8.dp.toPx())
        val petit = style(13, 600, Teinte.doux)
        for (b in listOf(60, 100, 140)) {
            drawLine(Teinte.ligne, Offset(0f, y(b)), Offset(l, y(b)), 1.dp.toPx())
            val mot = mesure.measure("$b", petit)
            drawText(mot, topLeft = Offset(size.width - mot.size.width, y(b) - mot.size.height / 2))
        }
        val pas = l / 72
        val large = pas * .62f
        c.tranches.forEachIndexed { i, r ->
            if (r == null) return@forEachIndexed
            val k = Doucement.transform(((entree.value * 1.7f - i / 72f) / .7f).coerceIn(0f, 1f))
            val milieu = (y(r.first) + y(r.last)) / 2
            val taille = maxOf(large, y(r.first) - y(r.last)) * k
            drawRoundRect(ZONES[JourCoeur.zone((r.first + r.last) / 2)].couleur, Offset(i * pas, milieu - taille / 2), Size(large, taille), CornerRadius(large / 2))
        }
        listOf(0, 6, 12, 18, 24).forEachIndexed { i, t ->
            val mot = mesure.measure("$t h", petit)
            val x = t / 24f * l - if (i == 0) 0f else if (i == 4) mot.size.width.toFloat() else mot.size.width / 2f
            drawText(mot, topLeft = Offset(x, h + 9.dp.toPx()))
        }
        if (v != null) drawLine(Color.White, Offset((v + .31f) * pas, 0f), Offset((v + .31f) * pas, h + 2.dp.toPx()), 1.5.dp.toPx())
    }
}

@Composable
private fun ColumnScope.AuRepos(m: Modele) {
    val jours = List(7) { m.jour.minusDays(6L - it) }
    val points = jours.mapIndexedNotNull { i, j -> m.repos[j]?.let { i to it } }
    if (points.size < 2) {
        Box(Modifier.fillMaxWidth().weight(1f), Alignment.Center) {
            Texte("Il faut au moins deux jours de mesures pour suivre ton rythme au repos.", taille = 15, couleur = Teinte.doux, alignement = androidx.compose.ui.text.style.TextAlign.Center)
        }
        return
    }
    val mesure = rememberTextMeasurer()
    val dernier = points.last()
    val ecart = (points.dropLast(1).map { it.second }.average() - dernier.second).roundToInt()
    val entree = remember(m.jour) { Animatable(0f) }
    LaunchedEffect(m.jour) { entree.animateTo(1f, tween(900, easing = Doucement)) }
    Texte(
        if (ecart == 0) "Au repos, comme les jours d'avant" else "Au repos, ${abs(ecart)} bpm de ${if (ecart > 0) "moins" else "plus"} qu'avant",
        taille = 15, gras = 700, couleur = Teinte.doux, lignes = 1,
    )
    Canvas(Modifier.fillMaxWidth().weight(1f).semantics { contentDescription = "Rythme au repos sur 7 jours : " + points.joinToString { "${it.second}" } }) {
        val u = 1.dp.toPx()
        val bas = points.minOf { it.second }
        val etendue = maxOf(4, points.maxOf { it.second } - bas)
        fun x(i: Int) = 16 * u + i * (size.width - 32 * u) / 6
        val sol = size.height - 36 * u
        fun y(v: Int) = sol - (v - bas) / etendue.toFloat() * (sol - 44 * u)
        val ligne = Path()
        points.forEachIndexed { k, (i, v) -> if (k == 0) ligne.moveTo(x(i), y(v)) else ligne.lineTo(x(i), y(v)) }
        drawPath(ligne, Color(0xFF6A3440), entree.value, Stroke(3 * u, join = StrokeJoin.Round))
        points.forEach { (i, v) ->
            val fin = i == dernier.first
            drawCircle(if (fin) Teinte.coeur else Color(0xFFB9606C), (if (fin) 8 else 5) * u * entree.value, Offset(x(i), y(v)))
            val mot = mesure.measure("$v", if (fin) style(17, 800) else style(13, 600, Teinte.doux))
            drawText(mot, topLeft = Offset(x(i) - mot.size.width / 2, y(v) - 14 * u - mot.size.height))
        }
        jours.forEachIndexed { i, j ->
            val mot = mesure.measure(jourCourt.format(j).removeSuffix("."), style(13, 600, Teinte.doux))
            drawText(mot, topLeft = Offset(x(i) - mot.size.width / 2, size.height - mot.size.height))
        }
    }
}

private const val TRANCHES = 17
private const val POINTS = 72
private val CONTOUR = FloatArray((POINTS + 1) * 2).also {
    for (i in 0..POINTS) {
        val a = i / POINTS.toDouble() * 2 * PI
        it[i * 2] = (16 * sin(a).pow(3)).toFloat()
        it[i * 2 + 1] = (-(13 * cos(a) - 5 * cos(2 * a) - 2 * cos(3 * a) - cos(4 * a)) - 2.5).toFloat()
    }
}

/** Cœur en tranches empilées, qui bat au rythme affiché. */
@Composable
private fun CoeurEnFil(bpm: Int, visible: Boolean, modifier: Modifier) {
    val rythme by rememberUpdatedState(bpm)
    var temps by remember { mutableFloatStateOf(0f) }
    var phase by remember { mutableFloatStateOf(0f) }
    val anime = animationsActives()
    LaunchedEffect(visible, anime) {
        if (!visible || !anime) return@LaunchedEffect
        var avant = withFrameNanos { it }
        while (true) withFrameNanos {
            val dt = ((it - avant) / 1e9f).coerceAtMost(.06f)
            avant = it
            temps += dt
            phase = (phase + dt * rythme / 60f).let { p -> p - floor(p) }
        }
    }
    val chemin = remember { Path() }
    Canvas(modifier) {
        val e = size.width / 960f
        val bat = if (rythme == 0) 0f else .085f * exp(-(phase - .1f).pow(2) / .0035f) + .045f * exp(-(phase - .3f).pow(2) / .005f)
        val angle = sin(temps / 2.6f) * .75f + .25f
        val cx = cos(angle)
        val sx = sin(angle)
        for (j in 0 until TRANCHES) {
            val q = (if (cx > 0) j else TRANCHES - 1 - j) / (TRANCHES - 1f) * 2 - 1
            val s = sqrt(1 - q * q * .94f)
            val z = q * 9.5f
            chemin.rewind()
            for (i in 0..POINTS) {
                val px = CONTOUR[i * 2] * s
                val x = px * cx + z * sx
                val d = z * cx - px * sx
                val p = 21 * (1 + bat) * (1 + d * .011f)
                val fx = (480 + x * p) * e
                val fy = (480 + (CONTOUR[i * 2 + 1] * s + abs(q) * 1.5f) * p) * e
                if (i == 0) chemin.moveTo(fx, fy) else chemin.lineTo(fx, fy)
            }
            chemin.close()
            val f = (q + 1) / 2
            drawPath(chemin, Color(0x800B0B0F))
            drawPath(chemin, Color((90 + 165 * f) / 255, (30 + 65 * f) / 255, (44 + 65 * f) / 255), style = Stroke((2.5f + 2.5f * f) * e, join = StrokeJoin.Round))
        }
    }
}
