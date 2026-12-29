package com.alexandre.rstfitness

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.sign

private val LARGEUR = 206.dp
private const val TOURS = 2000

@Composable
fun PageCadrans(
    m: Modele, marges: PaddingValues, liaisons: Liaisons, aller: (Int) -> Unit,
    relier: () -> Unit, reglages: () -> Unit, autorisations: () -> Unit,
) {
    val cadrans by m.cadrans.collectAsStateWithLifecycle()
    val masques by CadransMontre.masques.collectAsStateWithLifecycle()
    var ouvert by rememberSaveable { mutableStateOf(false) }
    var applis by rememberSaveable { mutableStateOf(false) }
    var notifs by rememberSaveable { mutableStateOf(false) }
    if (m.montre.lien == Lien.Absente) Page(marges) {
        Entete(m.montre) { ouvert = true }
        PremiereFois(relier, autorisations)
    } else PageFixe(marges, 720.dp) {
        Entete(m.montre) { ouvert = true }
        val liste = cadrans
        when {
            liste == null -> Spacer(Modifier.weight(1f))
            liste.isEmpty() -> SansCadran(m)
            else -> key(liste.map { it.id }) { Carrousel(m, liste) }
        }
        Trio(m, aller)
    }
    Feuille(ouvert, { ouvert = false }, croix = true) {
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
            if (m.montre.lien != Lien.Absente) {
                Liens(liaisons.telephone) { ouvert = false; notifs = true }
                Applis(liaisons)
            }
            if (masques.isNotEmpty()) BoutonPlein(
                if (masques.size == 1) "Réafficher le cadran masqué" else "Réafficher les ${masques.size} cadrans masqués",
                Modifier.padding(top = 10.dp).fillMaxWidth(), Teinte.carte2, Color.White, m::reafficher,
            )
            if (m.montre.lien != Lien.Absente) Entree(Dessin.applis, "Applis de la montre") { ouvert = false; applis = true; m.relireApplis() }
            Entree(Dessin.reglages, "Réglages de la montre", reglages)
        }
    }
    FeuilleApplis(m, applis) { applis = false }
    FeuilleNotifs(liaisons.telephone, notifs) { notifs = false }
}

@Composable
private fun Entree(dessin: String, texte: String, action: () -> Unit) = Row(
    Modifier.padding(top = 10.dp).fillMaxWidth().appui(action = action).clip(RoundedCornerShape(20.dp)).background(Teinte.carte2).padding(18.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Trait(dessin, Teinte.doux, 24.dp)
    Texte(texte, Modifier.weight(1f), 16, 800)
    Trait(Dessin.droite, Teinte.doux, 20.dp)
}

@Composable
private fun FeuilleApplis(m: Modele, ouverte: Boolean, fermer: () -> Unit) {
    var erreur by remember { mutableStateOf<String?>(null) }
    var aSupprimer by remember { mutableStateOf<String?>(null) }
    val lanceur = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) m.installerAppli(uri) { erreur = it } }
    val liste by AppsMontre.liste.collectAsStateWithLifecycle()
    val pose by AppsMontre.pose.collectAsStateWithLifecycle()
    Feuille(ouverte, fermer, croix = true) {
        Texte("Applis de la montre", taille = 22, gras = 800, serre = -.02f)
        Column(Modifier.padding(vertical = 14.dp).weight(1f, false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            val applis = liste
            if (applis.isNullOrEmpty()) Texte(
                if (applis != null) "Aucune appli ajoutée pour le moment."
                else if (m.montre.lien == Lien.Connectee) "Lecture des applis…" else "Connecte ta montre pour voir ses applis.",
                taille = 15, couleur = Teinte.doux,
            )
            else applis.forEach { a ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Teinte.carte2).padding(start = 18.dp, top = 6.dp, end = 6.dp, bottom = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Texte(a.nom.ifBlank { a.id }, Modifier.weight(1f), 16, 800, lignes = 1)
                        BoutonIcone(
                            Dessin.poubelle, "Supprimer ${a.nom}", Modifier.size(48.dp), Teinte.alerte, Teinte.carte2,
                            actif = m.montre.lien == Lien.Connectee && pose?.enCours != true,
                        ) { aSupprimer = if (aSupprimer == a.id) null else a.id }
                    }
                    if (aSupprimer == a.id) Row(Modifier.padding(top = 4.dp, end = 12.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
                        BoutonPlein("Garder", Modifier.weight(1f), Teinte.carte, Color.White) { aSupprimer = null }
                        BoutonPlein("Supprimer", Modifier.weight(1f), Teinte.alerte) { aSupprimer = null; m.supprimerAppli(a) }
                    }
                }
            }
        }
        val etat = erreur ?: pose?.run {
            when (etape) {
                Etape.Demande -> "$nom : la montre se prépare…"
                Etape.Envoi -> "$nom : envoi à la montre… $pourcent %"
                Etape.Installation -> "$nom : installation sur la montre…"
                Etape.Reussie -> "$nom est installée."
                Etape.Refusee -> "$nom n'a pas pu être installée. L'appli n'est peut-être pas faite pour ta montre, ou il manque de la place."
                Etape.Incertaine -> "$nom est envoyée, mais la montre n'a pas confirmé. Regarde si elle y apparaît."
            }
        }
        if (etat != null) Texte(etat, Modifier.padding(bottom = 14.dp), 15, 700)
        if (pose?.enCours != true) BoutonPlein("Ajouter une appli .rpk", Modifier.fillMaxWidth()) { lanceur.launch(arrayOf("*/*")) }
    }
}

