package com.alexandre.rstfitness

import android.provider.Settings
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun animationsActives(): Boolean {
    val contexte = LocalContext.current
    return remember { Settings.Global.getFloat(contexte.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }
}

@Composable
fun Page(marges: PaddingValues, contenu: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(marges), content = contenu)

/** Page qui tient dans l'écran ; elle ne défile que si la hauteur descend sous [min], où elle deviendrait illisible. */
@Composable
fun PageFixe(marges: PaddingValues, min: Dp, contenu: @Composable ColumnScope.() -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val defile = maxHeight < min
    Column(
        (if (defile) Modifier.verticalScroll(rememberScrollState()).height(min) else Modifier.fillMaxSize()).padding(marges), content = contenu,
    )
}

/** Laisse un élément occuper aussi les marges de la page. */
fun Modifier.deborder(marge: Dp) = layout { mesurable, contraintes ->
    val m = marge.roundToPx()
    val p = mesurable.measure(contraintes.offset(horizontal = 2 * m))
    layout(contraintes.constrainWidth(p.width - 2 * m), p.height) { p.place(-m, 0) }
}

@Composable
fun Vide(titre: String, detail: String) = Column(
    Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Teinte.carte).padding(24.dp, 40.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Texte(titre, taille = 18, gras = 800, serre = -.02f, alignement = TextAlign.Center)
    Texte(detail, Modifier.padding(top = 6.dp), 15, couleur = Teinte.doux, alignement = TextAlign.Center)
}

@Composable
fun BarreJour(m: Modele, accent: Color, calendrier: () -> Unit) = Row(
    Modifier.padding(top = 14.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp),
) {
    BoutonIcone(Dessin.gauche, "Jour précédent", Modifier.size(48.dp), actif = m.jour > (m.premierJour ?: m.aujourdhui)) { m.choisir(m.jour.minusDays(1)) }
    Row(
        Modifier.weight(1f).height(48.dp).appui(description = "Choisir un jour, ${nomJour(m.jour, m.aujourdhui)}", action = calendrier)
            .clip(RoundedCornerShape(16.dp)).background(Teinte.carte),
        Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        Trait(Dessin.calendrier, accent, 20.dp)
        Texte(nomJour(m.jour, m.aujourdhui), taille = 16, gras = 800, lignes = 1)
    }
    BoutonIcone(Dessin.droite, "Jour suivant", Modifier.size(48.dp), actif = m.jour < m.aujourdhui) { m.choisir(m.jour.plusDays(1)) }
}

@Composable
fun Feuille(ouverte: Boolean, fermer: () -> Unit, croix: Boolean = false, contenu: @Composable ColumnScope.() -> Unit) {
    val etat = remember { MutableTransitionState(false) }
    etat.targetState = ouverte
    if (!etat.currentState && !etat.targetState) return
    Dialog(fermer, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val fenetre = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { fenetre?.setDimAmount(0f); fenetre?.setWindowAnimations(0) }
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(etat, enter = fadeIn(tween(300)), exit = fadeOut(tween(250))) {
                Box(Modifier.fillMaxSize().background(Color(0xB3050508)).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Fermer", onClick = fermer))
            }
            AnimatedVisibility(
                etat, Modifier.align(Alignment.BottomCenter).statusBarsPadding().padding(top = 56.dp),
                enter = slideInVertically(tween(450, easing = Doucement)) { it }, exit = slideOutVertically(tween(280)) { it },
            ) {
                val glisse = remember { Animatable(0f) }
                val portee = rememberCoroutineScope()
                val seuil = with(LocalDensity.current) { 90.dp.toPx() }
                Column(
                    Modifier.graphicsLayer { translationY = glisse.value }
                        .fillMaxWidth().clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).background(Teinte.carte)
                        .clickable(remember { MutableInteractionSource() }, null) {}.navigationBarsPadding().imePadding().padding(start = 16.dp, end = 16.dp, bottom = 18.dp),
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(if (croix) 60.dp else 28.dp).draggable(
                            rememberDraggableState { d -> portee.launch { glisse.snapTo((glisse.value + d).coerceAtLeast(0f)) } }, Orientation.Vertical,
                            onDragStopped = { v -> if (glisse.value > seuil || v > 1500f) fermer() else portee.launch { glisse.animateTo(0f) } },
                        ),
                    ) {
                        Box(Modifier.align(Alignment.TopCenter).padding(top = 10.dp).size(40.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF4A4A55)))
                        if (croix) BoutonIcone(Dessin.croix, "Fermer", Modifier.align(Alignment.CenterEnd).size(44.dp), fond = Teinte.carte2, action = fermer)
                    }
                    contenu()
                }
            }
        }
    }
}

