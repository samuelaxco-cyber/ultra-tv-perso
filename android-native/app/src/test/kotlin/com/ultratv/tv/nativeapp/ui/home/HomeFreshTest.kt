package com.ultratv.tv.nativeapp.ui.home

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeFreshTest {
    /** Panne signalée le 27 déc. : une appli laissée ouverte gardait le classement de la veille. */
    @Test fun accueilLaisseOuvert_relitRegulierement_etSArreteEnLeQuittant() = runTest {
        var n = 0
        val job = launch { whileHomeVisible(alreadyOpen = false) { n++ } }
        advanceTimeBy(RATINGS_START_MS - 1); runCurrent(); assertEquals(0, n)
        advanceTimeBy(1); runCurrent(); assertEquals(1, n)
        advanceTimeBy(4 * RATINGS_EVERY_MS); runCurrent(); assertEquals(5, n)
        job.cancel(); advanceTimeBy(RATINGS_EVERY_MS); runCurrent(); assertEquals(5, n)
    }

    @Test fun retourSurLAccueil_relitToutDeSuite() = runTest {
        var n = 0
        val job = launch { whileHomeVisible(alreadyOpen = true) { n++ } }
        advanceTimeBy(RATINGS_BACK_MS); runCurrent(); assertEquals(1, n)
        job.cancel()
    }
}
