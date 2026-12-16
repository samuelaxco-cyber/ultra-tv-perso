package com.ultratv.tv.nativeapp.data.tmdb

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.data.config.DeviceTokenStore
import com.ultratv.tv.nativeapp.data.config.FakeCipher
import com.ultratv.tv.nativeapp.data.db.MovieEntity
import com.ultratv.tv.nativeapp.data.profile.ProfileEntity
import com.ultratv.tv.nativeapp.data.db.TitleMetaEntity
import com.ultratv.tv.nativeapp.data.db.TitleRatingEntity
import com.ultratv.tv.nativeapp.data.db.UltraDb
import com.ultratv.tv.nativeapp.data.prefs.UserPreferencesStore
import com.ultratv.tv.nativeapp.data.profile.InMemoryProfileStateStore
import com.ultratv.tv.nativeapp.data.profile.ProfileRepository
import com.ultratv.tv.nativeapp.data.repo.RatingRanking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/** Notes combinées : cache, pannes, limite du jour, puis classement et lecture progressive du catalogue. Réseau simulé. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class RatingsClientTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(ctx, UltraDb::class.java).allowMainThreadQueries().build()
    private val job = Job()
    private var now = 1_800_000_000_000L
    private val asked = CopyOnWriteArrayList<String>()
    private var reply: (String) -> Pair<Int, String> = { 200 to full(8.0) }
    private val tokens = DeviceTokenStore(ctx.getSharedPreferences("tok", Context.MODE_PRIVATE), FakeCipher())
    private lateinit var prefs: UserPreferencesStore

    @Before fun setUp() {
        runBlocking { db.profileDao().insert(ProfileEntity(name = "Principal", color = 1, initial = "P")) }
        prefs = UserPreferencesStore(ctx, ProfileRepository(db.profileDao(), InMemoryProfileStateStore(), CoroutineScope(job + Dispatchers.Default)))
        runBlocking { prefs.setWorkerBase("https://worker.test") }
        tokens.save("jeton", "appareil")
    }
    @After fun close() { job.cancel(); db.close() }

    private fun client() = RatingsClient(
        OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            val what = url.queryParameter("tmdb")?.let { "#$it" } ?: url.queryParameter("title").orEmpty()
            asked += what
            val (code, body) = reply(what)
            if (code < 0) throw IOException("hors ligne")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("x").body(body.toResponseBody("application/json".toMediaType())).build()
        }.build(), tokens, prefs, db.ratingDao(),
    ) { now }

    private fun full(trakt: Double) = """{"ratings":{"trakt":$trakt}}"""
    private fun movie(rid: String, title: String, rating: Double?, year: Int? = 2020) =
        MovieEntity(providerId = 7, remoteId = rid, name = title, poster = "p", categoryId = "c", streamUrl = "u/$rid", container = "mp4", year = year, rating = rating, plot = null, backdrop = null, title = title)
    private fun meta(rid: String, tmdbId: Int, vote: Double, votes: Int) =
        TitleMetaEntity(providerId = 7, kind = "MOVIE", remoteId = rid, tmdbId = tmdbId, genreIds = null, releaseDate = null, vote = vote, votes = votes, popularity = null, fetchedAt = 1)
    private fun ranking(c: RatingsClient) = RatingRanking(ctx, c, db.ratingDao(), { 1L }) { now }
    private fun order() = runBlocking { db.movieDao().observeTopRated(7, 20).first().map { it.remoteId } }

    @Test fun reponseComplete_gardeeSeptJours_memeApresRedemarrage() = runBlocking {
        assertEquals(8.0, client().forTitle(TmdbKind.MOVIE, "Orbite", 2020)!!.average!!, 0.001)
        now += 6 * 24 * 3600_000L
        assertEquals(8.0, client().forTitle(TmdbKind.MOVIE, "Orbite", 2020)!!.average!!, 0.001)   // nouvelle instance : relu en base
        assertEquals(1, asked.size)
        now += 2 * 24 * 3600_000L; reply = { 200 to full(6.0) }
        assertEquals(6.0, client().forTitle(TmdbKind.MOVIE, "Orbite", 2020)!!.average!!, 0.001)
        assertEquals(2, asked.size)
    }

    @Test fun panne_ancienneNoteGardee_etPasDeRafale() = runBlocking {
        val c = client()
        c.forTitle(TmdbKind.MOVIE, "Orbite", 2020)
        now += 8 * 24 * 3600_000L; reply = { -1 to "" }
        val l = c.lookup(TmdbKind.MOVIE, "Orbite", 2020, null)
        assertEquals(RatingLookup.Outcome.FAILED, l.outcome); assertEquals(8.0, l.ratings!!.average!!, 0.001); assertFalse(l.settled)
        c.forTitle(TmdbKind.MOVIE, "Orbite", 2020)
        assertEquals(2, asked.size)   // deuxième demande immédiate : pas de nouvel appel
        now += 61_000; reply = { 200 to full(7.0) }
        assertEquals(7.0, c.forTitle(TmdbKind.MOVIE, "Orbite", 2020)!!.average!!, 0.001)
    }

    @Test fun pannePremiereDemande_rienNEstEnregistreCommeSansNote() = runBlocking {
        reply = { 502 to """{"error":"ratings_unavailable"}""" }
        assertNull(client().forTitle(TmdbKind.MOVIE, "Orbite", 2020))
        assertNull(db.ratingDao().get("MOVIE", "Orbite", 2020))
    }

    @Test fun reponsePartielle_moyenneRecalculeeQuandLesSourcesArrivent() = runBlocking {
        val c = client()
        reply = { 200 to """{"ratings":{"trakt":8.0},"partial":true,"quota":true,"retryAfter":3600}""" }
        val l = c.lookup(TmdbKind.MOVIE, "Orbite", 2020, null)
        assertTrue(l.quota); assertEquals(3_600_000L, l.retryAfterMs); assertEquals(8.0, l.ratings!!.average!!, 0.001)
        now += 3_601_000; reply = { 200 to """{"ratings":{"trakt":8.0,"imdb":6.0,"rt":70}}""" }
        val r = c.forTitle(TmdbKind.MOVIE, "Orbite", 2020)!!
        assertEquals(7.0, r.average!!, 0.001); assertFalse(r.partial)
        assertEquals(listOf("Trakt", "IMDb", "Rotten Tomatoes"), RatingsLogic.sources(r).map { it.name })
    }

    @Test fun partielleApresComplete_neFaitPasDisparaitreUneSource() = runBlocking {
        val c = client()
        reply = { 200 to """{"ratings":{"trakt":8.0,"imdb":6.0}}""" }
        c.forTitle(TmdbKind.MOVIE, "Orbite", 2020)
        now += 8 * 24 * 3600_000L; reply = { 200 to """{"ratings":{"trakt":9.0},"partial":true,"retryAfter":300}""" }
        val r = c.forTitle(TmdbKind.MOVIE, "Orbite", 2020)!!
        assertEquals(9.0, r.trakt!!, 0.001); assertEquals(6.0, r.imdb!!, 0.001)
    }

    @Test fun ficheOuverte_memeNotePourLaCarteEtLeClassement() = runBlocking {
        val c = client()
        assertEquals(8.0, c.forTmdb(TmdbKind.MOVIE, 27205, "Orbite", 2020)!!.average!!, 0.001)
        assertEquals(8.0, c.forTitle(TmdbKind.MOVIE, "Orbite", 2020)!!.average!!, 0.001)
        assertEquals(listOf("#27205"), asked.toList())
    }

    @Test fun nonRelie_aucunAppel() = runBlocking {
        tokens.clear()
        assertEquals(RatingLookup.Outcome.UNPAIRED, client().lookup(TmdbKind.MOVIE, "Orbite", 2020, null).outcome)
        assertTrue(asked.isEmpty())
    }

    @Test fun classement_verifiesDevantLesNotesFantaisistesDuFournisseur() = runBlocking {
        db.movieDao().upsertAll(listOf(movie("a", "Faux dix", 10.0), movie("b", "Vrai huit", 6.0), movie("c", "Surcoté", 9.5), movie("d", "Moyen", 6.8)))
        assertEquals(listOf("a", "c", "d", "b"), order())
        db.ratingDao().save(listOf(
            TitleRatingEntity("MOVIE", "Vrai huit", 2020, 8.0, null, null, null, 8.0, false, now, now),
            TitleRatingEntity("MOVIE", "Surcoté", 2020, 3.0, null, null, null, 3.0, false, now, now),
        ))
        val r = ranking(client())
        assertEquals(2, r.apply(7, "MOVIE"))
        assertEquals(listOf("b", "a", "d", "c"), order())
        assertEquals(0, r.apply(7, "MOVIE"))   // rien de neuf : aucune écriture
    }

    @Test fun lectureProgressive_connusDAbord_puisLeReste_etNotesReportees() = runBlocking {
        db.movieDao().upsertAll(listOf(movie("a", "Inconnu", 9.0), movie("b", "Connu", 5.0), movie("c", "Très connu", 5.0)))
        db.genreDao().upsertMeta(listOf(meta("a", 1, 9.9, 3), meta("b", 2, 7.0, 900), meta("c", 3, 8.5, 9000)))
        val c = client(); val r = ranking(c)
        r.apply(7, "MOVIE")
        assertEquals(3, r.run(7, pauseMs = 0, failPauseMs = 0))
        assertEquals(listOf("#3", "#2", "#1"), asked.toList())
        assertEquals(3 to 3, r.progress.value["MOVIE"]!!.let { it.done to it.total })
        now += 1_000
        assertEquals(3, r.apply(7, "MOVIE"))
        assertEquals(0, r.run(7, pauseMs = 0, failPauseMs = 0))   // tout est vérifié
    }

    @Test fun lectureProgressive_arretApresTroisPannes_ouAuPlafondDuJour() = runBlocking {
        db.movieDao().upsertAll((1..10).map { movie("$it", "Film $it", 5.0) })
        val c = client(); val r = ranking(c)
        reply = { -1 to "" }
        assertEquals(0, r.run(7, 0, 0)); assertEquals(3, asked.size)
        now += 61_000; reply = { 200 to full(8.0) }
        assertEquals(4, r.run(7, 0, 0, today = "2027-01-15", cap = 4))
        assertEquals(0, r.run(7, 0, 0, today = "2027-01-15", cap = 4))
        assertEquals(6, r.run(7, 0, 0, today = "2027-01-16", cap = 100))
    }

    @Test fun lectureProgressive_limiteDuJour_continueEtCompleteLeLendemain() = runBlocking {
        db.movieDao().upsertAll(listOf(movie("1", "Un", 5.0), movie("2", "Deux", 6.0)))
        val r = ranking(client())
        reply = { 200 to """{"ratings":{"trakt":8.0},"partial":true,"quota":true,"retryAfter":3600}""" }
        assertEquals(2, r.run(7, 0, 0)); assertTrue(r.progress.value["MOVIE"]!!.quota)
        assertEquals(0, r.run(7, 0, 0))
        now += 3_601_000; reply = { 200 to """{"ratings":{"trakt":8.0,"imdb":6.0}}""" }
        assertEquals(2, r.run(7, 0, 0)); assertFalse(r.progress.value["MOVIE"]!!.quota)
        assertEquals(7.0, db.ratingDao().get("MOVIE", "Un", 2020)!!.score!!, 0.001)
    }
}