@Composable
fun Calendrier(m: Modele, coeur: Boolean, ouvert: Boolean, fermer: () -> Unit) = Feuille(ouvert, fermer) {
    val accent = if (coeur) Teinte.coeur else Teinte.nuit
    var mois by remember { mutableStateOf(YearMonth.from(m.jour)) }
    LaunchedEffect(mois) { m.chargerMois(mois) }
    val debut = m.premierJour ?: m.aujourdhui
    Row(verticalAlignment = Alignment.CenterVertically) {
        BoutonIcone(Dessin.gauche, "Mois précédent", Modifier.size(48.dp), fond = Teinte.carte2, actif = mois > YearMonth.from(debut)) { mois = mois.minusMonths(1) }
        Texte(moisAnnee.format(mois).replaceFirstChar { it.uppercase() }, Modifier.weight(1f), 20, 800, serre = -.03f, alignement = TextAlign.Center)
        BoutonIcone(Dessin.droite, "Mois suivant", Modifier.size(48.dp), fond = Teinte.carte2, actif = mois < YearMonth.from(m.aujourdhui)) { mois = mois.plusMonths(1) }
    }
    Row(Modifier.padding(top = 14.dp)) {
        listOf("lun", "mar", "mer", "jeu", "ven", "sam", "dim").forEach { Texte(it, Modifier.weight(1f), 13, couleur = Teinte.doux, alignement = TextAlign.Center) }
    }
    val vides = mois.atDay(1).dayOfWeek.value - 1
    Column(Modifier.padding(top = 4.dp, bottom = 14.dp).height(344.dp), Arrangement.spacedBy(4.dp)) {
        for (s in 0 until (vides + mois.lengthOfMonth() + 6) / 7) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
            for (k in 0 until 7) {
                val n = s * 7 + k - vides + 1
                if (n !in 1..mois.lengthOfMonth()) Spacer(Modifier.weight(1f)) else CaseJour(m, mois.atDay(n), debut, coeur, accent, Modifier.weight(1f)) {
                    m.choisir(mois.atDay(n)); fermer()
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BoutonPlein("Fermer", Modifier.weight(1f), Teinte.carte2, Color.White, fermer)
        BoutonPlein("Aujourd'hui", Modifier.weight(1f), accent) { m.choisir(m.aujourdhui); fermer() }
    }
}

@Composable
private fun CaseJour(m: Modele, j: LocalDate, debut: LocalDate, coeur: Boolean, accent: Color, modifier: Modifier, action: () -> Unit) {
    val possible = j in debut..m.aujourdhui
    val ici = j == m.jour
    val detail = if (!possible) null else if (coeur) m.repos[j]?.toString() else m.nuits[j]?.sommeil?.let { "${it / 60}h${deux(it % 60)}" }
    Column(
        modifier.height(54.dp).appui(possible, action = action).clip(RoundedCornerShape(14.dp)).background(if (ici) accent else Color.Transparent),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        Texte("${j.dayOfMonth}", taille = 16, gras = 800, couleur = if (ici) Teinte.fond else if (possible) Color.White else Color(0xFF5B5B69))
        if (detail != null) Texte(detail, taille = 12, couleur = if (ici) Teinte.fond else accent, serre = -.03f, lignes = 1)
    }
}
