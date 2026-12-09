package com.ultratv.tv.nativeapp.ui.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoFrameProgressTest {
    @Test fun compteurAbsent_neDeclenchePasUnFauxGelQuandLaLectureAvance() {
        val progress = VideoFrameProgress()
        val detector = FrozenLiveDetector()
        for (i in 0..8) assertFalse(detector.feed(i * 2_000L, true, i * 2_000L, progress.count(0), true))
        assertEquals(-1L, progress.count(0))
    }

    @Test fun notificationsDetectentUnVraiGel_etRepartentAuChangementDeChaine() {
        val progress = VideoFrameProgress()
        val detector = FrozenLiveDetector()
        progress.onFrame()
        assertFalse(detector.feed(0, true, 0, progress.count(0), true))
        progress.onFrame()
        assertFalse(detector.feed(2_000, true, 2_000, progress.count(0), true))
        assertTrue(detector.feed(12_000, true, 12_000, progress.count(0), true))
        progress.reset()
        assertEquals(-1L, progress.count(null))
        assertEquals(42L, progress.count(42))
    }

    @Test fun compteursAlternatifsNeProvoquentPasDeFauxGel() {
        val progress = VideoFrameProgress()
        val detector = FrozenLiveDetector()
        progress.onFrame()
        assertFalse(detector.feed(0, true, 0, progress.count(1), true))
        for (i in 1..8) {
            assertFalse(detector.feed(i * 2_000L, true, i * 2_000L, progress.count(i.toLong() + 1), true))
        }
        val before = progress.count(9)
        progress.onFrame()
        assertTrue(progress.count(9) > before)
    }

    @Test fun compteurDecodeurReinitialiseContinueDeProgresser() {
        val progress = VideoFrameProgress()
        assertEquals(100, progress.count(100))
        assertEquals(100, progress.count(0))
        assertEquals(105, progress.count(5))
    }

    @Test fun compteurTemporairementAbsentNeCreePasDeFauxProgres() {
        val progress = VideoFrameProgress()
        assertEquals(100, progress.count(100))
        assertEquals(100, progress.count(null))
        assertEquals(100, progress.count(100))
        assertEquals(101, progress.count(101))
    }
}
