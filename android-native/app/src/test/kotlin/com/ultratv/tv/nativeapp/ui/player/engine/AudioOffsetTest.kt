package com.ultratv.tv.nativeapp.ui.player.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/** Son jeté au départ d'un direct : décalage de la source, ou démarrage normal. */
class AudioOffsetTest {
    @Test
    fun disney_27dec_vingtCinqSecondes() {
        val ms = AudioOffset.skippedMs(584, "audio/mp4a-latm", 24_000)
        assertEquals(24_917L, ms)
        assertEquals(true, AudioOffset.isOffset(ms, 0))
    }

    @Test
    fun demarrageNormal() = assertEquals(false, AudioOffset.isOffset(AudioOffset.skippedMs(20, "audio/mp4a-latm", 24_000), 0))

    @Test
    fun imagesJeteesAussi_departAuMilieuDUnSegment() = assertEquals(false, AudioOffset.isOffset(8_000, 200))

    @Test
    fun formatInconnu_onNeConclutRien() {
        assertEquals(0L, AudioOffset.skippedMs(5_000, "audio/opus", 48_000))
        assertEquals(0L, AudioOffset.skippedMs(5_000, "audio/ac3", -1))
    }
}
