package com.ultratv.tv.nativeapp.ui.home

import com.ultratv.tv.nativeapp.data.db.WatchHistoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnePerWorkTest {
    private fun h(kind: String, rid: String, title: String) =
        WatchHistoryEntity(providerId = 1, kind = kind, remoteId = rid, title = title, poster = null, streamUrl = "u")

    private fun kept(list: List<WatchHistoryEntity>, ids: Map<String, Int> = emptyMap()) = onePerWork(list) { ids[it.remoteId] }.map { it.remoteId }

    @Test fun episodeEnDeuxLangues_uneSeuleCarte_laPlusRecente() {
        val l = listOf(h("EPISODE", "fr", "CIA · S01E01 · Énergie dirigée"), h("EPISODE", "en", "CIA · S01E01 · Directed Energy"))
        assertEquals(listOf("fr"), kept(l))
    }

    @Test fun titreTraduit_reuniParIdentifiantTmdb() {
        val l = listOf(h("MOVIE", "fr", "Y a-t-il un flic pour sauver le monde ?"), h("MOVIE", "en", "The Naked Gun"))
        assertEquals(listOf("fr"), kept(l, mapOf("fr" to 7, "en" to 7)))
        assertEquals(listOf("fr", "en"), kept(l))
    }

    @Test fun autreEpisodeOuAutreOeuvre_conserve() {
        val l = listOf(h("EPISODE", "a", "CIA · S01E02 · Deux"), h("EPISODE", "b", "CIA · S01E01 · Un"), h("MOVIE", "c", "Clayface"))
        assertEquals(listOf("a", "b", "c"), kept(l, mapOf("a" to 3, "b" to 3, "c" to 3)))
    }

    @Test fun retirer_memeSerie_memeFilm_maisPasUnAutre() {
        assertTrue(sameWork(h("EPISODE", "a", "CIA · S01E02 · Deux"), h("EPISODE", "b", "CIA · S01E01 · Un")))
        assertTrue(sameWork(h("EPISODE", "a", "CIA (FR) · S01E02").copy(parentRemoteId = "9"), h("EPISODE", "b", "The CIA · S01E01").copy(parentRemoteId = "9")))
        assertTrue(sameWork(h("MOVIE", "a", "Clayface"), h("MOVIE", "b", "Clayface")))
        assertFalse(sameWork(h("MOVIE", "a", "CIA"), h("EPISODE", "b", "CIA · S01E01 · Un")))
        assertFalse(sameWork(h("MOVIE", "a", ""), h("MOVIE", "b", "")))
    }
}
