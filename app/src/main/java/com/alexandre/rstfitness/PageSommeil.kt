package com.alexandre.rstfitness

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.YearMonth
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private val COULEURS = listOf(Color(0xFFFF9A62), Color(0xFFDAD5FF), Color(0xFFA79BFF), Color(0xFF6554F0))
private val HAUTEURS = listOf(14f, 28f, 42f, 60f)
private const val RAYON = 112f

/** Partie de la nuit mise en avant : un passage précis, ou toute une phase. */
private sealed interface Focale {
    data class Passage(val i: Int) : Focale
    data class Toute(val phase: Phase) : Focale
}

private fun grandeDuree(m: Int): AnnotatedString = buildAnnotatedString {
    val petit = SpanStyle(Teinte.doux, 22.sp)
    if (m < 60) { append("$m"); withStyle(petit) { append(" min") } }
    else { append("${m / 60}"); withStyle(petit) { append(" h ") }; append(deux(m % 60)) }
}

@Composable
fun PageSommeil(m: Modele, marges: PaddingValues, calendrier: () -> Unit) = Page(marges) {
    Titre("Sommeil")
    BarreJour(m, Teinte.nuit, calendrier)
    val nuit = m.nuits[m.jour]
    val charge = YearMonth.from(m.jour) in m.moisCharges
    var focale by remember(m.jour, nuit) { mutableStateOf<Focale?>(null) }
    if (nuit != null) {
        CadranNuit(nuit, focale) { focale = it }
        if (nuit.siestes.isNotEmpty()) Texte(
            "Sieste " + nuit.siestes.joinToString(", ") { "${heure(it.first)} à ${heure(it.second)}" },
            Modifier.fillMaxWidth().padding(bottom = 4.dp), 14, 700, Teinte.nuit, alignement = TextAlign.Center,
        )
        Carte {
            SousTitre("Tes phases")
            Texte("Touche une phase pour la voir sur le cadran", taille = 14, couleur = Teinte.doux)
            val max = nuit.parPhase.max().coerceAtLeast(1)
            Phase.entries.reversed().forEachIndexed { i, p ->
                LignePhase(p, nuit.parPhase[p.ordinal], max, i, (focale as? Focale.Toute)?.phase == p, m.jour) {
                    focale = if ((focale as? Focale.Toute)?.phase == p) null else Focale.Toute(p)
                }
            }
        }
    } else if (charge || m.montre.lien == Lien.Absente) {
        Vide(
            if (m.montre.lien == Lien.Absente) "Aucune montre reliée" else if (m.jour == m.aujourdhui) "Pas encore de nuit enregistrée" else "Pas de nuit ce jour-là",
            if (m.montre.lien == Lien.Absente) "Relie ta montre depuis la page Cadrans." else "Porte ta montre en dormant, la nuit arrive ici à la synchro du matin.",
        )
    } else Spacer(Modifier.fillMaxWidth().aspectRatio(1f))
    Semaine(m)
}

