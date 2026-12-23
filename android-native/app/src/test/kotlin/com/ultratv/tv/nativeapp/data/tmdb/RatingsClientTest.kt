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
    private val pages = CopyOnWriteArrayList<String>()
    private var known: (Long, String?) -> Pair<Int, String> = { _, _ -> 404 to "" }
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
            if (url.encodedPath == "/api/ratings/all") {
                pages += "${url.queryParameter("since")}/${url.queryParameter("after")}"
                val (code, body) = known(url.queryParameter("since")!!.toLong(), url.queryParameter("after"))
                return@addInterceptor Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("x").body(body.toResponseBody("application/json".toMediaType())).build()
            }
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

    @Test fun limiteDuJour_lesTitresJamaisLusPassentAvantLesIncomplets() = runBlocking {
        db.movieDao().upsertAll(listOf(movie("a", "Un", 9.0), movie("b", "Deux", 8.0), movie("c", "Trois", 1.0)))
        db.ratingDao().save(listOf("Un", "Deux").map { TitleRatingEntity("MOVIE", it, 2020, 6.0, null, null, null, 6.0, true, now - 1, now) })
        reply = { 200 to """{"ratings":{"trakt":8.0},"partial":true,"quota":true,"retryAfter":3600}""" }
        assertEquals(3, ranking(client()).run(7, 0, 0))
        assertEquals(listOf("Un", "Trois", "Deux"), asked.toList())
    }

    private fun page(vararg docs: String, next: String? = null, at: Long = now) = 200 to """{"now":$at,"src":"to","next":${next?.let { "\"$it\"" }},"r":{${docs.joinToString(",")}}}"""
    private fun doc(key: String, trakt: Double, imdb: Double?) = """"$key":{"i":"tt1","t":{"at":$now,"v":$trakt}""" + (if (imdb == null) "}" else ""","o":{"at":$now,"v":{"imdb":$imdb}}}""")

    /** La panne signalée : la télé et le téléphone avaient lu des titres différents, donc classaient différemment. */
    @Test fun notesPartagees_deuxAppareilsAuxLecturesDifferentes_memeClassement() = runBlocking {
        db.movieDao().upsertAll(listOf(movie("a", "Un", 9.0), movie("b", "Deux", 5.0), movie("c", "Trois", 8.0)))
        db.genreDao().upsertMeta(listOf(meta("a", 1, 7.0, 900), meta("b", 2, 7.0, 900), meta("c", 3, 7.0, 900)))
        val server = page(doc("movie:1", 6.0, 6.0), doc("movie:2", 9.0, 9.0), doc("movie:3", 7.5, 7.5), doc("tv:2", 1.0, 1.0), doc("movie:99", 1.0, 1.0))
        val orders = listOf(
            // Télé : a seulement lu « Un », note Trakt seule. Téléphone : a seulement lu « Trois », vieille note.
            listOf(TitleRatingEntity("MOVIE", "Un", 2020, 9.9, null, null, null, 9.9, true, now, now)),
            listOf(TitleRatingEntity("MOVIE", "Trois", 2020, 9.8, 9.8, null, null, 9.8, false, now, now + 1)),
        ).map { local ->
            db.openHelper.writableDatabase.execSQL("DELETE FROM title_rating")
            ctx.getSharedPreferences("title_rating", Context.MODE_PRIVATE).edit().clear().commit()
            db.ratingDao().save(local)
            val r = ranking(client())
            r.apply(7, "MOVIE")
            val before = order()
            known = { _, _ -> server }
            assertTrue(r.share(7) > 0)
            r.apply(7, "MOVIE")
            before to order()
        }
        assertFalse(orders[0].first == orders[1].first)
        assertEquals(listOf("b", "c", "a"), orders[0].second)
        assertEquals(orders[0].second, orders[1].second)
        assertTrue(asked.isEmpty())   // aucun titre demandé un à un
    }

    @Test fun notesPartagees_plusieursPages_puisSeulementLesNouvelles() = runBlocking {
        db.movieDao().upsertAll(listOf(movie("a", "Un", 9.0), movie("b", "Deux", 5.0)))
        db.genreDao().upsertMeta(listOf(meta("a", 1, 7.0, 900), meta("b", 2, 7.0, 900)))
        val start = now
        known = { _, after -> if (after == null) page(doc("movie:1", 6.0, 6.0), next = "movie:1") else page(doc("movie:2", 8.0, null)) }
        val r = ranking(client())
        assertEquals(2, r.share(7))
        assertTrue(db.ratingDao().get("MOVIE", "Deux", 2020)!!.partial)      // OMDb pas encore lu : à compléter
        assertFalse(db.ratingDao().get("MOVIE", "Un", 2020)!!.partial)
        assertEquals(0, r.share(7)); assertEquals(2, pages.size)             // pas plus d'une fois par heure
        now += 3_600_001; known = { _, _ -> page(doc("movie:2", 8.0, 6.0)) }
        assertEquals(1, r.share(7))
        assertEquals(7.0, db.ratingDao().get("MOVIE", "Deux", 2020)!!.score!!, 0.001)
        now += 24 * 3_600_000L; assertEquals(0, r.share(7))                  // tout relu, rien de changé : aucune écriture
        assertEquals(listOf("0/null", "0/movie:1", "${start - 60_000}/null", "0/null"), pages.toList())
    }

    @Test fun notesPartagees_incompleteNeRemplacePasUneComplete() = runBlocking {
        db.movieDao().upsertAll(listOf(movie("a", "Un", 9.0)))
        db.genreDao().upsertMeta(listOf(meta("a", 1, 7.0, 900)))
        db.ratingDao().save(listOf(TitleRatingEntity("MOVIE", "Un", 2020, 6.0, 6.0, 60, null, 6.0, false, now, now)))
        known = { _, _ -> page(doc("movie:1", 9.0, null)) }
        assertEquals(0, ranking(client()).share(7))
        assertEquals(6.0, db.ratingDao().get("MOVIE", "Un", 2020)!!.score!!, 0.001)
    }

    @Test fun notesPartagees_ancienServeurOuReponseIllisible_rienDeCasse_essaiPlusTard() = runBlocking {
        db.movieDao().upsertAll(listOf(movie("a", "Un", 9.0)))
        val r = ranking(client())
        assertEquals(0, r.share(7)); assertEquals(0, r.share(7)); assertEquals(1, pages.size)
        now += 601_000; known = { _, _ -> 200 to "<html>" }
        assertEquals(0, r.share(7)); assertEquals(2, pages.size)
        assertEquals(1, r.run(7, pauseMs = 0, failPauseMs = 0))              // lecture titre par titre comme avant
    }
}
