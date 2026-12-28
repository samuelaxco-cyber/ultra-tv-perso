package com.ultratv.tv.nativeapp.data.db

import androidx.paging.PagingSource
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.data.repo.IncrementalTable
import java.util.GregorianCalendar
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Tri « Date de sortie » : au jour près, gardé par la resynchro, mis à jour avec les fiches TMDB, suivi par un index. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class SortDateTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), UltraDb::class.java).allowMainThreadQueries().build()
    private val movies get() = db.movieDao()
    private val series get() = db.seriesDao()

    @After fun close() = db.close()

    private fun mv(rid: String, year: Int?, date: Int = 0, added: Long = 0) = MovieEntity(providerId = 1, remoteId = rid, name = "Film $rid", poster = null,
        categoryId = "c", streamUrl = "u", container = null, year = year, rating = 7.0, plot = null, addedKey = added, providerDate = date)

    private fun sr(rid: String, year: Int?, date: Int = 0, added: Long = 0) = SeriesEntity(providerId = 1, remoteId = rid, name = "Série $rid", poster = null,
        categoryId = "c", year = year, rating = 7.0, plot = null, addedKey = added, providerDate = date)

    private fun meta(rid: String, date: String?, kind: String = "MOVIE") = TitleMetaEntity(1, kind, rid, 1, "", date, null, null, null, 1L)

    private suspend fun <T : Any> page(src: PagingSource<Int, T>) =
        (src.load(PagingSource.LoadParams.Refresh(null, 50, false)) as PagingSource.LoadResult.Page).data

    private suspend fun order() = page(movies.pagedFilteredByYear(1, 0, listOf(""), 0, 0, 0)).map { it.remoteId }

    @Test fun calculInitial() {
        val cap = SortDate.cap(GregorianCalendar(2026, 11, 27))
        assertEquals(20270127, cap)
        assertEquals(20240517, SortDate.initial(20240517, 2024, cap))
        assertEquals(20240000, SortDate.initial(0, 2024, cap))
        assertEquals(20240000, SortDate.initial(20301231, 2024, cap))   // date fantaisiste : l'année
        assertEquals(0, SortDate.initial(0, 2999, cap))
        assertEquals(0, SortDate.initial(0, null, cap))
        assertEquals(0, SortDate.parse("2024-00-10"))
    }

    @Test fun ordre_dansUneMemeAnnee_dateInconnueEnDernier_partout() = runBlocking {
        movies.upsertAll(listOf(mv("mars", 2025, 20250310, added = 90), mv("nov", 2025, 20251120, added = 10), mv("annee", 2025, added = 99),
            mv("rien", null, added = 100), mv("vieux", 2024, 20241231), mv("juin", 2025, 20250601, added = 1)))
        val expected = listOf("nov", "juin", "mars", "annee", "vieux", "rien")
        assertEquals(expected, order())
        assertEquals(expected, page(movies.pagedFilteredInCategory(1, "c", 0, listOf(""), 4, 0, 0, 0)).map { it.remoteId })
        assertEquals(expected, movies.observeRowFiltered(1, "c", 4, 0, 0, 0, 20).first().map { it.remoteId })
        db.genreDao().insertAll(expected.map { TitleGenreEntity(1, "MOVIE", it, "ACTION", 0) })
        assertEquals(expected, page(movies.pagedGenreByYear(1, listOf("ACTION"), 1, 0, listOf(""), 0, 0, 0)).map { it.remoteId })
        assertEquals(expected, movies.observeGenreRowFiltered(1, "ACTION", 4, 0, 0, 0, 20).first().map { it.remoteId })
        // Le tri « Ajouts récents » ne regarde que la date d'ajout.
        assertEquals(listOf("rien", "annee", "mars", "nov", "juin", "vieux"), page(movies.pagedFilteredByRecent(1, 0, listOf(""), 0, 0, 0)).map { it.remoteId })
    }

    @Test fun series_memeRegle() = runBlocking {
        series.upsertAll(listOf(sr("mars", 2025, 20250310), sr("nov", 2025, 20251120), sr("annee", 2025), sr("rien", null)))
        val expected = listOf("nov", "mars", "annee", "rien")
        assertEquals(expected, page(series.pagedFilteredByYear(1, 0, listOf(""), 0, 0, 0)).map { it.remoteId })
        assertEquals(expected, page(series.pagedFilteredInCategory(1, "c", 0, listOf(""), 4, 0, 0, 0)).map { it.remoteId })
        assertEquals(expected, series.observeRowFiltered(1, "c", 4, 0, 0, 0, 20).first().map { it.remoteId })
        db.genreDao().insertAll(expected.map { TitleGenreEntity(1, "SERIES", it, "ACTION", 0) })
        assertEquals(expected, page(series.pagedGenreByYear(1, listOf("ACTION"), 1, 0, listOf(""), 0, 0, 0)).map { it.remoteId })
        assertEquals(expected, series.observeGenreRowFiltered(1, "ACTION", 4, 0, 0, 0, 20).first().map { it.remoteId })
        db.genreDao().upsertMeta(listOf(meta("annee", "2025-12-05", "SERIES")))
        assertEquals(1, series.refreshSortDates(1))
        assertEquals(listOf("annee", "nov", "mars", "rien"), page(series.pagedFilteredByYear(1, 0, listOf(""), 0, 0, 0)).map { it.remoteId })
    }

    @Test fun fichesTmdb_prioritaires_maisPasLesMauvaisesCorrespondancesNiLeFutur() = runBlocking {
        movies.upsertAll(listOf(mv("tmdb", 2025, 20250101), mv("ecart", 2025, 20250301), mv("futur", 2025), mv("casse", 2025),
            mv("vod", 2025), mv("sansAnnee", null)))
        db.genreDao().upsertMeta(listOf(meta("tmdb", "2025-08-15"), meta("ecart", "1975-05-02"), meta("futur", "2099-01-01"),
            meta("casse", "2025-99-99"), meta("sansAnnee", "1999-03-31")))
        movies.upsertVodInfo("vod", "2025-04-04")
        movies.refreshSortDates(1)
        val by = listOf("tmdb", "ecart", "futur", "casse", "vod", "sansAnnee").associateWith { movies.byRemoteId(1, it)!!.sortDate }
        assertEquals(mapOf("tmdb" to 20250815, "ecart" to 20250301, "futur" to 20250000, "casse" to 20250000, "vod" to 20250404, "sansAnnee" to 19990331), by)
        assertEquals(0, movies.refreshSortDates(1))   // rien à réécrire : la grille n'est pas dérangée
    }

    private suspend fun MovieDao.upsertVodInfo(rid: String, date: String) {
        db.openHelper.writableDatabase.execSQL("INSERT INTO vod_info (providerId, remoteId, releaseDate, fetchedAt) VALUES (1, '$rid', '$date', 1)")
    }

    private suspend fun sync(rows: List<MovieEntity>) = db.withTransaction {
        val p = IncrementalTable.MOVIES.begin(db.openHelper.writableDatabase, 1)
        p.write(rows)
        p.finish()
        p.updated
    }

    @Test fun resynchro_gardeLaDateDeTri_etRecoitCelleDuFournisseur() = runBlocking {
        sync(listOf(mv("a", 2025, added = 1), mv("b", 2025, added = 2)))
        db.genreDao().upsertMeta(listOf(meta("a", "2025-08-15")))
        movies.refreshSortDates(1)
        // Même liste, puis une liste où le fournisseur change la date d'ajout et donne une date de sortie.
        assertEquals(0, sync(listOf(mv("a", 2025, added = 1), mv("b", 2025, added = 2))))
        assertEquals(20250815, movies.byRemoteId(1, "a")!!.sortDate)
        sync(listOf(mv("a", 2025, added = 5), mv("b", 2025, 20250901, added = 2)))
        assertEquals(20250815, movies.byRemoteId(1, "a")!!.sortDate)
        assertEquals(5L, movies.byRemoteId(1, "a")!!.addedKey)
        movies.refreshSortDates(1)
        assertEquals(listOf("b", "a"), order())
    }

    @Test fun leTriSuitUnIndex() {
        db.openHelper.writableDatabase
        for (t in listOf("movie", "series")) {
            val rep = "repAll"
            db.openHelper.readableDatabase.query("EXPLAIN QUERY PLAN SELECT * FROM $t WHERE providerId = 1 AND $rep = 1 ORDER BY sortDate DESC, addedKey DESC, remoteId DESC LIMIT 60").use {
                val plan = buildString { while (it.moveToNext()) appendLine(it.getString(it.columnCount - 1)) }
                assertTrue(plan, plan.contains("index_${t}_providerId_sortDate_addedKey_remoteId"))
                assertTrue(plan, !plan.contains("TEMP B-TREE"))
            }
        }
    }
}
