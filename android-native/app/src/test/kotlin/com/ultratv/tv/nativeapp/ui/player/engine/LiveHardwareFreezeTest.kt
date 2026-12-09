package com.ultratv.tv.nativeapp.ui.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Direct figé en matériel (Fire Stick) : passage du direct en logiciel ; films et séries non touchés. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class LiveHardwareFreezeTest {
    @Test fun memoire_valablePourUneSeuleVersion() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        assertFalse(LiveHardwareFreeze.knownBad(ctx, 100))
        LiveHardwareFreeze.remember(ctx, 100)
        assertTrue(LiveHardwareFreeze.knownBad(ctx, 100))
        assertFalse(LiveHardwareFreeze.knownBad(ctx, 101))   // nouvelle version : le matériel est réessayé
    }

    private val hw = Combo(EngineKind.EXO, DecoderMode.AUTO)
    private val sw = Combo(EngineKind.EXO, DecoderMode.SOFTWARE)

    @Test fun gelDirectEnMateriel_basculeEnLogiciel() =
        assertTrue(LiveHardwareFreeze.shouldSwitch(isLive = true, preference = DecoderMode.AUTO, manual = false, current = hw, protectedStream = false))

    @Test fun filmOuSerie_jamais() =
        assertFalse(LiveHardwareFreeze.shouldSwitch(isLive = false, preference = DecoderMode.AUTO, manual = false, current = hw, protectedStream = false))

    @Test fun choixManuelOuMaterielImpose_respecte() {
        assertFalse(LiveHardwareFreeze.shouldSwitch(true, DecoderMode.AUTO, manual = true, current = hw, protectedStream = false))
        assertFalse(LiveHardwareFreeze.shouldSwitch(true, DecoderMode.HARDWARE, manual = false, current = hw, protectedStream = false))
    }

    @Test fun dejaEnLogicielOuProtege_rien() {
        assertFalse(LiveHardwareFreeze.shouldSwitch(true, DecoderMode.AUTO, false, sw, false))
        assertFalse(LiveHardwareFreeze.shouldSwitch(true, DecoderMode.AUTO, false, hw, protectedStream = true))
    }

    @Test fun departDirect_apresUnGel_enLogiciel() {
        assertEquals(sw, LiveHardwareFreeze.initial(isLive = true, preference = DecoderMode.AUTO, knownBad = true, c = hw, protectedStream = false))
        assertEquals(hw, LiveHardwareFreeze.initial(isLive = true, preference = DecoderMode.AUTO, knownBad = false, c = hw, protectedStream = false))
        assertEquals(hw, LiveHardwareFreeze.initial(isLive = false, preference = DecoderMode.AUTO, knownBad = true, c = hw, protectedStream = false))
        assertEquals(hw, LiveHardwareFreeze.initial(isLive = true, preference = DecoderMode.HARDWARE, knownBad = true, c = hw, protectedStream = false))
    }

    @Test fun fireStick4k_decodeurRecreeAuChangementDeSurface() {
        assertTrue(VideoOutputPolicy.surfaceSwitchUnsafe("AFTMM", "OMX.MTK.VIDEO.DECODER.AVC"))
        assertTrue(VideoOutputPolicy.surfaceSwitchUnsafe("Pixel", "c2.mtk.avc.decoder"))
        assertTrue(VideoOutputPolicy.surfaceSwitchUnsafe("AFTMM", "c2.android.avc.decoder"))
        assertFalse(VideoOutputPolicy.surfaceSwitchUnsafe("Pixel", "c2.qti.avc.decoder"))
        assertFalse(VideoOutputPolicy.surfaceSwitchUnsafe(null, "OMX.amlogic.avc.decoder.awesome"))
    }
}
