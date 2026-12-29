package com.alexandre.rstfitness

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.devices.xiaomi.XiaomiFWHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class CadranMontre(val id: String, val nom: String, val actif: Boolean, val supprimable: Boolean)

data class CadranPerso(val id: String, val nom: String, val fichier: File, val apercu: File?)

sealed interface Envoi {
    val id: String

    data class EnCours(override val id: String, val pourcent: Int) : Envoi
    data class Fini(override val id: String) : Envoi
    data class Echec(override val id: String) : Envoi
}

/** État des cadrans de la montre, alimenté par XiaomiWatchfaceService. */
object CadransMontre {
    private const val CLE = "cadrans"
    private const val CLE_MASQUES = "cadrans_masques"

    val liste = MutableStateFlow<List<CadranMontre>?>(null)
    val envoi = MutableStateFlow<Envoi?>(null)
    val masques = MutableStateFlow<Set<String>>(emptySet())

    private fun prefs(contexte: Context) = contexte.getSharedPreferences("rst", Context.MODE_PRIVATE)

    fun masquer(contexte: Context, ids: Set<String>) {
        masques.value = ids
        prefs(contexte).edit { putStringSet(CLE_MASQUES, ids) }
    }

    fun charger(contexte: Context) {
        masques.value = prefs(contexte).getStringSet(CLE_MASQUES, null).orEmpty().toSet()
        if (liste.value != null) return
        val texte = prefs(contexte).getString(CLE, null) ?: return
        liste.value = runCatching {
            val a = JSONArray(texte)
            List(a.length()) { a.getJSONObject(it).run { CadranMontre(getString("i"), getString("n"), getBoolean("a"), getBoolean("s")) } }
        }.getOrNull()
    }

    @JvmStatic
    fun recu(cadrans: List<CadranMontre>) {
        liste.value = cadrans
        val a = JSONArray()
        cadrans.forEach { a.put(JSONObject().put("i", it.id).put("n", it.nom).put("a", it.actif).put("s", it.supprimable)) }
        prefs(GBApplication.app()).edit { putString(CLE, a.toString()) }
    }

    @JvmStatic
    fun choisi(id: String) {
        val actuels = liste.value ?: return
        if (actuels.any { it.id == id }) recu(actuels.map { it.copy(actif = it.id == id) })
    }

    @JvmStatic
    fun progression(id: String?, pourcent: Int) {
        if (id != null) envoi.value = Envoi.EnCours(id, pourcent.coerceIn(0, 100))
    }

    @JvmStatic
    fun termine(id: String?, reussi: Boolean) {
        if (id != null) envoi.value = if (reussi) Envoi.Fini(id) else Envoi.Echec(id)
    }
}

/** Fichiers .face ajoutés par l'utilisateur, copiés dans l'espace privé de l'app. */
class CadransPerso(private val contexte: Context) {
    private val dossier = File(contexte.filesDir, "cadrans").apply { mkdirs() }
    private val fournis by lazy { contexte.assets.list("cadrans").orEmpty().toSet() }

    /** Image livrée avec l'app : la montre donne le nom de ses cadrans, jamais leur image. */
    fun apercuFourni(id: String): File? = if ("$id.png" in fournis) File("$ASSETS/cadrans/$id.png") else null

    fun lister(): List<CadranPerso> = dossier.listFiles { f -> f.extension == "face" }.orEmpty()
        .sortedBy { it.lastModified() }
        .map { f ->
            val id = f.nameWithoutExtension
            CadranPerso(
                id, File(dossier, "$id.nom").takeIf { it.exists() }?.readText() ?: id, f,
                File(dossier, "$id.png").takeIf { it.exists() },
            )
        }

    /** Renvoie l'identifiant du cadran, ou null si le fichier n'est pas un cadran utilisable. */
    fun ajouter(uri: Uri): String? {
        val lu = XiaomiFWHelper(uri, contexte)
        if (!lu.isValid || !lu.isWatchface) return null
        val id = lu.id?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) } ?: return null
        val octets = lu.bytes ?: return null
        val temporaire = File(dossier, "$id.tmp").apply { writeBytes(octets) }
        if (!temporaire.renameTo(File(dossier, "$id.face"))) return null
        lu.name?.trim()?.takeIf { it.isNotEmpty() }?.let { File(dossier, "$id.nom").writeText(it) }
        runCatching { lu.watchfacePreview }.getOrNull()?.let { image ->
            File(dossier, "$id.png").outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        return id
    }

    fun supprimer(id: String) {
        listOf("face", "nom", "png").forEach { File(dossier, "$id.$it").delete() }
    }

    companion object {
        const val ASSETS = "/android_asset"
    }
}
