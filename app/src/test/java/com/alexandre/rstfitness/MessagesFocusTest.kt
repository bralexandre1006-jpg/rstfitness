package com.alexandre.rstfitness

import android.content.Intent
import android.os.Looper
import com.google.protobuf.ByteString
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.model.DeviceService
import nodomain.freeyourgadget.gadgetbridge.model.DeviceType
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.Rpk
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.RpkInfoList
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.RpkList
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.RpkMessage
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.XiaomiProto
import nodomain.freeyourgadget.gadgetbridge.service.devices.xiaomi.XiaomiSupport
import nodomain.freeyourgadget.gadgetbridge.service.devices.xiaomi.services.XiaomiRpkService
import nodomain.freeyourgadget.gadgetbridge.service.devices.xiaomi.services.XiaomiWatchfaceService
import nodomain.freeyourgadget.gadgetbridge.test.TestBase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.robolectric.Shadows.shadowOf
import java.time.Duration

class MessagesFocusTest : TestBase() {
    private val app get() = shadowOf(context.applicationContext as android.app.Application)
    private val info = RpkInfoList.newBuilder().setId(MessagesFocus.APP).setSha(ByteString.copyFrom(ByteArray(20))).build()

    private fun passe(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun transmis() = generateSequence { app.nextStartedService }.filter { it.action == DeviceService.ACTION_SEND_WATCH_APP_MESSAGE }
        .map { String(it.getByteArrayExtra(DeviceService.EXTRA_WATCH_APP_PAYLOAD)!!) }.toList()
    private fun diffuser(id: String?, payload: String?) =
        RecepteurFocus().onReceive(context, Intent(MessagesFocus.VERS_MONTRE).putExtra("appId", id).putExtra("payload", payload))

    private fun commande(sousType: Int, rpk: Rpk.Builder = Rpk.newBuilder()) =
        XiaomiProto.Command.newBuilder().setType(XiaomiRpkService.COMMAND_TYPE).setSubtype(sousType).setRpk(rpk).build()
    private fun message(id: String, texte: String) = commande(8, Rpk.newBuilder().setRpkMessage(
        RpkMessage.newBuilder().setApp(RpkInfoList.newBuilder().setId(id)).setPayload(ByteString.copyFromUtf8(texte))))
    private fun support(): XiaomiSupport = Mockito.mock(XiaomiSupport::class.java).also {
        Mockito.`when`(it.watchfaceService).thenReturn(Mockito.mock(XiaomiWatchfaceService::class.java))
    }
    private fun envoyees(s: XiaomiSupport): List<Int> {
        val c = ArgumentCaptor.forClass(XiaomiProto.Command::class.java)
        Mockito.verify(s, Mockito.atLeast(0)).sendCommand(Mockito.anyString(), c.capture())
        return c.allValues.map { it.subtype }
    }

    @Test
    fun deFocusVersLaMontre() {
        val m = GBDevice("00:00:00:00:00:66", "Redmi Watch 6", null, "", DeviceType.REDMIWATCH6)
        m.state = GBDevice.State.INITIALIZED
        registerDeviceWithManager(m)
        MessagesFocus.charger(); transmis()

        diffuser("autre.app", "{}"); diffuser(MessagesFocus.APP, null); diffuser(MessagesFocus.APP, "é".repeat(MessagesFocus.TAILLE_MAX / 2 + 1))
        assertTrue(transmis().isEmpty())
        assertTrue(MessagesFocus.suivi.value.envoye!!.contains("trop gros"))
        diffuser(MessagesFocus.APP, """{"a":"é"}""")
        assertEquals(listOf("""{"a":"é"}"""), transmis())

        m.setUpdateState(GBDevice.State.NOT_CONNECTED, context); passe(100)
        diffuser(MessagesFocus.APP, "1")
        assertTrue(MessagesFocus.suivi.value.envoye!!.contains("abandonné"))
        m.setUpdateState(GBDevice.State.INITIALIZED, context); passe(10_000)
        assertTrue("rien n'est gardé pour la reconnexion", transmis().isEmpty())
    }

    @Test
    fun sessionAvecLaMontre() {
        val s = support()
        val service = XiaomiRpkService(s)
        passe(400_000)
        service.handleCommand(commande(XiaomiRpkService.CMD_RPK_LIST, Rpk.newBuilder().setRpkList(RpkList.newBuilder().addRpkInfo(info))))
        service.sendWearAppMessage(MessagesFocus.APP, "a".toByteArray())
        assertEquals(listOf(4), envoyees(s))
        service.handleCommand(commande(6, Rpk.newBuilder().setRpkDel(info)))
        assertEquals("sans fin de session", listOf(4, 8), envoyees(s))
        passe(6_000)
        assertEquals("pas de double envoi", listOf(4, 8), envoyees(s))

        service.sendWearAppMessage(MessagesFocus.APP, "b".toByteArray())
        assertEquals("app ouverte : pas de relance", listOf(4, 8, 8), envoyees(s))

        passe(400_000)
        service.sendWearAppMessage(MessagesFocus.APP, "c".toByteArray())
        assertEquals(listOf(4, 8, 8, 4), envoyees(s))
        passe(6_000)
        assertEquals("envoi même sans confirmation d'ouverture", listOf(4, 8, 8, 4, 8), envoyees(s))
        service.sendWearAppMessage(MessagesFocus.APP, "d".toByteArray())
        assertEquals("et pas de relance ensuite", listOf(4, 8, 8, 4, 8, 8), envoyees(s))

        passe(400_000)
        service.sendWearAppMessage(MessagesFocus.APP, "e".toByteArray())
        service.onDisconnect(); passe(6_000)
        assertEquals("abandon à la coupure", listOf(4, 8, 8, 4, 8, 8, 4), envoyees(s))
    }

    @Test
    fun deLaMontreVersFocus() {
        val s = support()
        val service = XiaomiRpkService(s)
        service.handleCommand(message("autre.app", "x"))
        assertTrue(app.broadcastIntents.none { it.action == MessagesFocus.DE_MONTRE })
        service.handleCommand(message(MessagesFocus.APP, """{"fait":true}"""))
        val recu = app.broadcastIntents.single { it.action == MessagesFocus.DE_MONTRE }
        assertEquals(MessagesFocus.APP, recu.`package`)
        assertEquals(MessagesFocus.APP, recu.getStringExtra("appId"))
        assertEquals("""{"fait":true}""", recu.getStringExtra("payload"))
        // Juste après une connexion, la liste des applis n'est pas encore connue.
        service.sendWearAppMessage(MessagesFocus.APP, "r".toByteArray())
        service.handleCommand(commande(XiaomiRpkService.CMD_RPK_LIST, Rpk.newBuilder().setRpkList(RpkList.newBuilder().addRpkInfo(info))))
        assertEquals("réponse sans relancer l'app", listOf(8), envoyees(s))

        assertNull(MessagesFocus.suivi.value.inconnues)
        service.handleCommand(commande(5)); service.handleCommand(commande(9)); service.handleCommand(commande(5))
        assertTrue(MessagesFocus.suivi.value.inconnues!!.startsWith("9, 5 ("))
    }
}
