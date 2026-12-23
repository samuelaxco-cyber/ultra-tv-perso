package com.ultratv.tv.nativeapp.data.repo

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Titres retirés de « Continuer à regarder » : gardés en mémoire pour ne pas revenir du compte. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HistoryRemovalsTest {
    private val r = HistoryRemovals(ApplicationProvider.getApplicationContext())
    private fun e(rid: String, at: Long, profile: Long = 1) = RemovedEntry(7, profile, "MOVIE", rid, at, "Titre", null)

    @Test fun retraitRetenu_parProfilEtParTitre() {
        r.removed(e("42", 1_000))
        assertEquals(1_000L, r.at(7, 1, "MOVIE", "42"))
        assertEquals(0L, r.at(7, 2, "MOVIE", "42"))
        assertEquals(0L, r.at(7, 1, "MOVIE", "43"))
        assertEquals(listOf("42"), r.since(7, 999).map { it.remoteId })
        assertTrue(r.since(7, 1_000).isEmpty())
    }

    @Test fun historiqueEfface_couvreToutLeProfil_ouTous() {
        r.cleared(1, 5_000)
        assertEquals(5_000L, r.at(7, 1, "MOVIE", "x"))
        assertEquals(0L, r.at(7, 2, "MOVIE", "x"))
        r.cleared(null, 6_000)
        assertEquals(6_000L, r.at(7, 2, "EPISODE", "y"))
    }

    @Test fun lesPlusAnciensSontOublies() {
        repeat(HistoryRemovals.MAX + 5) { r.removed(e("$it", 1_000L + it)) }
        assertTrue(r.since(7, 0).size <= HistoryRemovals.MAX)
        assertEquals(1_000L + HistoryRemovals.MAX + 4, r.at(7, 1, "MOVIE", "${HistoryRemovals.MAX + 4}"))
        assertEquals(0L, r.at(7, 1, "MOVIE", "0"))
    }
}