@Composable
private fun Entete(montre: Montre, ouvrir: () -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Titre("Cadrans")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (montre.lien == Lien.Connectee) Color(0xFF3DDC84) else Teinte.doux))
            Texte(
                when (montre.lien) {
                    Lien.Absente -> "Aucune montre reliée"
                    Lien.Deconnectee -> "Hors de portée"
                    Lien.Connexion -> "Connexion…"
                    Lien.Connectee -> if (montre.occupee) "Synchro en cours" else "Montre connectée"
                },
                Modifier.padding(start = 7.dp), 14, couleur = Teinte.doux, lignes = 1,
            )
        }
    }
    if (montre.batterie in 0..100) Batterie(montre.batterie)
    BoutonIcone(Dessin.engrenage, "Réglages", Modifier.size(48.dp), action = ouvrir)
}

@Composable
private fun Batterie(niveau: Int) = Column(horizontalAlignment = Alignment.End) {
    Row(Modifier.padding(bottom = 5.dp), Arrangement.spacedBy(3.dp)) {
        val pleins = (niveau + 5) / 10
        repeat(10) {
            Box(
                Modifier.size(5.dp, 18.dp).clip(RoundedCornerShape(2.dp))
                    .background(if (it >= pleins) Teinte.carte2 else if (niveau <= 15) Teinte.coeur else Teinte.citron)
            )
        }
    }
    Texte("Batterie $niveau %", taille = 14, couleur = Teinte.doux, lignes = 1)
}

@Composable
private fun PremiereFois(relier: () -> Unit, autorisations: () -> Unit) {
    Boitier(Modifier.padding(vertical = 96.dp).fillMaxWidth(), null, "Ta montre", 1f)
    Carte {
        SousTitre("Relie ta montre")
        listOf(
            "Dans Gadgetbridge, déconnecte la Redmi Watch 6 et copie sa clé d'authentification.",
            "Autorise le Bluetooth, les notifications et l'activité en arrière-plan.",
            "Choisis ta montre dans la liste, puis colle la clé. Elle reste sur ton téléphone.",
        ).forEachIndexed { i, t ->
            Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(12.dp)) {
                Texte("${i + 1}", Modifier.width(16.dp), 16, 800, Teinte.citron)
                Texte(t, Modifier.weight(1f), 15, couleur = Teinte.doux)
            }
        }
        BoutonPlein("Donner les autorisations", Modifier.padding(top = 18.dp).fillMaxWidth(), Teinte.carte2, Color.White, autorisations)
        BoutonPlein("Chercher ma montre", Modifier.padding(top = 8.dp).fillMaxWidth(), action = relier)
    }
}

/** Taille de la montre pour que son bracelet tienne dans la hauteur libre. */
private fun echelle(hauteur: Dp) = (hauteur / 404.dp).coerceIn(.45f, 1.15f)

@Composable
private fun ColumnScope.SansCadran(m: Modele) {
    val choisir = choixFichiers(m) {}
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
        val e = echelle(maxHeight)
        Boitier(Modifier.graphicsLayer { scaleX = e; scaleY = e }, null, "Aucun cadran", 1f)
    }
    BoutonPlein("Ajouter un cadran .face", Modifier.fillMaxWidth(), action = choisir)
}

