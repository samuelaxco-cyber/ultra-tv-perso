package com.ultratv.tv.nativeapp.ui.player.engine

import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Test

/** Découpage MPEG-TS par défaut de Media3 pour le décodeur matériel d'un Fire TV / MediaTek (voir LiveCaptions.tsFlagsFor). */
@UnstableApi
class TsFlagsTest {
    @Test fun fireStick4k_materiel_sansDecoupage() {
        assertEquals(0, LiveCaptions.tsFlagsFor(DecoderMode.AUTO, "AFTMM", "mt8695"))
        assertEquals(0, LiveCaptions.tsFlagsFor(DecoderMode.HARDWARE, "AFTMM", "mt8695"))
        assertEquals(0, LiveCaptions.tsFlagsFor(DecoderMode.AUTO, "Box", "mt5862"))
    }
    @Test fun logiciel_ouAutreAppareil_gardeLeDecoupage() {
        assertEquals(LiveCaptions.TS_FLAGS, LiveCaptions.tsFlagsFor(DecoderMode.SOFTWARE, "AFTMM", "mt8695"))
        assertEquals(LiveCaptions.TS_FLAGS, LiveCaptions.tsFlagsFor(DecoderMode.AUTO, "SHIELD Android TV", "darcy"))
    }
}
