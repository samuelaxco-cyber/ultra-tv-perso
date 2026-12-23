package com.ultratv.tv.nativeapp.data.db

import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Identifiants TMDB partagés (`title_id`) et départage à note égale, identique quel que soit l'ordre d'insertion. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TitleIdDaoTest {
    private val dbs = ArrayList<UltraDb>()
    private fun open() = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), UltraDb::class.java)
        .allowMainThreadQueries().build().also { dbs += it }
    private val db = open()
    private val dao get() = db.titleIdDao()
    private val genres get() = db.genreDao()

    @After fun close() = dbs.forEach { it.close() }

    private fun mv(rid: String, title: String, year: Int? = 2020) = MovieEntity(
        providerId = 1, remoteId = rid, name = title, title = title, poster = "p", categoryId = "c", streamUrl = "u", container = null, year = year, rating = 7.0, plot = null,
    )

    private fun sr(rid: String, title: String) = SeriesEntity(providerId = 1, remoteId = rid, name = title, title = title, poster = "p", categoryId = "c", year = null, rating = 7.0, plot = null)

    private fun meta(rid: String, tmdb: Int?, kind: String = "MOVIE") =
        TitleMetaEntity(1, kind, rid, tmdb, "28", "2020-01-01", 8.0, 900, 3.0, 5L, imdbId = "tt1", metaVer = 2)

    @Test fun departageANoteEgale_memeOrdreSurDeuxAppareils() = runBlocking {
        suspend fun order(base: UltraDb, rids: List<String>): List<List<String>> {
            base.movieDao().upsertAll(rids.map { mv(it, "Film $it") })
            val dao = base.movieDao()
            suspend fun load(p: PagingSource<Int, MovieEntity>) =
                (p.load(PagingSource.LoadParams.Refresh(null, 100, false)) as PagingSource.LoadResult.Page).data.map { it.remoteId }
            return listOf(load(dao.pagedFilteredByRating(1, 0, listOf(""), 0, 0, 0)), load(dao.pagedFilteredInCategory(1, "c", 0, listOf(""), 2, 0, 0, 0)))
        }
        val a = order(db, listOf("10", "30", "20"))
        val b = order(open(), listOf("20", "10", "30"))
        assertEquals(a, b)
        assertEquals(listOf("30", "20", "10"), a[0])
    }

    @Test fun locaux_groupesParTitreEtAnnee_sansCeuxDejaConnus() = runBlocking {
        db.movieDao().upsertAll(listOf(mv("1", "Orbite"), mv("2", "Orbite"), mv("3", "Connu"), mv("4", "Sans identifiant"), mv("5", "x".repeat(201)), mv("6", ""), mv("7", "Sans année", null), mv("8", "Homonyme"), mv("9", "Homonyme")))
        genres.upsertMeta(listOf(meta("1", 40), meta("2", 40), meta("3", 3), meta("4", null), meta("5", 5), meta("6", 6), meta("7", 7), meta("8", 8), meta("9", 88)))
        dao.save(listOf(TitleIdEntity("MOVIE", "Connu", 2020, 3)))
        // « Homonyme » : deux œuvres différentes au même titre et à la même année, jamais partagées.
        assertEquals(listOf(TitleIdRow("Orbite", 2020, 40), TitleIdRow("Sans année", 0, 7)), dao.localMovies(1, 10).sortedBy { it.title })
        assertEquals(1, dao.localMovies(1, 1).size)
        db.seriesDao().upsertAll(listOf(sr("9", "Marée")))
        genres.upsertMeta(listOf(meta("9", 9, "SERIES")))
        assertEquals(listOf(TitleIdRow("Marée", 0, 9)), dao.localSeries(1, 10))
    }

    @Test fun appliquer_ecritSeulementLesFichesAbsentesOuDifferentes() = runBlocking {
        db.movieDao().upsertAll(listOf(mv("1", "Absent"), mv("2", "Différent"), mv("3", "Pareil"), mv("4", "Introuvable"), mv("5", "Autre")))
        genres.upsertMeta(listOf(meta("2", 99), meta("3", 3), meta("4", null)))
        genres.insertFacets(listOf(TitleFacetEntity(1, "MOVIE", "2", "SG_1"), TitleFacetEntity(1, "MOVIE", "3", "SG_2")))
        dao.save(listOf("Absent" to 1, "Différent" to 2, "Pareil" to 3, "Introuvable" to 4).map { TitleIdEntity("MOVIE", it.first, 2020, it.second) })

        assertEquals(3, dao.applyMovies(1, 100))
        for ((rid, id) in listOf("1" to 1, "2" to 2, "4" to 4)) {
            val x = genres.metaRow(1, "MOVIE", rid)!!
            assertEquals(id, x.tmdbId); assertEquals(0, x.metaVer)
            assertNull(x.genreIds); assertNull(x.imdbId); assertNull(x.votes)
        }
        assertEquals(meta("3", 3), genres.metaRow(1, "MOVIE", "3"))
        assertNull(genres.metaRow(1, "MOVIE", "5"))
        db.openHelper.readableDatabase.query("SELECT remoteId FROM title_facet").use { assertEquals(1, it.count); it.moveToFirst(); assertEquals("3", it.getString(0)) }
        // Reprises par l'enrichissement, identifiant connu, sans compter comme terminées.
        assertEquals(mapOf("1" to 1, "2" to 2, "4" to 4, "5" to null), genres.metaPendingMovies(1, 10).associate { it.remoteId to it.tmdbId })
        assertEquals(1, genres.metaDone(1, "MOVIE"))
        assertEquals(0, dao.applyMovies(1, 200))
    }

    @Test fun appliquer_series_etFicheSeuleIgnoreeParLeClassement() = runBlocking {
        db.seriesDao().upsertAll(listOf(sr("9", "Marée")))
        dao.save(listOf(TitleIdEntity("SERIES", "Marée", 0, 9)))
        assertEquals(1, dao.applySeries(1, 100))
        assertEquals(0, genres.pendingSeries(1, 0, 10).single().mask)
        genres.upsertMeta(listOf(meta("9", 9, "SERIES")))
        assertEquals(8, genres.pendingSeries(1, 0, 10).single().mask)
    }

    @Test fun pageParNote_sansTriComplet() {
        for (t in listOf("movie", "series")) {
            for ((order, index) in listOf(
                "sortRank DESC, sortRating DESC, addedKey DESC, remoteId DESC" to "sortRank_sortRating_addedKey_remoteId",
                "addedKey DESC, remoteId DESC" to "providerId_addedKey_remoteId",
            )) db.openHelper.readableDatabase.query("EXPLAIN QUERY PLAN SELECT * FROM $t WHERE providerId = 1 ORDER BY $order LIMIT 30").use {
                val plan = StringBuilder()
                while (it.moveToNext()) plan.appendLine(it.getString(it.getColumnIndexOrThrow("detail")))
                assertTrue(plan.toString(), index in plan && "TEMP B-TREE" !in plan)
            }
        }
    }
}
