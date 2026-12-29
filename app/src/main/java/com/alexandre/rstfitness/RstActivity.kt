package com.alexandre.rstfitness

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color as CouleurAndroid
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.activities.ControlCenterv2
import nodomain.freeyourgadget.gadgetbridge.activities.PermissionsActivity
import nodomain.freeyourgadget.gadgetbridge.activities.discovery.DiscoveryActivityV2
import nodomain.freeyourgadget.gadgetbridge.util.healthconnect.HealthConnectWorkoutSync

class RstActivity : ComponentActivity() {
    private val modele: Modele by viewModels()
    private val demandeSante = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { liaisons.permissionsRecues(it) }
    private val liaisons: Liaisons by lazy { Liaisons(applicationContext, modele::adresse) { demandeSante.launch(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(CouleurAndroid.TRANSPARENT), SystemBarStyle.dark(CouleurAndroid.TRANSPARENT))
        super.onCreate(savedInstanceState)
        setContent {
            Ecran(
                modele, liaisons,
                relier = { startActivity(Intent(this, DiscoveryActivityV2::class.java)) },
                reglages = { startActivity(Intent(this, ControlCenterv2::class.java)) },
                autorisations = { startActivity(Intent(this, PermissionsActivity::class.java)) },
            )
        }
    }
}

private class Onglet(val nom: String, val dessin: String, val couleur: Color)

private val ONGLETS = listOf(
    Onglet("Cadrans", Dessin.montre, Teinte.citron), Onglet("Sommeil", Dessin.lune, Teinte.nuit), Onglet("Cœur", Dessin.coeur, Teinte.coeur),
)

@Composable
private fun Ecran(m: Modele, liaisons: Liaisons, relier: () -> Unit, reglages: () -> Unit, autorisations: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    var calendrier by rememberSaveable { mutableStateOf(false) }
    val portee = rememberCoroutineScope()
    BackHandler(page != 0) { page = 0 }

    LifecycleResumeEffect(Unit) {
        m.revenir()
        portee.launch { liaisons.relire() }
        onPauseOrDispose { }
    }
    val local = LocalBroadcastManager.getInstance(androidx.compose.ui.platform.LocalContext.current)
    DisposableEffect(Unit) {
        val r = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { portee.launch { liaisons.relire() } } }
        local.registerReceiver(r, IntentFilter(HealthConnectWorkoutSync.ACTION_STATE_CHANGED).apply { addAction(GBApplication.ACTION_NEW_DATA) })
        onDispose { local.unregisterReceiver(r) }
    }
    LifecycleResumeEffect(page, m.jour, m.montre.lien) {
        m.ecouter(page == 2 && m.jour == m.aujourdhui)
        onPauseOrDispose { m.ecouter(false) }
    }

    val sens = LocalLayoutDirection.current
    val bords = WindowInsets.safeDrawing.asPaddingValues()
    val bas = bords.calculateBottomPadding()
    val marges = PaddingValues(
        bords.calculateStartPadding(sens) + 16.dp, bords.calculateTopPadding() + 18.dp,
        bords.calculateEndPadding(sens) + 16.dp, bas + 116.dp,
    )
    Box(Modifier.fillMaxSize().background(Teinte.fond)) {
        AnimatedContent(
            page, Modifier.fillMaxSize(),
            transitionSpec = {
                val cote = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(450, easing = Doucement)) { it / 8 * cote } + fadeIn(tween(300))) togetherWith
                    (slideOutHorizontally(tween(450, easing = Doucement)) { -it / 8 * cote } + fadeOut(tween(200)))
            },
            label = "page",
        ) { p ->
            when (p) {
                0 -> PageCadrans(m, marges, liaisons, { page = it }, relier, reglages, autorisations)
                1 -> PageSommeil(m, marges) { calendrier = true }
                else -> PageCoeur(m, marges, page == 2) { calendrier = true }
            }
        }
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(bas + 104.dp)
                .background(Brush.verticalGradient(0f to Color.Transparent, .55f to Teinte.fond))
        )
        Box(
            Modifier.fillMaxWidth().height(bords.calculateTopPadding() + 12.dp)
                .background(Brush.verticalGradient(.75f to Teinte.fond, 1f to Color.Transparent))
        )
        Barre(page, Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = bas + 14.dp)) { page = it }
        Message(m, Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = bas + 96.dp))
    }
    Calendrier(m, page == 2, calendrier) { calendrier = false }
}

@Composable
private fun Barre(page: Int, modifier: Modifier, choisir: (Int) -> Unit) =
    BoxWithConstraints(modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xFF1B1B23)).padding(6.dp)) {
        val large = maxWidth / 3
        val x by animateFloatAsState(page.toFloat(), spring(.72f, 380f), label = "onglet")
        val fond by animateColorAsState(ONGLETS[page].couleur, tween(400), label = "onglet")
        Box(Modifier.graphicsLayer { translationX = x * large.toPx() }.width(large).fillMaxHeight().clip(RoundedCornerShape(22.dp)).background(fond))
        Row(Modifier.fillMaxSize()) {
            ONGLETS.forEachIndexed { i, o ->
                val c by animateColorAsState(if (i == page) Teinte.fond else Teinte.doux, tween(300), label = "texte")
                Column(
                    Modifier.weight(1f).fillMaxHeight().semantics { selected = i == page }.appui(role = Role.Tab) { choisir(i) },
                    Arrangement.spacedBy(2.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
                ) {
                    Trait(o.dessin, c, 23.dp, 2.3f)
                    Texte(o.nom, taille = 13, gras = 800, couleur = c, lignes = 1)
                }
            }
        }
    }

@Composable
private fun Message(m: Modele, modifier: Modifier) {
    val texte = m.message
    var garde by remember { mutableStateOf("") }
    if (texte != null) garde = texte
    LaunchedEffect(texte) { if (texte != null) { delay(4500); m.message = null } }
    AnimatedVisibility(
        texte != null, modifier, slideInVertically(tween(400, easing = Doucement)) { it / 2 } + fadeIn(), slideOutVertically { it / 2 } + fadeOut(),
    ) {
        Texte(garde, Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Teinte.carte2).padding(18.dp, 14.dp), 15, 700)
    }
}
