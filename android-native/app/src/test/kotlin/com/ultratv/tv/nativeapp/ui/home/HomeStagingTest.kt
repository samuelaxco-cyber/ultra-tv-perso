package com.ultratv.tv.nativeapp.ui.home

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HomeStagingTest {
    @Before @After fun raz() { HomeStaging.reset() }

    @Test fun `par etapes au premier affichage seulement`() {
        assertTrue(HomeStaging.takeFirstDisplay(atTop = true))
        assertFalse(HomeStaging.takeFirstDisplay(atTop = true))
    }

    @Test fun `liste deja defilee - jamais par etapes`() {
        assertFalse(HomeStaging.takeFirstDisplay(atTop = false))
        assertFalse(HomeStaging.takeFirstDisplay(atTop = true))
    }

    @Test fun `ce que chaque etape montre`() {
        assertEquals(listOf(false, true, true, true), (0..HomeStaging.LAST).map { HomeStaging.shortcutsVisible(it) })
        assertEquals(listOf(false, false, true, true), (0..HomeStaging.LAST).map { HomeStaging.teamVisible(it) })
        assertEquals(listOf(0, 0, 1, 8), (0..HomeStaging.LAST).map { HomeStaging.rowsAllowed(it, 8) })
        assertEquals(0, HomeStaging.rowsAllowed(2, 0))
    }

    @Test fun `depart des etapes`() {
        val tiles = listOf(HomeSectionId.SHORTCUTS)
        val rows = listOf(HomeSectionId.SHORTCUTS, HomeSectionId.CHANNELS)
        assertTrue(HomeStaging.ready(HomeTopSlot.HERO, true, emptyList()))
        assertFalse(HomeStaging.ready(HomeTopSlot.LOADING, false, tiles))
        assertTrue(HomeStaging.ready(HomeTopSlot.LOADING, false, rows))
        assertTrue(HomeStaging.ready(HomeTopSlot.FAILURE, false, tiles))
        assertFalse(HomeStaging.ready(HomeTopSlot.NONE, false, emptyList()))
    }
}
