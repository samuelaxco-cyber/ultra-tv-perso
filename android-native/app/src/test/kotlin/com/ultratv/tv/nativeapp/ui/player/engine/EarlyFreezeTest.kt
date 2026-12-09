package com.ultratv.tv.nativeapp.ui.player.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class EarlyFreezeTest {
    @Test fun `après le matériel, on essaie Exo auto puis le logiciel`() {
        val tried = setOf(Combo(EngineKind.EXO, DecoderMode.HARDWARE))
        assertEquals(Combo(EngineKind.EXO, DecoderMode.AUTO), PlaybackPlanner.next(EngineChoice.EXO, tried))
        assertEquals(Combo(EngineKind.EXO, DecoderMode.SOFTWARE), PlaybackPlanner.next(EngineChoice.EXO, tried + Combo(EngineKind.EXO, DecoderMode.AUTO)))
    }
}
