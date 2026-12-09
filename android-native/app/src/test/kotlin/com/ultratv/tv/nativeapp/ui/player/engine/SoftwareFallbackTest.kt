package com.ultratv.tv.nativeapp.ui.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Décodeur « auto » : plus de bascule automatique vers le logiciel quand le matériel sait lire le codec (Fire Stick). */
class SoftwareFallbackTest {
    @Test fun auto_avecMateriel_pasDeLogiciel() =
        assertTrue(PlaybackPlanner.skipSoftwareFallback(DecoderMode.AUTO, manual = false, hardwareForCodec = true))

    @Test fun auto_codecInconnu_logicielPermis() =
        assertFalse(PlaybackPlanner.skipSoftwareFallback(DecoderMode.AUTO, manual = false, hardwareForCodec = null))

    @Test fun auto_sansMateriel_logicielPermis() =
        assertFalse(PlaybackPlanner.skipSoftwareFallback(DecoderMode.AUTO, manual = false, hardwareForCodec = false))

    @Test fun choixManuel_respecte() {
        assertFalse(PlaybackPlanner.skipSoftwareFallback(DecoderMode.AUTO, manual = true, hardwareForCodec = true))
        assertFalse(PlaybackPlanner.skipSoftwareFallback(DecoderMode.SOFTWARE, manual = false, hardwareForCodec = true))
    }

    @Test fun repliSansLogiciel_finitSansCombinaison() {
        val tried = setOf(Combo(EngineKind.EXO, DecoderMode.AUTO), Combo(EngineKind.EXO, DecoderMode.SOFTWARE), Combo(EngineKind.VLC, DecoderMode.SOFTWARE))
        assertEquals(Combo(EngineKind.VLC, DecoderMode.AUTO), PlaybackPlanner.next(EngineChoice.AUTO, tried))
        assertNull(PlaybackPlanner.next(EngineChoice.EXO, tried))
    }

    @Test fun memoireLogiciel_ignoreeEnAuto() {
        assertNull(PlaybackPlanner.ignoreRememberedSoftware(DecoderMode.AUTO, Combo(EngineKind.EXO, DecoderMode.SOFTWARE)))
        val hw = Combo(EngineKind.EXO, DecoderMode.AUTO)
        assertEquals(hw, PlaybackPlanner.ignoreRememberedSoftware(DecoderMode.AUTO, hw))
        val sw = Combo(EngineKind.EXO, DecoderMode.SOFTWARE)
        assertEquals(sw, PlaybackPlanner.ignoreRememberedSoftware(DecoderMode.SOFTWARE, sw))
    }
}
