package com.alexandre.rstfitness

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import nodomain.freeyourgadget.gadgetbridge.R
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

object Teinte {
    val fond = Color(0xFF0B0B0F)
    val carte = Color(0xFF16161D)
    val carte2 = Color(0xFF22222B)
    val ligne = Color(0xFF2C2C37)
    val doux = Color(0xFF9C9CAC)
    val citron = Color(0xFFD7FF3A)
    val nuit = Color(0xFFA79BFF)
    val coeur = Color(0xFFFF5F6D)
    val alerte = Color(0xFFFF7A85)
}

@OptIn(ExperimentalTextApi::class)
val Jakarta = FontFamily(
    listOf(600, 700, 800).map {
        Font(R.font.plus_jakarta_sans, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
    }
)

val Doucement = CubicBezierEasing(.22f, 1f, .36f, 1f)

fun style(taille: Int, gras: Int = 600, couleur: Color = Color.White, serre: Float = 0f) = TextStyle(
    color = couleur, fontSize = taille.sp, fontWeight = FontWeight(gras), fontFamily = Jakarta,
    letterSpacing = serre.em, lineHeight = 1.3.em, fontFeatureSettings = "tnum",
)

@Composable
fun Texte(
    texte: String, modifier: Modifier = Modifier, taille: Int = 16, gras: Int = 600, couleur: Color = Color.White,
    serre: Float = 0f, alignement: TextAlign = TextAlign.Start, lignes: Int = Int.MAX_VALUE,
) = Texte(AnnotatedString(texte), modifier, taille, gras, couleur, serre, alignement, lignes)

@Composable
fun Texte(
    texte: AnnotatedString, modifier: Modifier = Modifier, taille: Int = 16, gras: Int = 600, couleur: Color = Color.White,
    serre: Float = 0f, alignement: TextAlign = TextAlign.Start, lignes: Int = Int.MAX_VALUE,
) = BasicText(
    texte, modifier, style(taille, gras, couleur, serre).copy(textAlign = alignement),
    maxLines = lignes, overflow = TextOverflow.Ellipsis,
)

@Composable
fun Titre(texte: String, modifier: Modifier = Modifier) = Texte(texte, modifier, 32, 800, serre = -.035f)

@Composable
fun SousTitre(texte: String, modifier: Modifier = Modifier) = Texte(texte, modifier, 18, 800, serre = -.02f)

fun Modifier.appui(actif: Boolean = true, role: Role = Role.Button, description: String? = null, action: () -> Unit) = composed {
    val source = remember { MutableInteractionSource() }
    val presse by source.collectIsPressedAsState()
    val taille by animateFloatAsState(if (presse) .96f else 1f, spring(stiffness = 900f), label = "appui")
    graphicsLayer { scaleX = taille; scaleY = taille }
        .clickable(source, null, actif, role = role, onClick = action)
        .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
}

@Composable
fun Trait(dessin: String, couleur: Color, taille: Dp = 22.dp, epaisseur: Float = 2.4f) {
    val chemin = remember(dessin) { PathParser().parsePathString(dessin).toPath(Path()) }
    Canvas(Modifier.size(taille)) {
        scale(size.width / 24f, size.height / 24f, androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(chemin, couleur, style = Stroke(epaisseur, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

object Dessin {
    const val gauche = "M15 5l-7 7 7 7"
    const val droite = "M9 5l7 7-7 7"
    const val plus = "M12 5v14M5 12h14"
    const val croix = "M6 6l12 12M18 6L6 18"
    const val loupe = "M11 4.500a6.500 6.500 0 1 0 0 13 6.500 6.500 0 0 0 0-13zM16 16l4 4"
    const val telephone = "M6.500 4h3l1.500 4-2 1.500a11 11 0 0 0 5.500 5.500l1.500-2 4 1.500v3a2 2 0 0 1-2.200 2A16.500 16.500 0 0 1 4.500 6.200 2 2 0 0 1 6.500 4z"
    const val poubelle = "M4 7h16M9 7V4h6v3M6.5 7l1 13h9l1-13"
    const val masquer = "M3 12s3.500-6 9-6 9 6 9 6-3.500 6-9 6-9-6-9-6zM12 9.500a2.500 2.500 0 1 0 0 5 2.500 2.500 0 0 0 0-5zM4.500 4.500l15 15"
    const val applis = "M5 5h5v5H5zM14 5h5v5h-5zM5 14h5v5H5zM14 14h5v5h-5z"
    const val calendrier = "M7.5 5h9a4 4 0 0 1 4 4v7.500a4 4 0 0 1-4 4h-9a4 4 0 0 1-4-4V9a4 4 0 0 1 4-4zM3.500 10h17M8 2.500V6M16 2.500V6"
    const val pouls = "M4 12h4l2.500-7 4 14 2.500-7h3"
    const val nuage = "M7 18.500h9.500a4 4 0 0 0 .6-7.950 5.500 5.500 0 0 0-10.600-1A4.500 4.500 0 0 0 7 18.500z"
    const val montre = "M9.500 6h5a3.500 3.500 0 0 1 3.500 3.500v5a3.500 3.500 0 0 1-3.500 3.500h-5a3.500 3.500 0 0 1-3.500-3.500v-5a3.500 3.500 0 0 1 3.500-3.500zM9 6V2.500h6V6M9 18v3.500h6V18"
    const val lune = "M20 14.500A8.500 8.500 0 0 1 9.500 4a8.500 8.500 0 1 0 10.500 10.500z"
    const val coeur = "M12 20.500S3.500 15.500 3.500 9.300A4.600 4.600 0 0 1 12 6.800a4.600 4.600 0 0 1 8.500 2.500c0 6.200-8.500 11.200-8.500 11.200z"
    const val reglages = "M4 7h9M19 7h1M4 17h1M11 17h9M16 4.500a2.500 2.500 0 1 0 0 5 2.500 2.500 0 0 0 0-5zM8 14.500a2.500 2.500 0 1 0 0 5 2.500 2.500 0 0 0 0-5z"
    const val engrenage = "M10.300 3h3.400l.6 2.600 1.900 1.100 2.550-.8 1.700 2.950-1.950 1.800v2.200l1.950 1.800-1.700 2.950-2.550-.8-1.900 1.100-.6 2.600h-3.400l-.6-2.600-1.900-1.100-2.550.8-1.700-2.950 1.950-1.800v-2.200l-1.950-1.800 1.700-2.950 2.550.8 1.900-1.100zM12 8.950a3 3 0 1 0 0 6 3 3 0 0 0 0-6z"
    const val cloche = "M6 16.500V11a6 6 0 0 1 12 0v5.500l1.500 2h-15zM10 21.500h4"
    const val marche = "M12 3v8M7 6.500a7.500 7.500 0 1 0 10 0"
    const val synchro = "M20 11a8 8 0 0 0-14.500-3.500M4 4v4h4M4 13a8 8 0 0 0 14.500 3.500M20 20v-4h-4"
}

@Composable
fun BoutonIcone(dessin: String, description: String, modifier: Modifier = Modifier, couleur: Color = Color.White, fond: Color = Teinte.carte, actif: Boolean = true, action: () -> Unit) =
    Box(
        modifier.appui(actif, description = description, action = action).graphicsLayer { alpha = if (actif) 1f else .3f }
            .clip(RoundedCornerShape(16.dp)).background(fond),
        Alignment.Center,
    ) { Trait(dessin, couleur) }

@Composable
fun BoutonPlein(texte: String, modifier: Modifier = Modifier, fond: Color = Teinte.citron, couleur: Color = Teinte.fond, action: () -> Unit) =
    Box(
        modifier.height(52.dp).appui(action = action).clip(RoundedCornerShape(16.dp)).background(fond).padding(horizontal = 12.dp),
        Alignment.Center,
    ) { Texte(texte, taille = 16, gras = 800, couleur = couleur, alignement = TextAlign.Center, lignes = 1) }

@Composable
fun Carte(modifier: Modifier = Modifier, contenu: @Composable ColumnScope.() -> Unit) =
    Column(modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Teinte.carte).padding(18.dp), content = contenu)

fun deux(n: Int) = n.toString().padStart(2, '0')
fun duree(minutes: Int) = if (minutes < 60) "$minutes min" else "${minutes / 60} h ${deux(minutes % 60)}"
fun nombre(n: Int): String = String.format(Locale.FRANCE, "%,d", n)
fun heure(minutes: Int) = "${deux((minutes / 60) % 24)}:${deux(minutes % 60)}"

private val jourMois = DateTimeFormatter.ofPattern("EEE d MMMM", Locale.FRANCE)
val moisAnnee: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRANCE)
val jourCourt: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.FRANCE)
val jourDuMois: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM", Locale.FRANCE)

fun nomJour(jour: LocalDate, aujourdhui: LocalDate) = when (jour) {
    aujourdhui -> "Aujourd'hui"
    aujourdhui.minusDays(1) -> "Hier"
    else -> jourMois.format(jour)
}
