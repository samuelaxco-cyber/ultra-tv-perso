package com.ultratv.tv.nativeapp.data.trakt

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.data.db.MovieEntity
import com.ultratv.tv.nativeapp.data.db.UltraDb
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Après une mise à jour, les rangées persistées (copie anglaise) sont recalculées sans synchro ni changement chez Trakt. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TraktHomeLanguageTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), UltraDb::class.java).allowMainThreadQueries().build()

    @After fun close() = db.close()

    private fun mv(id: Long, name: String) =
        MovieEntity(id = id, providerId = 1, remoteId = "$id", name = name, poster = null, categoryId = null, streamUrl = "u", container = null, year = 2021, rating = 7.0, plot = null)

    @Test fun rangeesPersistees_remplaceesAuLancement() = runBlocking {
        db.movieDao().upsertAll(listOf(mv(1, "EN - Nocturne"), mv(2, "FR - Nocturne")))
        val store = FileTraktStore(java.nio.file.Files.createTempDirectory("trakt-lang").toFile())
        val old = TraktRows(emptyList(), listOf(TraktCard(false, 1, "Nocturne", null, 2021, 7.0)))
        store.writeRows(TraktRowsCodec.encode(mapOf(1L to old)))
        val source = object : TraktLibrarySource {
            override val isPaired get() = true
            override suspend fun fetch(lang: String): String =
                """{"linked":true,"updatedAt":1,"watchlist":[],"recommendations":[{"type":"movie","title":"Nocturne","year":2021,"keys":["nocturne"]}],"watched":{"movies":[],"shows":[]}}"""
        }
        val repo = TraktLibraryRepository(source, store) { 1_000_000L }
        repo.refreshIfStale("fr")
        val matcher = TraktCatalogMatcher(
            movies = db.movieDao(), series = db.seriesDao(), repo = repo, store = store,
            catalogStamp = { flowOf(1L) }, preferredLang = flowOf("fr"),
        )
        val rows = withTimeout(20_000) { matcher.rows(flowOf(1L)).first { it.recommendations.singleOrNull()?.id == 2L } }
        assertEquals(2L, rows.recommendations.single().id)
    }
}
