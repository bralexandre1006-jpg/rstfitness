package com.alexandre.rstfitness

import android.content.Intent
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.model.DeviceService
import nodomain.freeyourgadget.gadgetbridge.service.receivers.GBAutoFetchReceiver
import nodomain.freeyourgadget.gadgetbridge.test.TestBase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime

class PauseNuitTest : TestBase() {
    private val auto = "com.alexandre.rstfitness.SYNCHRO"
    private val deverrouille = Intent.ACTION_USER_PRESENT
    private fun a(jour: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, jour, h, m, 0, 0, ZoneId.of("Europe/Paris"))

    @After
    fun finir() = PauseNuit.sommeil(false)

    @Test
    fun nuitEtMatin() {
        assertEquals(false, PauseNuit.enPause(auto, a(29, 21, 59)))
        for (t in listOf(a(29, 22), a(30, 0), a(30, 3), a(30, 5, 59), a(30, 6, 30))) assertEquals("$t", true, PauseNuit.enPause(auto, t))
        assertEquals("déverrouiller la nuit ne relève pas", true, PauseNuit.enPause(deverrouille, a(30, 3)))
        assertEquals("et ne compte pas comme un réveil", true, PauseNuit.enPause(auto, a(30, 7)))
        assertEquals("la montre finit sa nuit", true, PauseNuit.enPause(deverrouille, a(30, 7)))
        assertEquals(true, PauseNuit.enPause(deverrouille, a(30, 7, 20)))
        assertEquals(false, PauseNuit.enPause(auto, a(30, 7, 30)))
        assertEquals("le réveil de la veille ne compte plus", true, PauseNuit.enPause(auto, a(31, 7, 30)))
        assertEquals("reprise même sans déverrouillage", false, PauseNuit.enPause(auto, a(31, 11)))
        assertEquals("ouvrir l'app relève toujours", false, PauseNuit.enPause(PauseNuit.OUVERTURE, a(31, 3)))
    }

    @Test
    fun sommeilSignaleParLaMontre() {
        PauseNuit.sommeil(true)
        assertEquals("grasse matinée ou sieste", true, PauseNuit.enPause(auto, a(30, 14)))
        assertEquals(false, PauseNuit.enPause(PauseNuit.OUVERTURE, a(30, 14)))
        PauseNuit.sommeil(false)
        assertEquals(false, PauseNuit.enPause(auto, a(30, 14)))
        PauseNuit.sommeil(true)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofHours(15))
        assertEquals("signal de réveil perdu", false, PauseNuit.enPause(auto, a(30, 14)))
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
            PauseNuit.sommeil(true); releves()
            GBAutoFetchReceiver().onReceive(context, Intent(auto))
            GBAutoFetchReceiver().onReceive(context, Intent(deverrouille))
            assertEquals(0, releves())
            GBAutoFetchReceiver().onReceive(context, Intent(PauseNuit.OUVERTURE))
            assertEquals("ouvrir l'app relève", 1, releves())
        } finally { choisies.remove(m) }
    }
}
