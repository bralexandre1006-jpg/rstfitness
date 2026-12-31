package com.alexandre.rstfitness

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.graphics.Bitmap
import android.os.Looper
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.database.DBHelper
import nodomain.freeyourgadget.gadgetbridge.devices.XiaomiDailySummarySampleProvider
import nodomain.freeyourgadget.gadgetbridge.devices.xiaomi.XiaomiSampleProvider
import nodomain.freeyourgadget.gadgetbridge.devices.XiaomiSleepStageSampleProvider
import nodomain.freeyourgadget.gadgetbridge.devices.XiaomiSleepTimeSampleProvider
import nodomain.freeyourgadget.gadgetbridge.entities.XiaomiActivitySample
import nodomain.freeyourgadget.gadgetbridge.entities.XiaomiDailySummarySample
import nodomain.freeyourgadget.gadgetbridge.entities.XiaomiSleepStageSample
import nodomain.freeyourgadget.gadgetbridge.entities.XiaomiSleepTimeSample
import nodomain.freeyourgadget.gadgetbridge.externalevents.AutoStartReceiver
import nodomain.freeyourgadget.gadgetbridge.externalevents.BluetoothStateChangeReceiver
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.util.GB
import nodomain.freeyourgadget.gadgetbridge.util.GBPrefs
import nodomain.freeyourgadget.gadgetbridge.model.DeviceService
import nodomain.freeyourgadget.gadgetbridge.model.DeviceType
import nodomain.freeyourgadget.gadgetbridge.test.TestBase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import androidx.activity.compose.setContent
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.sin

@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fr-w394dp-h854dp-xxhdpi")
class EcransTest : TestBase() {
    private val zone = ZoneId.systemDefault()
    private val aujourdhui = LocalDate.now()

    /** Le cœur bat sans fin : sans ça, l'horloge de Robolectric avancerait toute seule indéfiniment. */
    @org.junit.Before
    fun horloge() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    private fun montre(): GBDevice {
        val m = GBDevice("00:00:00:00:00:66", "Redmi Watch 6", null, "", DeviceType.REDMIWATCH6)
        m.state = GBDevice.State.INITIALIZED
        m.setBatteryLevel(82, 0)
        registerDeviceWithManager(m)
        return m
    }

    private fun remplir(m: GBDevice, jours: Int) {
        DBHelper.getDevice(m, daoSession)
        val mesures = ArrayList<XiaomiActivitySample>()
        val temps = ArrayList<XiaomiSleepTimeSample>()
        val phases = ArrayList<XiaomiSleepStageSample>()
        val resumes = ArrayList<XiaomiDailySummarySample>()
        val modele = XiaomiSampleProvider(m, daoSession)
        val (idAppareil, idUtilisateur) = DBHelper.getDevice(m, daoSession).id!! to DBHelper.getUser(daoSession).id!!
        for (d in 0 until jours) {
            val jour = aujourdhui.minusDays(d.toLong())
            val minuit = jour.atStartOfDay(zone).toEpochSecond()
            for (i in 0 until 1440 step 5) {
                val s = modele.createActivitySample()
                s.timestamp = (minuit + i * 60).toInt()
                s.deviceId = idAppareil; s.userId = idUtilisateur
                s.heartRate = (if (i < 430) 56 else 74) + (8 * sin(i / 9.0)).toInt() + if (i in 1080..1130) 62 else 0
                s.steps = if (i in 480..1200) 42 else 0
                s.rawKind = -1; s.rawIntensity = 10; s.distanceCm = 0; s.activeCalories = 0; s.energy = 0
                mesures += s
            }
            val couche = (minuit - 25 * 60 + d * 300) * 1000
            var t = couche
            for ((stade, duree) in listOf(3 to 22 + d % 3 * 14, 2 to 51, 3 to 34, 4 to 18, 3 to 41, 2 to 38, 3 to 29, 4 to 31, 5 to 6, 3 to 47, 4 to 39, 3 to 44, 4 to 25, 3 to 27)) {
                phases += XiaomiSleepStageSample().apply { timestamp = t; stage = stade }
                t += duree * 60_000L
            }
            temps += XiaomiSleepTimeSample().apply { timestamp = couche; wakeupTime = t; isAwake = true; totalDuration = ((t - couche) / 60_000).toInt() }
            resumes += XiaomiDailySummarySample().apply { timestamp = (minuit + 43200) * 1000; steps = 6048; hrResting = 54 + d % 4 }
        }
        modele.addGBActivitySamples(mesures)
        XiaomiSleepTimeSampleProvider(m, daoSession).persistSamples(temps, context)
        XiaomiSleepStageSampleProvider(m, daoSession).persistSamples(phases, context)
        XiaomiDailySummarySampleProvider(m, daoSession).persistSamples(resumes, context)
        val hier = temps[1].timestamp
        nodomain.freeyourgadget.gadgetbridge.devices.GenericRespiratoryRateSampleProvider(m, daoSession).persistSamples(
            listOf(14f, 15f).mapIndexed { i, r -> nodomain.freeyourgadget.gadgetbridge.entities.GenericRespiratoryRateSample().apply { timestamp = hier + (i + 1) * 3_600_000L; respiratoryRate = r } }, context)
        modele.addGBActivitySamples(listOf(98, 94).mapIndexed { i, o ->
            modele.createActivitySample().apply {
                timestamp = ((hier + (i + 1) * 3_600_000L) / 1000).toInt(); deviceId = idAppareil; userId = idUtilisateur
                heartRate = 56; steps = 0; rawKind = -1; rawIntensity = 10; distanceCm = 0; activeCalories = 0; energy = 0; spo2 = o
            }
        })
    }

