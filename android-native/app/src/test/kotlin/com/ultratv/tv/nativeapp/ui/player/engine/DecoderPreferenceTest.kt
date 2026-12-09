package com.ultratv.tv.nativeapp.ui.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecoderPreferenceTest {
    @Test fun choixMateriel_nePassePasEnLogiciel() {
        val tried = setOf(Combo(EngineKind.EXO, DecoderMode.HARDWARE))
        assertNull(PlaybackPlanner.next(EngineChoice.EXO, tried, decoderPreference = DecoderMode.HARDWARE))
        assertEquals(Combo(EngineKind.VLC, DecoderMode.HARDWARE), PlaybackPlanner.next(EngineChoice.AUTO, tried, decoderPreference = DecoderMode.HARDWARE))
    }

    @Test fun erreursDeSortieAudio_neSontPasDesErreursDuDecodeurVideo() {
        for (code in 5001..5003) assertEquals(PlayErrorKind.AUDIO_OUTPUT, PlaybackPlanner.classifyExo(code, null))
        assertEquals(PlayErrorKind.DECODER, PlaybackPlanner.classifyExo(4001, null))
        assertTrue(PlaybackPlanner.shouldRetrySame(PlayErrorKind.AUDIO_OUTPUT))
        assertFalse(PlaybackPlanner.shouldFallBack(PlayErrorKind.AUDIO_OUTPUT))
    }
}
