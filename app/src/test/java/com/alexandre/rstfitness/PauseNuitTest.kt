package com.alexandre.rstfitness

import android.app.KeyguardManager
import android.content.Intent
import android.os.PowerManager
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.model.DeviceService
import nodomain.freeyourgadget.gadgetbridge.service.receivers.GBAutoFetchReceiver
import nodomain.freeyourgadget.gadgetbridge.test.TestBase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import java.time.Duration

class PauseNuitTest : TestBase() {
    private val auto = "com.alexandre.rstfitness.SYNCHRO"
    private val deverrouille = Intent.ACTION_USER_PRESENT
    private val ecran get() = shadowOf(context.getSystemService(PowerManager::class.java))
    private val verrou get() = shadowOf(context.getSystemService(KeyguardManager::class.java))

    private var t = 1_800_000_000_000L
    private fun passe(minutes: Long) { t += minutes * 60_000; org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(minutes)) }
    private fun prendre() { ecran.turnScreenOn(true); verrou.setKeyguardLocked(false); PauseNuit.onReceive(context, Intent(deverrouille)) }
    private fun poser() { ecran.turnScreenOn(false); verrou.setKeyguardLocked(true); PauseNuit.onReceive(context, Intent(Intent.ACTION_SCREEN_OFF)) }
    private fun pause(origine: String = auto) = PauseNuit.enPause(origine)

    /** Téléphone utilisé depuis assez longtemps pour que la relève tourne. */
    @Before
    fun journee() { PauseNuit.heure = { t }; prendre(); passe(31); poser(); passe(1); prendre() }

    @After
    fun finir() { PauseNuit.sommeil(false); poser(); PauseNuit.heure = System::currentTimeMillis }

    @Test
    fun leJour() {
        assertEquals(false, pause())
        poser(); assertEquals("téléphone posé", true, pause())
        passe(40); prendre(); assertEquals("dès le déverrouillage", false, pause(deverrouille))
        poser(); passe(90); prendre(); assertEquals(true, pause(deverrouille))
        passe(5); assertEquals(false, pause())
    }

    @Test
    fun laNuitQuelleQueSoitLHeure() {
        poser(); passe(120)
        ecran.turnScreenOn(true); assertEquals("une notification allume l'écran", true, pause())
        prendre(); assertEquals("coup d'œil en pleine nuit", true, pause(deverrouille))
        passe(3); assertEquals(true, pause()); poser()
        passe(300); assertEquals(true, pause())
        prendre(); assertEquals("réveil : la montre finit sa nuit", true, pause(deverrouille))
        passe(10); poser(); passe(5); prendre(); assertEquals("reposer le téléphone n'annule pas l'attente", true, pause(deverrouille))
        assertEquals("ouvrir l'app relève toujours", false, pause(PauseNuit.OUVERTURE))
        passe(15); assertEquals(false, pause())
    }

    @Test
    fun sommeilSignaleParLaMontre() {
        PauseNuit.sommeil(true)
        assertEquals("endormi téléphone allumé", true, pause())
        assertEquals(false, pause(PauseNuit.OUVERTURE))
        PauseNuit.sommeil(false)
        assertEquals(false, pause())
        PauseNuit.sommeil(true); passe(15 * 60)
        assertEquals("signal de réveil perdu", false, pause())
    }

    @Test
    fun aucuneReleveQuandLaMontreDort() {
        val m = createDummyGDevice("A1:B2:C3:D4:E5:F6")
        m.setUpdateState(GBDevice.State.INITIALIZED, context)
        val app = shadowOf(context.applicationContext as android.app.Application)
        fun releves() = generateSequence { app.nextStartedService?.action }.count { it == DeviceService.ACTION_FETCH_RECORDED_DATA }
        GBApplication.getPrefs().preferences.edit().putBoolean("auto_fetch_enabled", true).commit()
        val choisies = GBApplication.app().deviceManagerInstance.selectedDevices
        choisies.add(m)
        try {
            releves()
            GBAutoFetchReceiver().onReceive(context, Intent(auto))
            assertEquals("éveillé, téléphone en main", 1, releves())
            GBApplication.getPrefs().preferences.edit().putString("auto_fetch_interval_limit", "0").commit()
            PauseNuit.sommeil(true); releves()
            GBAutoFetchReceiver().onReceive(context, Intent(auto))
            GBAutoFetchReceiver().onReceive(context, Intent(deverrouille))
            assertEquals(0, releves())
            GBAutoFetchReceiver().onReceive(context, Intent(PauseNuit.OUVERTURE))
            assertEquals("ouvrir l'app relève", 1, releves())
        } finally { choisies.remove(m) }
    }
}
