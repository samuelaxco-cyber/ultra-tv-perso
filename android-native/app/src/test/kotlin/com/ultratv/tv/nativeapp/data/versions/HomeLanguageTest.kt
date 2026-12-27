package com.ultratv.tv.nativeapp.data.versions

import com.ultratv.tv.nativeapp.data.db.CatalogLite
import com.ultratv.tv.nativeapp.data.db.CategoryEntity
import com.ultratv.tv.nativeapp.data.db.MovieEntity
import com.ultratv.tv.nativeapp.data.db.TitleSuggestion
import com.ultratv.tv.nativeapp.data.repo.LanguageDetector
import com.ultratv.tv.nativeapp.data.trakt.TraktAvailability
import com.ultratv.tv.nativeapp.data.trakt.TraktCard
import com.ultratv.tv.nativeapp.data.trakt.TraktItem
import com.ultratv.tv.nativeapp.data.trakt.TraktListRow
import com.ultratv.tv.nativeapp.data.trakt.TraktRows
import com.ultratv.tv.nativeapp.data.trakt.TraktUpNextCard
import com.ultratv.tv.nativeapp.ui.home.HomeGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLanguageTest {
    private fun english(name: String, categoryLang: String = "") =
        HomeLanguage.isEnglish(name, LanguageDetector.forItem(name, categoryLang), categoryLang == "fr")

    @Test fun regleDeBase() {
        assertFalse(english("FR - Nocturne"))
        assertTrue(english("EN - Nocturne"))
        assertTrue(english("4K-EN - Nocturne"))
        assertFalse(english("4K-FR - Nocturne"))
        assertFalse(english("Nocturne [MULTI]"))
        assertFalse(english("Nocturne MULTI-AUDIO"))
        assertFalse(english("EN - Nocturne [MULTI]"))
        assertFalse(english("Nocturne"))
    }

    @Test fun multiSubSeul_versionOriginale_saufMarqueurFrancais() {
        assertTrue(english("Nocturne [MULTI-SUB]"))
        assertTrue(english("Nocturne MULTI SUBS"))
        assertTrue(english("EN - Nocturne [MULTISUB]"))
        assertFalse(english("FR - Nocturne [MULTI-SUB]"))
        assertFalse(english("Nocturne VOSTFR [MULTI-SUB]"))
        assertFalse(english("Nocturne [MULTI-SUB]", categoryLang = "fr"))
        assertFalse(english("Nocturne [MULTI-SUB] [MULTI-AUDIO]"))
    }

    @Test fun prefixePerimeStocke_luQuandMeme() {
        // Ligne écrite avant la reconnaissance de « 4K-EN - » : lang vide en base.
        assertTrue(HomeLanguage.isEnglish("4K-EN - Nocturne", ""))
        assertEquals(null, LanguageDetector.byPrefix("4K - Nocturne"))
    }

    @Test fun applicationEnAnglais_rienNEstEcarte() {
        assertEquals("", HomeLanguage.preferred("en"))
        assertEquals("fr", HomeLanguage.preferred("fr"))
        assertTrue(HomeGuard(preferredLang = "").suggests(mv(1, "EN - Nocturne")))
        assertFalse(HomeGuard(preferredLang = "fr").suggests(mv(1, "EN - Nocturne")))
        assertTrue(HomeGuard(preferredLang = "fr").allows("MOVIE", 1, null, "Nocturne"))
    }

    @Test fun categorieFrancaise_gardeLeMultiSub() {
        val guard = HomeGuard.of(emptySet(), listOf(CategoryEntity(providerId = 1, kind = "MOVIE", remoteId = "c", name = "FR | FILMS")), emptySet())
            .copy(preferredLang = "fr")
        assertTrue(guard.suggests(mv(1, "Nocturne [MULTI-SUB]", cat = "c")))
        assertFalse(guard.suggests(mv(2, "Nocturne [MULTI-SUB]", cat = "autre")))
    }

    @Test fun copieFrancaise_remplaceLAnglaise() {
        val copies = listOf(mv(1, "EN - Nocturne 4K"), mv(2, "FR - Nocturne HD"))
        val guard = HomeGuard(preferredLang = "fr")
        assertEquals(listOf(2L), copies.filter { guard.suggests(it) }.bestCopies("fr").map { it.id })
        // « Parce que » : le représentant SQL anglais est remplacé par la copie française.
        assertEquals(listOf(2L), guard.suggestedSimilar(listOf(copies[0]), copies).map { it.id })
        assertEquals(emptyList<Long>(), guard.suggestedSimilar(listOf(copies[0]), listOf(copies[0])).map { it.id })
    }

    // ── Trakt ────────────────────────────────────────────────────────────────

    private val item = TraktItem(isShow = false, tmdb = null, year = 2021, title = "Nocturne", keys = listOf("nocturne"))
    private fun lite(id: Long, lang: String, year: Int? = 2021) = CatalogLite(id, "Nocturne", null, year, 7.0, lang)
    private fun pick(preferred: String, vararg entries: CatalogLite) =
        TraktAvailability.resolve(listOf(item), mapOf("nocturne" to entries.toList()), emptyMap(), preferred).single().id

    @Test fun trakt_preferenceDeLangue_anneeRespectee() {
        assertEquals(4L, pick("fr", lite(1, "en"), lite(2, ""), lite(3, "MULTI"), lite(4, "fr")))
        assertEquals(3L, pick("fr", lite(1, "en"), lite(2, ""), lite(3, "MULTI")))
        assertEquals(2L, pick("fr", lite(1, "en"), lite(2, "")))
        // Sans préférence : la première, comme avant.
        assertEquals(1L, pick("", lite(1, "en"), lite(4, "fr")))
        // La langue ne fait jamais préférer une autre année.
        assertEquals(1L, pick("fr", lite(1, "en"), lite(4, "fr", year = null)))
    }

    @Test fun trakt_seulesLesSuggestionsSontFiltrees() {
        val en = TraktCard(false, 1, "Nocturne", null, 2021, null)
        val fr = TraktCard(false, 2, "Nocturne", null, 2021, null)
        val both = listOf(en, fr)
        val rows = TraktRows(
            watchlist = both, recommendations = both, trending = both, popular = both,
            lists = listOf(
                TraktListRow("123", "Mes favoris", both), TraktListRow("chart-watched-movies", "Semaine", both),
                TraktListRow("chart-new-episodes", "Nouveaux", both), TraktListRow("chart-genre-drama", "Drames", listOf(en)),
            ),
            upNext = listOf(TraktUpNextCard(en, 1, 1)), recent = both, weekly = both,
        )
        val info = mapOf(1L to TitleSuggestion(1, null, "EN - Nocturne", "en"), 2L to TitleSuggestion(2, null, "FR - Nocturne", "fr"))
        val out = HomeGuard(preferredLang = "fr").filterTrakt(rows, 1) { info[it.id] }
        assertEquals(both, out.watchlist)
        assertEquals(both, out.recent)
        assertEquals(1, out.upNext.size)
        listOf(out.recommendations, out.trending, out.popular, out.weekly).forEach { assertEquals(listOf(fr), it) }
        assertEquals(mapOf("123" to both, "chart-watched-movies" to listOf(fr), "chart-new-episodes" to both), out.lists.associate { it.id to it.cards })
    }

    private fun mv(id: Long, name: String, cat: String? = null) =
        MovieEntity(id = id, providerId = 1, remoteId = "r$id", name = name, poster = "p", categoryId = cat, streamUrl = "u", container = null, year = 2021, rating = 7.0, plot = null)
}