@Composable
private fun CadranNuit(nuit: Nuit, focale: Focale?, focaliser: (Focale?) -> Unit) {
    val mesure = rememberTextMeasurer()
    val entree = remember(nuit) { Animatable(0f) }
    LaunchedEffect(nuit) { entree.animateTo(1f, tween(1300, easing = LinearEasing)) }
    var doigt by remember { mutableStateOf(false) }
    LaunchedEffect(focale, doigt) { if (focale is Focale.Passage && !doigt) { delay(1800); focaliser(null) } }

    val passage = (focale as? Focale.Passage)?.let { nuit.morceaux.getOrNull(it.i) }
    val phase = passage?.phase ?: (focale as? Focale.Toute)?.phase
    val minutes = when {
        passage != null -> passage.fin - passage.debut
        phase != null -> nuit.parPhase[phase.ordinal]
        else -> nuit.sommeil
    }
    val detail = when {
        passage != null -> "${heure(nuit.couche + passage.debut)} à ${heure(nuit.couche + passage.fin)}"
        phase != null -> "${(minutes * 100f / nuit.total.coerceAtLeast(1)).roundToInt()} % de la nuit"
        else -> "${heure(nuit.couche)} à ${heure(nuit.couche + nuit.total)}"
    }
    val estompe by animateFloatAsState(if (focale != null) .18f else 1f, tween(250), label = "focale")

    Box(
        Modifier.padding(top = 14.dp, bottom = 6.dp).fillMaxWidth(), Alignment.Center,
    ) {
        Canvas(
            Modifier.widthIn(max = 380.dp).fillMaxWidth().aspectRatio(1f)
                .semantics { contentDescription = "Nuit de ${duree(nuit.sommeil)}, de ${heure(nuit.couche)} à ${heure(nuit.couche + nuit.total)}" }
                .pointerInput(nuit) {
                    fun viser(p: Offset): Int? {
                        val a = atan2(p.y - size.height / 2f, p.x - size.width / 2f) + PI / 2
                        val t = (((a / (2 * PI) * 720 - nuit.couche) % 720) + 720) % 720
                        return nuit.morceaux.indexOfFirst { t >= it.debut && t < it.fin }.takeIf { it >= 0 }
                    }
                    awaitEachGesture {
                        val appui = awaitFirstDown()
                        val r = hypot(appui.position.x - size.width / 2f, appui.position.y - size.height / 2f) / size.width * 380
                        if (r < RAYON - 14 || r > 190) return@awaitEachGesture
                        appui.consume()
                        doigt = true
                        focaliser(viser(appui.position)?.let { Focale.Passage(it) })
                        while (true) {
                            val e = awaitPointerEvent().changes.firstOrNull() ?: break
                            if (!e.pressed) break
                            e.consume()
                            focaliser(viser(e.position)?.let { Focale.Passage(it) })
                        }
                        doigt = false
                    }
                },
        ) {
            val u = size.width / 380f
            val c = Offset(size.width / 2, size.height / 2)
            fun rayon(minute: Float, de: Float, a: Float, couleur: Color, epaisseur: Float) {
                val t = minute / 720f * 2 * PI.toFloat() - PI.toFloat() / 2
                val v = Offset(cos(t), sin(t))
                drawLine(couleur, c + v * (de * u), c + v * (a * u), epaisseur * u)
            }
            for (i in 0 until 144) rayon(i * 5f, RAYON, RAYON + if (i % 12 == 0) 9 else 5, if (i % 12 == 0) Color(0xFF4B4B59) else Color(0xFF26262F), 2f)
            val traits = (nuit.total / 4).coerceAtLeast(1)
            var j = 0
            nuit.morceaux.forEachIndexed { i, q ->
                val vise = when (focale) {
                    null -> true
                    is Focale.Passage -> focale.i == i
                    is Focale.Toute -> focale.phase == q.phase
                }
                val p = q.phase.ordinal
                while (j * 4 < q.fin) {
                    val avance = Doucement.transform(((entree.value * 1.6f - j / traits.toFloat()) / .6f).coerceIn(0f, 1f))
                    rayon(nuit.couche + j * 4f + 2, RAYON, RAYON + HAUTEURS[p] * avance, COULEURS[p].copy(alpha = if (vise) 1f else estompe), 3f)
                    j++
                }
            }
            for (h in 0..9 step 3) {
                val t = h / 12f * 2 * PI.toFloat() - PI.toFloat() / 2
                val mot = mesure.measure("$h h", style(13, 600, Teinte.doux))
                drawText(mot, topLeft = c + Offset(cos(t), sin(t)) * ((RAYON - 19) * u) - Offset(mot.size.width / 2f, mot.size.height / 2f))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val couleur = phase?.let { if (it == Phase.Profond) Color(0xFF9D90FF) else COULEURS[it.ordinal] } ?: Teinte.doux
            Texte(phase?.nom ?: "Sommeil", taille = 15, gras = 700, couleur = couleur)
            Texte(grandeDuree(minutes), taille = 44, gras = 800, serre = -.05f, lignes = 1)
            Texte(detail, taille = 14, couleur = Teinte.doux)
        }
    }
}

@Composable
private fun LignePhase(p: Phase, minutes: Int, max: Int, rang: Int, choisie: Boolean, cle: Any, action: () -> Unit) {
    val part = remember(cle) { Animatable(0f) }
    LaunchedEffect(cle, minutes, max) { part.animateTo(minutes / max.toFloat(), tween(900, 100 + rang * 80, Doucement)) }
    Row(Modifier.padding(top = 2.dp).fillMaxWidth().height(44.dp).appui(action = action), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Texte(p.nom, Modifier.width(92.dp), 15, if (choisie) 800 else 600, if (choisie) Teinte.nuit else Color.White, lignes = 1)
        Box(Modifier.weight(1f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(Teinte.carte2)) {
            Box(Modifier.fillMaxWidth(part.value.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(COULEURS[p.ordinal]))
        }
        Texte(duree(minutes), Modifier.width(76.dp), 15, 800, alignement = TextAlign.End, lignes = 1)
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
        SousTitre(if (m.aujourdhui in jours) "Cette semaine" else "Semaine du ${jourDuMois.format(lundi)}")
        Texte("${duree(dormies.average().roundToInt())} par nuit en moyenne", taille = 14, couleur = Teinte.doux)
        Row(Modifier.padding(top = 14.dp).fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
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