@Composable
private fun choixFichiers(m: Modele, fini: (String?) -> Unit): () -> Unit {
    val lanceur = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { m.ajouter(it, fini) }
    return { lanceur.launch(arrayOf("*/*")) }
}

private object Vise { var id: String? = null }

@Composable
private fun ColumnScope.Carrousel(m: Modele, liste: List<Cadran>) {
    val n = liste.size
    val boucle = n >= 3
    val depart = remember { liste.indexOfFirst { it.id == Vise.id }.takeIf { it >= 0 } ?: liste.indexOfFirst { it.actif }.coerceAtLeast(0) }
    val etat = rememberPagerState(if (boucle) TOURS / 2 * n + depart else depart) { if (boucle) TOURS * n else n }
    val portee = rememberCoroutineScope()
    val courant by remember { derivedStateOf { etat.currentPage % n } }
    val cadran = liste[courant]
    Vise.id = cadran.id
    val envoi by m.envoi.collectAsStateWithLifecycle()
    val enCours = envoi as? Envoi.EnCours
    val avance by animateFloatAsState((enCours?.pourcent ?: 0) / 100f, tween(500), label = "envoi")
    var aSupprimer by remember { mutableStateOf<Cadran?>(null) }

    BoxWithConstraints(Modifier.padding(top = 10.dp).deborder(16.dp).weight(1f).fillMaxWidth()) {
        val taille = echelle(maxHeight)
        val large = LARGEUR * taille
        val bord = ((maxWidth - large) / 2).coerceAtLeast(0.dp)
        HorizontalPager(
            etat, Modifier.fillMaxSize(), PaddingValues(horizontal = bord), PageSize.Fixed(large), beyondViewportPageCount = 1,
            flingBehavior = PagerDefaults.flingBehavior(etat, PagerSnapDistance.atMost(5)),
        ) { page ->
            val c = liste[page % n]
            Box(Modifier.fillMaxSize().graphicsLayer {
                val d = page - etat.currentPage - etat.currentPageOffsetFraction
                val e = abs(d).coerceAtMost(1f)
                translationX = -sign(d) * (e * 34 + (abs(d) - 1).coerceIn(0f, 1f) * 60) * density
                rotationY = -sign(d) * e * 34
                cameraDistance = 9 * density
                scaleX = (1 - e * .27f) * taille
                scaleY = scaleX
            }, Alignment.Center) {
                Boitier(
                    Modifier, c.apercu, c.nom, if (enCours?.id == c.id) avance else 1f,
                    voile = { (abs(page - etat.currentPage - etat.currentPageOffsetFraction)).coerceAtMost(1f) * .48f },
                )
            }
        }
    }
    Row(Modifier.padding(top = 8.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BoutonIcone(Dessin.gauche, "Cadran précédent", Modifier.size(48.dp), actif = boucle || courant > 0) {
            portee.launch { etat.animateScrollToPage(etat.currentPage - 1) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Texte(cadran.nom, taille = 24, gras = 800, serre = -.03f, alignement = TextAlign.Center, lignes = 1)
            Texte(
                if (cadran.fichier != null) "Un de tes cadrans" else "Sur la montre",
                taille = 14, couleur = Teinte.doux, alignement = TextAlign.Center, lignes = 1,
            )
        }
        BoutonIcone(Dessin.droite, "Cadran suivant", Modifier.size(48.dp), actif = boucle || courant < n - 1) {
            portee.launch { etat.animateScrollToPage(etat.currentPage + 1) }
        }
    }
    Row(Modifier.padding(vertical = 14.dp).fillMaxWidth(), Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
        repeat(n.coerceAtMost(18)) { i ->
            val la = i == courant.coerceAtMost(17)
            val l by animateDpAsState(if (la) 32.dp else 11.dp, tween(400, easing = Doucement), label = "repere")
            val c by animateColorAsState(if (la) Teinte.citron else Teinte.carte2, label = "repere")
            Box(Modifier.size(l, 4.dp).clip(RoundedCornerShape(2.dp)).background(c))
        }
    }
    val choisir = choixFichiers(m) { id -> if (id != null) Vise.id = id }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        BoutonEnvoi(cadran, enCours, avance, Modifier.weight(1f)) { m.mettre(cadran) }
        if (cadran.fichier != null || cadran.supprimable) {
            BoutonIcone(Dessin.poubelle, "Supprimer ce cadran", Modifier.size(56.dp), Teinte.alerte, actif = enCours == null) { aSupprimer = cadran }
        } else {
            BoutonIcone(Dessin.masquer, "Masquer ce cadran", Modifier.size(56.dp), Teinte.doux, actif = enCours == null) { m.masquer(cadran) }
        }
        BoutonIcone(Dessin.plus, "Ajouter un cadran", Modifier.size(56.dp), Teinte.citron, actif = enCours == null, action = choisir)
    }

    Feuille(aSupprimer != null, { aSupprimer = null }) {
        val c = remember { aSupprimer }
        Texte("Supprimer ${c?.nom} ?", taille = 22, gras = 800, serre = -.02f)
        Texte(
            if (c?.surMontre == true && c.fichier != null) "Il sera retiré de ta montre et de l'app."
            else if (c?.surMontre == true) "Il sera retiré de ta montre." else "Il sera retiré de l'app. Ton fichier d'origine reste sur le téléphone.",
            Modifier.padding(top = 4.dp, bottom = 16.dp), 15, couleur = Teinte.doux,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BoutonPlein("Garder", Modifier.weight(1f), Teinte.carte2, Color.White) { aSupprimer = null }
            BoutonPlein("Supprimer", Modifier.weight(1f), Teinte.alerte) { c?.let(m::supprimer); aSupprimer = null }
        }
    }
}

@Composable
private fun BoutonEnvoi(c: Cadran, enCours: Envoi.EnCours?, avance: Float, modifier: Modifier, action: () -> Unit) {
    val fond by animateColorAsState(if (enCours != null) Color(0xFF5C6B24) else if (c.actif) Teinte.carte else Teinte.citron, label = "bouton")
    Box(
        modifier.height(56.dp).appui(enCours == null && !c.actif, action = action).clip(RoundedCornerShape(18.dp)).background(fond),
        Alignment.Center,
    ) {
        if (enCours != null) {
            val texte = "Envoi à la montre… ${enCours.pourcent} %"
            Texte(texte, taille = 17, gras = 800, lignes = 1)
            Box(
                Modifier.fillMaxSize().drawWithContent {
                    drawContext.canvas.save()
                    drawContext.canvas.clipRect(0f, 0f, size.width * avance, size.height)
                    drawContent()
                    drawContext.canvas.restore()
                }.background(Teinte.citron), Alignment.Center,
            ) { Texte(texte, taille = 17, gras = 800, couleur = Teinte.fond, lignes = 1) }
        } else {
            Texte(
                if (c.actif) "Sur ta montre" else "Mettre sur ma montre", taille = 17, gras = 800,
                couleur = if (c.actif) Teinte.citron else Teinte.fond, lignes = 1,
            )
        }
    }
}

@Composable
private fun image(fichier: File?): ImageBitmap? {
    val assets = LocalContext.current.assets
    return produceState<ImageBitmap?>(null, fichier, fichier?.lastModified()) {
        value = fichier?.path?.let { chemin ->
            withContext(Dispatchers.IO) {
                val fourni = chemin.removePrefix(CadransPerso.ASSETS + "/")
                (if (fourni == chemin) BitmapFactory.decodeFile(chemin) else assets.open(fourni).use(BitmapFactory::decodeStream))?.asImageBitmap()
            }
        }
    }.value
}

private val bracelet = Brush.horizontalGradient(0f to Color(0xFF17171D), .22f to Color(0xFF2A2A33), .78f to Color(0xFF25252D), 1f to Color(0xFF141419))
private val metal = Brush.linearGradient(0f to Color(0xFF74747F), .3f to Color(0xFF33333C), .7f to Color(0xFF202027), 1f to Color(0xFF4A4A55))

@Composable
private fun Boitier(modifier: Modifier, apercu: File?, nom: String, avance: Float, voile: () -> Float = { 0f }) {
    val dessin = image(apercu)
    Box(modifier.semantics { contentDescription = "Cadran $nom" }, Alignment.Center) {
        Box(
            Modifier.requiredSize(LARGEUR, 244.dp).drawWithContent {
                val m = 27.dp.toPx()
                val h = 92.dp.toPx()
                val r = androidx.compose.ui.geometry.CornerRadius(16.dp.toPx())
                val l = Size(size.width - 2 * m, h)
                drawRoundRect(bracelet, Offset(m, 14.dp.toPx() - h), l, r)
                drawRoundRect(bracelet, Offset(m, size.height - 14.dp.toPx()), l, r)
                drawRoundRect(Color(0xFF55555F), Offset(size.width - 1.dp.toPx(), size.height * .34f), Size(8.dp.toPx(), 44.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
                drawContent()
                val v = voile()
                if (v > 0) {
                    val o = Offset(0f, 14.dp.toPx() - h)
                    drawRect(Teinte.fond.copy(alpha = v), o, Size(size.width + 7.dp.toPx(), size.height + 2 * (h - 14.dp.toPx())))
                }
            }.clip(RoundedCornerShape(52.dp)).background(metal).border(1.5.dp, Color(0xFF8A8A96), RoundedCornerShape(52.dp)).padding(9.dp),
        ) {
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(43.dp)).background(Color.Black).drawWithContent {
                    drawContent()
                    if (avance < 1f) {
                        val y = size.height * avance
                        drawRect(Color.Black.copy(alpha = .78f), Offset(0f, y), Size(size.width, size.height - y))
                        drawRect(Teinte.citron, Offset(0f, y - 1.dp.toPx()), Size(size.width, 3.dp.toPx()))
                    }
                }, Alignment.Center,
            ) {
                if (dessin != null) Image(dessin, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                else if (apercu == null) Texte(nom, Modifier.padding(14.dp), 20, 800, Teinte.doux, -.02f, TextAlign.Center, 3)
            }
        }
    }
}

@Composable
private fun Trio(m: Modele, aller: (Int) -> Unit) {
    val nuit = m.nuits[m.aujourdhui]
    val coeur = m.coeurs[m.aujourdhui]
    val bpm = m.direct ?: coeur?.bpm?.lastOrNull()
    Row(Modifier.padding(top = 12.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Tuile("Pas", m.pas?.let(::nombre) ?: "–", (m.pas ?: 0) / m.butPas.toFloat(), Teinte.citron, Modifier.weight(1f), null)
        Tuile("Sommeil", nuit?.let { duree(it.sommeil) } ?: "–", (nuit?.sommeil ?: 0) / 480f, Teinte.nuit, Modifier.weight(1f)) { aller(1) }
        Tuile("Cœur", bpm?.let { "$it bpm" } ?: "–", (bpm ?: 0) / 190f, Teinte.coeur, Modifier.weight(1f)) { aller(2) }
    }
}

@Composable
private fun Tuile(nom: String, valeur: String, part: Float, couleur: Color, modifier: Modifier, action: (() -> Unit)?) {
    val p by animateFloatAsState(part.coerceIn(0f, 1f), tween(900, easing = Doucement), label = "tuile")
    Column(
        modifier.then(if (action != null) Modifier.appui(action = action) else Modifier)
            .clip(RoundedCornerShape(20.dp)).background(Teinte.carte).padding(12.dp, 13.dp),
    ) {
        Texte(nom, taille = 14, couleur = Teinte.doux, lignes = 1)
        Texte(valeur, taille = 20, gras = 800, serre = -.035f, lignes = 1)
        Box(Modifier.padding(top = 9.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Teinte.carte2)) {
            Box(Modifier.fillMaxWidth(p).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(couleur))
        }
    }
}

@Composable
private fun Liens(t: Telephone, choisir: () -> Unit) = Column(Modifier.padding(bottom = 26.dp)) {
    var demande by remember { mutableStateOf(false) }
    SousTitre("Téléphone et montre")
    Appli(
        "Notifications",
        if (!t.acces) "Autorise RST Fitness à les lire" else if (t.notifications) "Envoyées sur ta montre" else "Coupées sur ta montre",
        Dessin.cloche, Teinte.citron, t.notifications,
    ) { if (t.acces) t.envoyer(!t.notifications) else demande = true }
    if (t.notifications) Row(
        Modifier.padding(top = 12.dp).fillMaxWidth().height(48.dp).appui(action = choisir).clip(RoundedCornerShape(16.dp)).background(Teinte.carte2).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Texte("Choisir les notifications", Modifier.weight(1f), 15, 700)
        Trait(Dessin.droite, Teinte.doux, 18.dp)
    }
    val pret = t.demarrage == Telephone.Demarrage.Pret
    Row(
        Modifier.padding(top = 14.dp).fillMaxWidth().appui(!pret) { t.autoriserDemarrage() },
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Trait(Dessin.marche, if (pret) Teinte.citron else Teinte.alerte, 26.dp, 2.2f)
        Column(Modifier.weight(1f)) {
            Texte("Connexion automatique", taille = 17, gras = 800)
            Texte(
                when (t.demarrage) {
                    Telephone.Demarrage.Pret -> "Dès que tu allumes et déverrouilles ton téléphone"
                    Telephone.Demarrage.SansDemarrage -> "Touche ici et active le démarrage automatique de RST Fitness"
                    Telephone.Demarrage.SansArrierePlan -> "Touche ici pour l'autoriser à rester actif en arrière-plan"
                },
                taille = 14, couleur = Teinte.doux,
            )
        }
        if (!pret) Trait(Dessin.droite, Teinte.doux, 20.dp)
    }
    Feuille(demande, { demande = false }) {
        SousTitre("Accès aux notifications")
        Texte("Active RST Fitness dans la page qui s'ouvre. Tes notifications vont seulement à ta montre.", Modifier.padding(top = 6.dp), 15, couleur = Teinte.doux)
        Texte("Le réglage est grisé ? Ouvre les infos de l'appli, touche les trois points en haut, puis « Autoriser les paramètres restreints ».", Modifier.padding(top = 10.dp, bottom = 18.dp), 15, couleur = Teinte.doux)
        BoutonPlein("Ouvrir l'accès", Modifier.fillMaxWidth()) { demande = false; t.ouvrirAcces() }
        BoutonPlein("Infos de l'appli", Modifier.padding(top = 8.dp).fillMaxWidth(), Teinte.carte2, Color.White) { t.ouvrirInfos() }
    }
}

@Composable
private fun Applis(l: Liaisons) = Column(Modifier.padding(bottom = 12.dp)) {
    SousTitre("Applis reliées")
    Appli("Focus", l.texteFocus, Dessin.pouls, Teinte.citron, l.focus, l::basculerFocus)
    Appli("Breezy Weather", l.texteMeteo, Dessin.nuage, Color(0xFFFFC24A), l.meteo, l::basculerMeteo)
    val s by MessagesFocus.suivi.collectAsStateWithLifecycle()
    Texte("App Focus sur la montre", Modifier.padding(top = 18.dp), 15, 800)
    Texte("Envoyé : ${s.envoye ?: "rien"}\nReçu : ${s.recu ?: "rien"}\nDemande de la montre : ${s.demande ?: "aucune"}\nCommandes inconnues : ${s.inconnues ?: "aucune"}", Modifier.padding(top = 2.dp), 13, couleur = Teinte.doux)
}

@Composable
private fun Appli(nom: String, detail: String, dessin: String, couleur: Color, actif: Boolean, basculer: () -> Unit) = Row(
    Modifier.padding(top = 14.dp).fillMaxWidth().appui(role = androidx.compose.ui.semantics.Role.Switch, action = basculer)
        .semantics { contentDescription = "$nom, ${if (actif) "activé" else "désactivé"}. $detail" },
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Box(Modifier.graphicsLayer { alpha = if (actif) 1f else .35f }) { Trait(dessin, couleur, 26.dp, 2.2f) }
    Column(Modifier.weight(1f)) {
        Texte(nom, taille = 17, gras = 800)
        Texte(detail, taille = 14, couleur = Teinte.doux)
    }
    Bascule(actif)
}

@Composable
fun Bascule(actif: Boolean) {
    val fond by animateColorAsState(if (actif) Teinte.citron else Teinte.carte2, label = "bascule")
    val x by animateDpAsState(if (actif) 24.dp else 4.dp, androidx.compose.animation.core.spring(.6f, 500f), label = "bascule")
    Box(Modifier.size(50.dp, 30.dp).clip(CircleShape).background(fond), Alignment.CenterStart) {
        Box(Modifier.offset(x = x).size(22.dp).clip(CircleShape).background(if (actif) Teinte.fond else Color(0xFF8A8A99)))
    }
}