/** Une carte Trakt refusée est remplacée par une autre copie acceptable du même titre, sinon retirée. */
class HomeTraktReplacementTest {
    private val guard = com.ultratv.tv.nativeapp.ui.home.HomeGuard(blockedCategories = setOf("MOVIE:1:cachee"), preferredLang = "fr")
    private fun card(id: Long) = com.ultratv.tv.nativeapp.data.trakt.TraktCard(false, id, "Dune", "p", 2021, 8.0)
    private fun info(id: Long, cat: String, name: String, lang: String) = com.ultratv.tv.nativeapp.data.db.TitleSuggestion(id, cat, name, lang)
    private fun copy(id: Long, cat: String, name: String, lang: String) =
        com.ultratv.tv.nativeapp.data.db.TitleCopy(1, id, "Dune", null, 2021, 8.0, cat, name, lang, 1)
    private fun filter(info: com.ultratv.tv.nativeapp.data.db.TitleSuggestion, vararg copies: com.ultratv.tv.nativeapp.data.db.TitleCopy) =
        guard.filterTrakt(com.ultratv.tv.nativeapp.data.trakt.TraktRows.EMPTY.copy(watchlist = listOf(card(1)), popular = listOf(card(1))), 1, copies = { copies.toList() }) { info }

    @org.junit.Test fun `copie francaise masquee - la watchlist garde l'anglaise, les suggestions non`() {
        val r = filter(info(1, "cachee", "FR - Dune", "fr"), copy(2, "ok", "EN - Dune", "en"))
        org.junit.Assert.assertEquals(listOf(2L), r.watchlist.map { it.id })
        org.junit.Assert.assertEquals("p", r.watchlist.single().poster)
        org.junit.Assert.assertTrue(r.popular.isEmpty())
    }

    @org.junit.Test fun `carte anglaise - la copie francaise visible prend sa place`() {
        val r = filter(info(1, "ok", "EN - Dune", "en"), copy(2, "ok", "Dune MULTI", "MULTI"), copy(3, "ok", "FR - Dune", "fr"), copy(4, "cachee", "FR - Dune 4K", "fr"))
        org.junit.Assert.assertEquals(listOf(3L), r.popular.map { it.id })
        org.junit.Assert.assertEquals(listOf(1L), r.watchlist.map { it.id })
    }
}