    private fun attendre(ms: Long) = repeat((ms / 50).toInt()) {
        Thread.sleep(4)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
    }

    private fun image(fenetre: android.view.Window, nom: String): Bitmap {
        val vue = fenetre.decorView
        val b = Bitmap.createBitmap(vue.width, vue.height, Bitmap.Config.ARGB_8888)
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
        android.view.PixelCopy.request(fenetre, b, {}, android.os.Handler(Looper.getMainLooper()))
        attendre(50)
        val dossier = File("build/ecrans").apply { mkdirs() }
        File(dossier, "$nom.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return b
    }

    /** Barre d'état de 45 dp et barre de gestes de 20 dp, comme sur le téléphone. */
    private fun barres(vue: android.view.View) {
        val i = androidx.core.view.WindowInsetsCompat.Builder()
            .setInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars(), androidx.core.graphics.Insets.of(0, 135, 0, 0))
            .setInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars(), androidx.core.graphics.Insets.of(0, 0, 0, 60)).build()
        androidx.core.view.ViewCompat.dispatchApplyWindowInsets(vue, i); attendre(500)
    }

    private fun remonter(vue: android.view.View) = defiler(vue, -1)

    private fun defiler(vue: android.view.View, sens: Int = 1) {
        val t = android.os.SystemClock.uptimeMillis()
        for (i in 0..10) {
            val a = if (i == 0) android.view.MotionEvent.ACTION_DOWN else if (i == 10) android.view.MotionEvent.ACTION_UP else android.view.MotionEvent.ACTION_MOVE
            val e = android.view.MotionEvent.obtain(t, android.os.SystemClock.uptimeMillis(), a, 40f, vue.height * (.48f + sens * (.37f - .075f * i)), 0)
            vue.dispatchTouchEvent(e); e.recycle(); attendre(50)
        }
        attendre(1500)
    }

    private fun choixDesNotifs() {
        val pm = org.robolectric.Shadows.shadowOf(context.packageManager)
        val noms = listOf("WhatsApp", "Instagram", "Gmail", "Écoute", "Agenda", "Banque", "Discord", "Maps", "Spotify", "Snapchat", "YouTube", "Telegram", "TikTok")
        noms.forEach { n ->
            val p = "com.essai." + n.lowercase()
            pm.installPackage(android.content.pm.PackageInfo().apply { packageName = p; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = p; name = n; nonLocalizedLabel = n } })
            pm.setApplicationIcon(p, context.getDrawable(nodomain.freeyourgadget.gadgetbridge.R.mipmap.ic_launcher)!!)
            val c = android.content.ComponentName(p, "$p.Ecran")
            pm.addActivityIfNotPresent(c)
            pm.addIntentFilterForActivity(c, android.content.IntentFilter(android.content.Intent.ACTION_MAIN).apply { addCategory(android.content.Intent.CATEGORY_LAUNCHER) })
        }
        val lues = NotifsApplis.lire(context).filter { it.paquet.startsWith("com.essai.") }.map { it.nom }
        assertEquals(listOf("Agenda", "Banque", "Discord", "Écoute"), lues.take(4))

        fun part(p: String) = nodomain.freeyourgadget.gadgetbridge.externalevents.notifications.apps.NotificationAppRules.shouldSend(
            nodomain.freeyourgadget.gadgetbridge.externalevents.notifications.apps.NotificationAppRepository.get(p),
            nodomain.freeyourgadget.gadgetbridge.externalevents.notifications.apps.NotificationAppRepository.getDefaultAction(),
        )
        assertTrue(part("com.essai.gmail"))
        NotifsApplis.choisir("com.essai.gmail", false); attendre(1000)
        assertTrue("coupée", !part("com.essai.gmail")); assertTrue("les autres restent", part("com.essai.whatsapp"))
        NotifsApplis.choisir("com.essai.gmail", true); attendre(1000)
        assertTrue("réactivée", part("com.essai.gmail"))
        NotifsApplis.choisir("com.essai.discord", false); attendre(1000)

        val t = Telephone(context) { null }
        t.relire()
        assertTrue("pas d'appels sans autorisation", !t.appels)
        org.robolectric.Shadows.shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.READ_PHONE_STATE)
        t.relire(); assertTrue(t.appels)
        val mode = { nodomain.freeyourgadget.gadgetbridge.GBApplication.getPrefs().getString("notification_mode_calls", "always") }
        t.basculerAppels(); assertTrue(!t.appels); assertEquals("never", mode())
        t.basculerAppels(); assertTrue(t.appels); assertEquals("always", mode())
        val feuille = Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java)
        feuille.get().setTheme(android.R.style.Theme_Material_NoActionBar)
        feuille.setup().get().setContent { FeuilleNotifs(t, true) {} }
        attendre(3000)
        val d = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        image(d.window!!, "notifs"); attendre(300)
        image(d.window!!, "notifs")
        assertTrue(part("com.essai.agenda"))
        toucher(d.window!!.decorView, 200 * 3f, 300 * 3f); attendre(1500)
        assertTrue("toucher la ligne coupe l'appli", !part("com.essai.agenda"))
        image(d.window!!, "notifs-touche"); attendre(300); image(d.window!!, "notifs-touche")
        toucher(d.window!!.decorView, 200 * 3f, 184 * 3f); attendre(800)
        val champ = d.window!!.decorView.findFocus()
        champ.onCreateInputConnection(android.view.inputmethod.EditorInfo())!!.commitText("tele", 1); attendre(1000)
        image(d.window!!, "notifs-cherche"); attendre(300); image(d.window!!, "notifs-cherche")
        feuille.destroy(); attendre(500)
    }

    private fun hautDuPanneau(i: Bitmap): Float = (0 until i.height).first { i.getPixel(i.width / 2, it) == android.graphics.Color.rgb(0x4A, 0x4A, 0x55) } - 10 * 3f

    private fun glisser(vue: android.view.View, x: Float, y: Float, de: Float) {
        val t = android.os.SystemClock.uptimeMillis()
        fun geste(a: Int, py: Float) {
            val e = android.view.MotionEvent.obtain(t, android.os.SystemClock.uptimeMillis(), a, x, py, 0)
            vue.dispatchTouchEvent(e); e.recycle(); attendre(100)
        }
        geste(android.view.MotionEvent.ACTION_DOWN, y)
        for (i in 1..10) geste(android.view.MotionEvent.ACTION_MOVE, y + de * i / 10)
        geste(android.view.MotionEvent.ACTION_MOVE, y + de)
        geste(android.view.MotionEvent.ACTION_UP, y + de)
    }

    private fun toucher(vue: android.view.View, x: Float, y: Float) {
        val t = android.os.SystemClock.uptimeMillis()
        for (a in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
            val e = android.view.MotionEvent.obtain(t, android.os.SystemClock.uptimeMillis(), a, x, y, 0)
            vue.dispatchTouchEvent(e); e.recycle(); attendre(100)
        }
    }

    @Test
    fun lectureDesDonnees() {
        val m = montre()
        remplir(m, 3)
        releaseDbHandler()
        val nuits = Donnees.nuits(m, aujourdhui.minusDays(2), aujourdhui)
        assertEquals(3, nuits.size)
        val nuit = nuits.getValue(aujourdhui)
        assertEquals(23 * 60 + 35, nuit.couche)
        assertEquals(452, nuit.total)
        assertEquals(446, nuit.sommeil)
        assertEquals(89, nuit.parPhase[Phase.Profond.ordinal])
        assertEquals(113, nuit.parPhase[Phase.Paradoxal.ordinal])
        assertEquals(6, nuit.parPhase[Phase.Eveil.ordinal])
        assertEquals(-25, nuit.depart)
        assertEquals(1, nuit.reveils)
        assertEquals(99, nuit.efficacite)
        assertEquals(22, nuit.premierProfond)
        assertEquals(4, nuit.cycles)
        val detail = Donnees.detail(m, nuit)
        assertTrue(detail.bpm.isNotEmpty() && detail.minutes.all { it in 0..nuit.total })
        assertEquals(detail.bas, detail.bpm[detail.minutes.indexOf(detail.minuteBas!!)])
        assertNull(detail.souffle); assertNull(detail.oxygene)
        val hier = Donnees.detail(m, nuits.getValue(aujourdhui.minusDays(1)))
        assertEquals(14.5f, hier.souffle!!, .01f)
        assertEquals(96, hier.oxygene); assertEquals(94, hier.oxygeneBas)
        val coeur = Donnees.coeur(m, aujourdhui)
        assertEquals(288, coeur.bpm.size)
        assertEquals(54, coeur.repos)
        assertEquals(1440, coeur.zones.sum())
        assertEquals(aujourdhui.minusDays(2), Donnees.premierJour(m))
        assertTrue(Donnees.pas(m, aujourdhui) > 0)
        assertTrue(Donnees.nuits(m, YearMonth.from(aujourdhui).atDay(1).minusYears(1), aujourdhui.minusYears(1)).isEmpty())
    }

    /** Un seul test : l'horloge de Compose ne survit pas à un second test dans le même bac à sable. */
    @Test
    fun ecrans() {
        premiereOuverture()
        val m = montre()
        remplir(m, 9)
        releaseDbHandler()
        lesTroisPages()
    }

    @Test
    fun connexionAuDemarrage() {
        releaseDbHandler()
        Synchro.preparer(context)
        assertTrue(nodomain.freeyourgadget.gadgetbridge.externalevents.notifications.apps.NotificationSettings.fromPrefs(GBApplication.getPrefs()).whenScreenOn)
        val app = shadowOf(context.applicationContext as android.app.Application)
        while (app.nextStartedService != null) Unit
        AutoStartReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(DeviceService.ACTION_CONNECT, app.nextStartedService?.action)
        BluetoothStateChangeReceiver().onReceive(context, Intent(BluetoothAdapter.ACTION_STATE_CHANGED).putExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.STATE_ON))
        assertEquals(DeviceService.ACTION_CONNECT, app.nextStartedService?.action)
    }

    @Test
    fun notificationsCoupeesEtRemises() {
        val m = montre()
        android.provider.Settings.Secure.putString(
            context.contentResolver, "enabled_notification_listeners",
            android.content.ComponentName(context, nodomain.freeyourgadget.gadgetbridge.externalevents.NotificationListener::class.java).flattenToString(),
        )
        val t = Telephone(context) { m.address }
        t.relire()
        assertTrue(t.acces && t.notifications)
        t.envoyer(false)
        assertTrue(t.acces && !t.notifications)
        t.envoyer(true)
        assertTrue(t.notifications)
    }

    @Test
    fun notificationPermanente() {
        val m = GBDevice("00:00:00:00:00:66", "REDMI Watch 6 B46A", null, "", DeviceType.REDMIWATCH6)
        m.state = GBDevice.State.INITIALIZED
        m.setBatteryLevel(71, 0)
        fun lire() = GB.createNotification(listOf(m), context).let { "${it.extras.getCharSequence("android.title")} / ${it.extras.getCharSequence("android.text")}" }
        assertEquals("Redmi Watch 6 / Connectée · 71\u00A0%", lire())
        m.state = GBDevice.State.AUTHENTICATING
        assertEquals("Redmi Watch 6 / Connexion…", lire())
        m.state = GBDevice.State.WAITING_FOR_RECONNECT
        assertEquals("Redmi Watch 6 / Déconnectée", lire())
        m.alias = "Ma montre"
        assertTrue(lire().startsWith("Ma montre"))
        val icones = listOf(R.drawable.ic_notification, R.drawable.ic_notification_disconnected, R.drawable.ic_notification_low_battery, R.drawable.ic_notification_full_battery)
        val image = android.graphics.Bitmap.createBitmap(960, 300, android.graphics.Bitmap.Config.ARGB_8888)
        val toile = android.graphics.Canvas(image).apply { drawColor(Avis.COULEUR) }
        icones.forEachIndexed { i, id ->
            context.getDrawable(id)!!.apply { setBounds(i * 240 + 20, 20, i * 240 + 220, 220); draw(toile) }
            context.getDrawable(id)!!.apply { setBounds(i * 240 + 100, 240, i * 240 + 148, 288); draw(toile) }
        }
        java.io.File("build/captures").apply { mkdirs() }.resolve("icones.png").outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun releveToutesLesCinqMinutes() {
        val prefs = GBApplication.getPrefs().preferences
        prefs.edit().putBoolean("rst_pret", true).putString(GBPrefs.PREF_AUTO_FETCH_INTERVAL_LIMIT, "10").commit()
        Synchro.preparer(context)
        assertEquals("3", prefs.getString(GBPrefs.PREF_AUTO_FETCH_INTERVAL_LIMIT, null))
        val alarme = shadowOf(context.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms
            .single { shadowOf(it.operation).savedIntent.component?.className == Synchro::class.java.name }
        assertEquals(300_000.0, (alarme.triggerAtMs - android.os.SystemClock.elapsedRealtime()).toDouble(), 2_000.0)
        prefs.edit().putString(GBPrefs.PREF_AUTO_FETCH_INTERVAL_LIMIT, "30").commit()
        Synchro.preparer(context)
        assertEquals("30", prefs.getString(GBPrefs.PREF_AUTO_FETCH_INTERVAL_LIMIT, null))
    }

    @Test
    fun connexionSansReponse() {
        val m = montre()
        VeilleConnexion.demarrer(context)
        val app = shadowOf(context.applicationContext as android.app.Application)
        fun actions() = generateSequence { app.nextStartedService?.action }.filter { it == DeviceService.ACTION_CONNECT || it == DeviceService.ACTION_DISCONNECT }.toList()
        fun passe(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        m.setUpdateState(GBDevice.State.CONNECTING, context); passe(30_000)
        m.setUpdateState(GBDevice.State.AUTHENTICATING, context); actions(); passe(29_000)
        assertTrue(actions().isEmpty())
        passe(2_000)
        assertEquals(listOf(DeviceService.ACTION_DISCONNECT), actions())
        m.setUpdateState(GBDevice.State.NOT_CONNECTED, context); passe(4_000)
        assertEquals(listOf(DeviceService.ACTION_CONNECT), actions())
        m.setUpdateState(GBDevice.State.CONNECTING, context); passe(10_000)
        m.setUpdateState(GBDevice.State.INITIALIZED, context); passe(120_000)
        assertTrue(actions().isEmpty())
    }

    @Test
    fun totalDeLaMontre() {
        val m = montre()
        PasMontre.recu(m.address, 6482)
        PasMontre.dernier.value = null
        PasMontre.charger()
        assertEquals(6482, PasMontre.duJour(m.address, aujourdhui))
        assertNull(PasMontre.duJour(m.address, aujourdhui.plusDays(1)))
        assertNull(PasMontre.duJour("autre", aujourdhui))
    }

    private fun lesTroisPages() {
        CadransMontre.recu(listOf(
            CadranMontre("1", "Orbite", false, false), CadranMontre("167230102", "Double cadre", false, true),
            CadranMontre("167230103", "Rayons", true, true), CadranMontre("167230105", "Quatre coins", false, true),
        ))
        val ecran = Robolectric.buildActivity(RstActivity::class.java).setup()
        val vue = ecran.get().window.decorView
        attendre(3000)
        barres(vue); attendre(1000)
        // La première capture du simulateur montre encore l'image précédente.
        image(ecran.get().window, "cadrans"); attendre(500)
        val avant = image(ecran.get().window, "cadrans"); defiler(vue)
        assertTrue("la page Cadrans ne doit pas défiler", avant.sameAs(image(ecran.get().window, "cadrans-bas")))
        repeat(2) { toucher(vue, 40 * 3f, 506 * 3f); attendre(1500) }
        image(ecran.get().window, "cadrans-masquer"); attendre(300); image(ecran.get().window, "cadrans-masquer")
        toucher(vue, 286 * 3f, 592 * 3f); attendre(1500)
        assertEquals(setOf("1"), CadransMontre.masques.value)
        image(ecran.get().window, "cadrans-masque"); attendre(300); image(ecran.get().window, "cadrans-masque")
        CadransMontre.masques.value = emptySet()
        CadransMontre.charger(context)
        assertEquals(setOf("1"), CadransMontre.masques.value)
        toucher(vue, vue.width - 40 * 3f, 45 * 3f + 18 * 3f + 30 * 3f); attendre(1500)
        val reglages = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertNotNull(reglages)
        image(reglages.window!!, "reglages")
        toucher(reglages.window!!.decorView, vue.width / 2f, vue.height - (20 + 18 + 60 + 10 + 30) * 3f); attendre(1500)
        AppsMontre.recu(listOf(AppliMontre("com.essai.minuteur", "Minuteur"), AppliMontre("com.essai.notes", "Notes")))
        AppsMontre.pose.value = PoseAppli("com.essai.calcul", "Calculatrice")
        AppsMontre.progression(42); attendre(800)
        val applis = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertTrue(applis !== reglages)
        image(applis.window!!, "applis"); attendre(300); image(applis.window!!, "applis")
        AppsMontre.envoyee(true); AppsMontre.installee(); attendre(500)
        toucher(applis.window!!.decorView, vue.width - 46 * 3f, vue.height - (20 + 18 + 52 + 14 + 22 + 14 + 30) * 3f); attendre(800)
        image(applis.window!!, "applis-fin"); attendre(300); image(applis.window!!, "applis-fin")
        assertTrue(applis.isShowing)
        applis.onBackPressed(); attendre(1000)
        AppsMontre.recu(List(30) { AppliMontre("com.essai.$it", "Appli $it") })
        val roue = vue.width - 40 * 3f
        toucher(vue, roue, 93 * 3f); attendre(1500)
        toucher(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView, vue.width / 2f, vue.height - (20 + 18 + 60 + 10 + 30) * 3f); attendre(1500)
        val pleine = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        image(pleine.window!!, "applis-pleine"); attendre(300); image(pleine.window!!, "applis-pleine")
        toucher(pleine.window!!.decorView, vue.width / 2f, 20 * 3f); attendre(1500)
        assertTrue("toucher au-dessus ferme un panneau plein", !pleine.isShowing)
        toucher(vue, roue, 93 * 3f); attendre(1500)
        val encore = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertTrue(encore.isShowing)
        val haut = hautDuPanneau(image(encore.window!!, "reglages-croix").let { attendre(300); image(encore.window!!, "reglages-croix") })
        toucher(encore.window!!.decorView, vue.width - 38 * 3f, haut + 30 * 3f); attendre(1500)
        assertTrue("la croix ferme", !encore.isShowing)
        toucher(vue, roue, 93 * 3f); attendre(1500)
        val tiree = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        glisser(tiree.window!!.decorView, vue.width / 2f, haut + 30 * 3f, 40 * 3f); attendre(1500)
        assertTrue("un petit glissement ne ferme pas", tiree.isShowing)
        glisser(tiree.window!!.decorView, vue.width / 2f, haut + 30 * 3f, 200 * 3f); attendre(1500)
        assertTrue("glisser vers le bas ferme", !tiree.isShowing)
        choixDesNotifs()
        val y = vue.height - 50 * 3f
        toucher(vue, vue.width / 2f, y); attendre(2500); image(ecran.get().window, "sommeil")
        toucher(vue, vue.width * .5f, 380 * 3f); attendre(400); image(ecran.get().window, "sommeil-touche"); attendre(3000)
        defiler(vue); image(ecran.get().window, "sommeil-bas"); defiler(vue); defiler(vue); image(ecran.get().window, "sommeil-fin")
        toucher(vue, vue.width * .7f, ouHoraires(vue)); attendre(1500); image(ecran.get().window, "sommeil-horaires"); attendre(300); image(ecran.get().window, "sommeil-horaires")
        repeat(5) { remonter(vue) }
        toucher(vue, vue.width / 2f, (45 + 96) * 3f); attendre(1500)
        val feuille = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertNotNull(feuille)
        image(feuille.window!!, "calendrier")
        feuille.onBackPressed(); attendre(1000)
        toucher(vue, vue.width * 5 / 6f, y); attendre(2500); image(ecran.get().window, "coeur"); attendre(1000); image(ecran.get().window, "coeur")
        val ouOnglets = vue.height - (20 + 116 + 18 + 178 + 12 + 22) * 3f
        toucher(vue, vue.width / 2f, ouOnglets); attendre(1500); image(ecran.get().window, "coeur-zones"); attendre(300); image(ecran.get().window, "coeur-zones")
        toucher(vue, vue.width * .8f, ouOnglets); attendre(1500); image(ecran.get().window, "coeur-repos"); attendre(300); image(ecran.get().window, "coeur-repos")
        ecran.pause().stop().destroy()
    }

    private fun ouHoraires(vue: android.view.View) = vue.height - 407 * 3f

    private fun premiereOuverture() {
        CadransMontre.liste.value = null
        val ecran = Robolectric.buildActivity(RstActivity::class.java).setup()
        val vue = ecran.get().window.decorView
        attendre(2000)
        image(ecran.get().window, "premiere")
        toucher(vue, vue.width / 2f, vue.height - 150f); attendre(1500); image(ecran.get().window, "sommeil-vide")
        toucher(vue, vue.width * 5 / 6f, vue.height - 150f); attendre(1500); image(ecran.get().window, "coeur-vide")
        ecran.pause().stop().destroy()
    }

    @Test
    fun installationDUneAppli() {
        val rpk = File(context.cacheDir, "essai.rpk")
        java.util.zip.ZipOutputStream(rpk.outputStream()).use {
            it.putNextEntry(java.util.zip.ZipEntry("manifest.json"))
            it.write("""{"package":"com.essai.minuteur","name":"Minuteur","versionName":"1.0","versionCode":1}""".toByteArray())
        }
        val m = montre()
        val modele = Modele(context.applicationContext as android.app.Application)
        val app = shadowOf(context.applicationContext as android.app.Application)
        var erreur: String? = "rien"
        AppsMontre.pose.value = null
        modele.installerAppli(android.net.Uri.fromFile(rpk)) { erreur = it }; attendre(1500)
        assertNull(erreur)
        assertEquals("Minuteur", AppsMontre.pose.value?.nom)
        assertTrue(generateSequence { app.nextStartedService?.action }.any { it == DeviceService.ACTION_INSTALL })
        AppsMontre.progression(50); attendre(47_000)
        assertEquals(Etape.Refusee, AppsMontre.pose.value?.etape)
        rpk.writeText("autre chose")
        modele.installerAppli(android.net.Uri.fromFile(rpk)) { erreur = it }; attendre(1500)
        assertNotNull(erreur)
        m.state = GBDevice.State.NOT_CONNECTED
        AppsMontre.pose.value = null
    }

    @Test
    fun ajoutDUnCadran() {
        val entete = "5aa534120000000000000000000000000008000000000000000000000100000000010000000000003136373233303130" +
            "3100".padEnd(248 * 2 - 96, '0')
        val octets = ByteArray(600)
        entete.chunked(2).forEachIndexed { i, s -> octets[i] = s.toInt(16).toByte() }
        "Orbite".toByteArray().copyInto(octets, 0x68)
        val f = File(context.cacheDir, "essai.face").apply { writeBytes(octets) }
        val stock = CadransPerso(context)
        assertEquals("167230101", stock.ajouter(android.net.Uri.fromFile(f)))
        assertEquals("Orbite", stock.lister().single().nom)
        f.writeBytes(ByteArray(600))
        assertNull(stock.ajouter(android.net.Uri.fromFile(f)))
        stock.supprimer("167230101")
        assertTrue(stock.lister().isEmpty())
    }
}
