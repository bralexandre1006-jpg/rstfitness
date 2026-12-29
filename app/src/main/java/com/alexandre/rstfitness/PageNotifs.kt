package com.alexandre.rstfitness

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nodomain.freeyourgadget.gadgetbridge.activities.notifications.apps.NotificationAppEditor
import nodomain.freeyourgadget.gadgetbridge.externalevents.notifications.apps.NotificationAppConfig
import nodomain.freeyourgadget.gadgetbridge.externalevents.notifications.apps.NotificationAppRepository
import nodomain.freeyourgadget.gadgetbridge.externalevents.notifications.apps.NotificationAppSendState
import nodomain.freeyourgadget.gadgetbridge.externalevents.notifications.apps.NotificationDefaultAction
import java.text.Collator

data class AppliNotif(val paquet: String, val nom: String)

/** Choix, appli par appli, des notifications envoyées à la montre (réglage de Gadgetbridge). */
object NotifsApplis {
    fun lire(contexte: Context): List<AppliNotif> {
        val pm = contexte.packageManager
        val ouvrables = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.packageName }
        val tri = Collator.getInstance()
        return (ouvrables + NotificationAppRepository.configs.value.keys).distinct().filter { it != contexte.packageName && it != NotificationAppConfig.ALL_APPS }
            .mapNotNull { p ->
                try { AppliNotif(p, pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString()) } catch (_: PackageManager.NameNotFoundException) { null }
            }
            .sortedWith { a, b -> tri.compare(a.nom, b.nom) }
    }

    private fun parDefaut() = NotificationAppRepository.getDefaultAction() == NotificationDefaultAction.SEND

    fun active(config: NotificationAppConfig?) = when (config?.sendState) {
        NotificationAppSendState.ALWAYS -> true
        NotificationAppSendState.NEVER -> false
        else -> parDefaut()
    }

    fun choisir(paquet: String, oui: Boolean) = NotificationAppEditor.update(paquet) {
        it.copy(sendState = if (oui == parDefaut()) NotificationAppSendState.DEFAULT else if (oui) NotificationAppSendState.ALWAYS else NotificationAppSendState.NEVER)
    }
}

private val icones = LruCache<String, ImageBitmap>(150)

@Composable
private fun icone(paquet: String): ImageBitmap? {
    val pm = LocalContext.current.packageManager
    return produceState(icones[paquet], paquet) {
        if (value == null) value = withContext(Dispatchers.IO) {
            runCatching { pm.getApplicationIcon(paquet).toBitmap(120, 120).asImageBitmap() }.getOrNull()?.also { icones.put(paquet, it) }
        }
    }.value
}

@Composable
fun FeuilleNotifs(t: Telephone, ouverte: Boolean, fermer: () -> Unit) = Feuille(ouverte, fermer, croix = true) {
    val contexte = LocalContext.current
    val applis by produceState<List<AppliNotif>?>(null) { value = withContext(Dispatchers.IO) { NotifsApplis.lire(contexte) } }
    val choix by NotificationAppEditor.configs.collectAsStateWithLifecycle(emptyMap())
    var cherche by remember { mutableStateOf("") }
    val vues = remember(applis, cherche) { applis?.filter { it.nom.contains(cherche.trim(), true) } }

    Texte("Notifications sur la montre", taille = 22, gras = 800, serre = -.02f)
    BasicTextField(
        cherche, { cherche = it }, Modifier.padding(top = 14.dp).fillMaxWidth().semantics { contentDescription = "Chercher une appli" },
        textStyle = style(16), singleLine = true, cursorBrush = SolidColor(Teinte.citron),
    ) { champ ->
        Row(
            Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(16.dp)).background(Teinte.carte2).padding(horizontal = 16.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Trait(Dessin.loupe, Teinte.doux, 20.dp)
            Box(Modifier.weight(1f)) {
                if (cherche.isEmpty()) Texte("Chercher une appli", couleur = Teinte.doux, lignes = 1)
                champ()
            }
        }
    }
    LazyColumn(Modifier.padding(top = 8.dp).fillMaxWidth().weight(1f)) {
        if (cherche.isBlank()) item("appels") {
            Ligne("Appels", if (t.appelsLisibles) null else "Touche ici pour l'autoriser à voir les appels", t.appels, { t.basculerAppels() }) { Trait(Dessin.telephone, Teinte.citron, 26.dp, 2.2f) }
        }
        items(vues.orEmpty(), { it.paquet }) { a ->
            val actif = NotifsApplis.active(choix[a.paquet])
            Ligne(a.nom, null, actif, { NotifsApplis.choisir(a.paquet, !actif) }) {
                icone(a.paquet)?.let { Image(it, null, Modifier.size(40.dp).clip(RoundedCornerShape(11.dp))) }
            }
        }
        if (vues?.isEmpty() != false) item("vide") {
            Texte(if (vues == null) "Lecture des applis…" else "Aucune appli trouvée.", Modifier.padding(vertical = 20.dp), 15, couleur = Teinte.doux)
        }
    }
    Row(
        Modifier.padding(top = 10.dp).fillMaxWidth().height(48.dp).appui { t.reglagesAvances() }.clip(RoundedCornerShape(16.dp)).background(Teinte.carte2).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Texte("Réglages avancés", Modifier.weight(1f), 15, 700)
        Trait(Dessin.droite, Teinte.doux, 18.dp)
    }
}

@Composable
private fun Ligne(nom: String, detail: String?, actif: Boolean, basculer: () -> Unit, dessin: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 60.dp).appui(role = Role.Switch, action = basculer)
        .semantics { contentDescription = "$nom, ${if (actif) "activé" else "désactivé"}" },
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Box(Modifier.size(40.dp), Alignment.Center) { dessin() }
    Column(Modifier.weight(1f)) {
        Texte(nom, taille = 16, gras = 700, couleur = if (actif) androidx.compose.ui.graphics.Color.White else Teinte.doux, lignes = 1)
        if (detail != null) Texte(detail, taille = 14, couleur = Teinte.doux)
    }
    Bascule(actif)
}
