package com.ultratv.tv.nativeapp.ui.home

import com.ultratv.tv.nativeapp.data.tmdb.TmdbKind
import com.ultratv.tv.nativeapp.ui.catalog.PosterItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class HomeRowsReuseTest {
    private fun card(i: Long) = PosterCardUi("m$i", PosterItem(i, "Titre $i", null, 2024, null), isShow = false, kind = TmdbKind.MOVIE)

    private fun rows(movies: Int = 2, listB: Int = 2, title: String = "X") = HomeRows(
        latestMovies = (1L..movies).map { card(it) },
        latestSeries = listOf(card(9)),
        traktLists = listOf(TraktListUi("a", "A", listOf(card(1))), TraktListUi("b", "B", (1L..listB).map { card(it) })),
        libraries = listOf(LibraryShelfUi(1, "Salon", listOf(card(3)))),
        becauseTitle = title,
    )

    @Test fun `tout egal - rend le precedent`() {
        val prev = rows()
        assertSame(prev, rows().reusing(prev))
    }

    @Test fun `seule la liste modifiee est neuve`() {
        val prev = rows()
        val next = rows(movies = 3)
        val r = next.reusing(prev)
        assertEquals(next, r)
        assertEquals(next.order, r.order)
        assertSame(next.latestMovies, r.latestMovies)
        assertSame(prev.latestSeries, r.latestSeries)
        assertSame(prev.traktLists, r.traktLists)
        assertSame(prev.libraries, r.libraries)
    }

    @Test fun `liste imbriquee - l'element egal est repris`() {
        val prev = rows()
        val r = rows(listB = 3).reusing(prev)
        assertNotSame(prev.traktLists, r.traktLists)
        assertSame(prev.traktLists[0], r.traktLists[0])
        assertEquals(3, r.traktLists[1].cards.size)
    }

    @Test fun `champ simple modifie - les listes restent les memes`() {
        val prev = rows()
        val r = rows(title = "Y").reusing(prev)
        assertEquals("Y", r.becauseTitle)
        assertSame(prev.latestMovies, r.latestMovies)
    }
}
