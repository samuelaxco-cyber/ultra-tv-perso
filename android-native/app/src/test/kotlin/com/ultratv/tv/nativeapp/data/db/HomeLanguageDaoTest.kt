package com.ultratv.tv.nativeapp.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.data.versions.bestCopies
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Rangées de suggestions de l'accueil : « sans anglais » en SQL, inchangé pour les autres appelants. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeLanguageDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), UltraDb::class.java).allowMainThreadQueries().build()
    private val movies get() = db.movieDao()
    private val series get() = db.seriesDao()

    @After fun close() = db.close()

    private fun mv(id: Long, name: String) =
        MovieEntity(id = id, providerId = 1, remoteId = "$id", name = name, poster = "p", categoryId = "c", streamUrl = "u", container = null, year = 2021, rating = 7.0, plot = null)

    private fun sr(id: Long, name: String) =
        SeriesEntity(id = id, providerId = 1, remoteId = "$id", name = name, poster = "p", categoryId = "c", year = 2021, rating = 7.0, plot = null, backdrop = "b")

    @Test fun requetesCopies_sansAnglaisSurDemandeSeulement() = runBlocking {
        movies.upsertAll(listOf(mv(1, "FR - Nocturne"), mv(2, "EN - Nocturne")))
        series.upsertAll(listOf(sr(1, "FR - Lagune"), sr(2, "EN - Lagune")))
        assertEquals(listOf(2L, 1L), movies.observeLatestCopies(1, 10).first().map { it.id })
        assertEquals(listOf(1L), movies.observeLatestCopies(1, 10, 1).first().map { it.id })
        assertEquals(listOf(1L), movies.observeTopRatedCopies(1, 10, 1).first().map { it.id })
        assertEquals(listOf(1L), movies.observeHeroesCopies(1, 10, 1).first().map { it.id })
        assertEquals(listOf(1L), series.observeLatestCopies(1, 10, 1).first().map { it.id })
        assertEquals(listOf(1L), series.observeTopRatedCopies(1, 10, 1).first().map { it.id })
        assertEquals(listOf(1L), series.observeHeroesCopies(1, 10, 1).first().map { it.id })
        assertEquals(listOf(2L, 1L), movies.latestCopies(1, 10).map { it.id })
    }

    @Test fun famille_touteslesCopies_laFrancaisePasse() = runBlocking {
        movies.upsertAll(listOf(mv(1, "FR - Nocturne HD"), mv(2, "EN - Nocturne 4K")))
        db.genreDao().insertAll(listOf(TitleGenreEntity(1, "MOVIE", "1", "FAMILY"), TitleGenreEntity(1, "MOVIE", "2", "FAMILY")))
        assertEquals(listOf(1L), movies.observeGenreCopies(1, "FAMILY", 10).first().bestCopies("fr").map { it.id })
        val key = movies.observeGenreCopies(1, "FAMILY", 10).first().single().groupKey
        assertEquals(listOf(1L, 2L), movies.copiesByGroupKeys(1, listOf(key)).map { it.id }.sorted())
    }

    @Test fun projectionsTrakt_portentLangueEtNom() = runBlocking {
        movies.upsertAll(listOf(mv(1, "FR - Nocturne")))
        assertEquals("fr", movies.liteChunk(1, 0, 10).single().lang)
        assertEquals("FR - Nocturne", movies.titleChunk(0, 10).single().name)
        assertEquals("fr", movies.suggestionInfo(listOf(1L)).single().lang)
    }
}
