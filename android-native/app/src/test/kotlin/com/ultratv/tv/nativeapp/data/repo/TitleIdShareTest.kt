package com.ultratv.tv.nativeapp.data.repo

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.data.config.DeviceTokenStore
import com.ultratv.tv.nativeapp.data.config.FakeCipher
import com.ultratv.tv.nativeapp.data.db.MovieEntity
import com.ultratv.tv.nativeapp.data.db.TitleMetaEntity
import com.ultratv.tv.nativeapp.data.db.UltraDb
import com.ultratv.tv.nativeapp.data.prefs.UserPreferencesStore
import com.ultratv.tv.nativeapp.data.profile.InMemoryProfileStateStore
import com.ultratv.tv.nativeapp.data.profile.ProfileEntity
import com.ultratv.tv.nativeapp.data.profile.ProfileRepository
import com.ultratv.tv.nativeapp.data.tmdb.RatingsClient
import com.ultratv.tv.nativeapp.data.tmdb.TmdbApi
import com.ultratv.tv.nativeapp.data.tmdb.TmdbDetails
import com.ultratv.tv.nativeapp.data.tmdb.TmdbExternalIdsStore
import com.ultratv.tv.nativeapp.data.tmdb.TmdbKind
import com.ultratv.tv.nativeapp.data.tmdb.TmdbQuery
import com.ultratv.tv.nativeapp.data.tmdb.TmdbRepository
import com.ultratv.tv.nativeapp.data.tmdb.TmdbSearchMeta
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

/** Échange « titre → identifiant TMDB » entre appareils. Serveur simulé, mêmes règles que le Worker. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class TitleIdShareTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val job = Job()
    private var now = 1_800_000_000_000L
    private val tokens = DeviceTokenStore(ctx.getSharedPreferences("tok", Context.MODE_PRIVATE), FakeCipher())
    private lateinit var prefs: UserPreferencesStore
    private val dbs = ArrayList<UltraDb>()

    /** Table du serveur : l'identifiant de ligne est le rang + 1 ; le premier identifiant déposé gagne. */
    private val server = ArrayList<List<Any>>()
    private var pageSize = 2
    private val calls = ArrayList<String>()
    private val posted = ArrayList<Int>()
    /** Code forcé pour une requête (« GET/0 », « POST ») ; -1 = hors ligne. */
    private var broken: (String) -> Int? = { null }
    private var ratings = ""

    private fun newDb() = Room.inMemoryDatabaseBuilder(ctx, UltraDb::class.java).allowMainThreadQueries().build().also { dbs += it }

    @Before fun setUp() {
        val db = newDb()
        runBlocking { db.profileDao().insert(ProfileEntity(name = "Principal", color = 1, initial = "P")) }
        prefs = UserPreferencesStore(ctx, ProfileRepository(db.profileDao(), InMemoryProfileStateStore(), CoroutineScope(job + Dispatchers.Default)))
        runBlocking { prefs.setWorkerBase("https://worker.test") }
        tokens.save("jeton", "appareil")
        ctx.getSharedPreferences("title_meta", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("title_rating", Context.MODE_PRIVATE).edit().clear().commit()
    }
    @After fun close() { job.cancel(); dbs.forEach { it.close() } }

    private val network = Interceptor { chain ->
        val req = chain.request()
        fun answer(code: Int, body: String) = Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("x")
            .body(body.toResponseBody("application/json".toMediaType())).build()
        if (req.url.encodedPath == "/api/ratings/all") return@Interceptor answer(200, """{"now":$now,"src":"to","next":null,"r":{${if (req.url.queryParameter("since") == "0") ratings else ""}}}""")
        assertEquals("/api/titles", req.url.encodedPath)
        val what = if (req.method == "POST") "POST" else "GET/${req.url.queryParameter("after")}"
        calls += what
        broken(what)?.let { if (it < 0) throw IOException("hors ligne") else return@Interceptor answer(it, "{}") }
        if (req.method == "POST") {
            val o = JSONObject(Buffer().also { req.body!!.writeTo(it) }.readUtf8())
            val t = o.getJSONArray("t")
            assertTrue(t.length() in 1..500)
            posted += t.length()
            val have = server.mapTo(HashSet()) { "${it[0]}|${it[1]}|${it[2]}" }
            for (i in 0 until t.length()) {
                val e = t.getJSONArray(i)
                if (have.add("${o.getString("kind")}|${e.getString(0)}|${e.getInt(1)}")) {
                    server += listOf<Any>(o.getString("kind"), e.getString(0), e.getInt(1), e.getInt(2))
                }
            }
            answer(200, """{"ok":true}""")
        } else {
            val after = req.url.queryParameter("after")!!.toInt()
            val rows = server.drop(after).take(pageSize)
            val last = after + rows.size
            answer(200, JSONObject().put("next", if (rows.size == pageSize) last else JSONObject.NULL).put("last", last)
                .put("t", JSONArray(rows.map { JSONArray(it) })).toString())
        }
    }

    private inner class Device(name: String) {
        val db = newDb()
        val store = ctx.getSharedPreferences("ids_$name", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
        private val http = OkHttpClient.Builder().addInterceptor(network).build()
        val share = TitleIdShare(http, tokens, prefs, db.titleIdDao(), store, {
            db.openHelper.readableDatabase.query("SELECT 1 FROM title_id LIMIT 1").use { it.moveToFirst() }
        }) { now }
        val ranking = RatingRanking(ctx, RatingsClient(http, tokens, prefs, db.ratingDao()) { now }, db.ratingDao(), share, { 1L }) { now }

        /** Catalogue commun ; [known] = les titres que CET appareil a reconnus lui-même. */
        fun catalog(vararg titles: String, known: Map<String, Int> = emptyMap()) = runBlocking {
            db.movieDao().upsertAll(titles.map { movie(it) })
            db.genreDao().upsertMeta(known.map { (title, tmdb) -> meta(title, tmdb) })
        }
        fun ids() = runBlocking { db.movieDao().observeTopRated(7, 20_000).first().associate { it.title to db.genreDao().metaRow(7, "MOVIE", it.remoteId)?.tmdbId } }
        fun order() = runBlocking { db.movieDao().observeTopRated(7, 20).first().map { it.title } }
        fun sync() = runBlocking { share.run(7) }
    }

    private fun movie(title: String, year: Int? = 2020) =
        MovieEntity(providerId = 7, remoteId = title, name = title, poster = "p", categoryId = "c", streamUrl = "u", container = "mp4", year = year, rating = 5.0, plot = null, backdrop = null, title = title)
    private fun meta(rid: String, tmdbId: Int) =
        TitleMetaEntity(providerId = 7, kind = "MOVIE", remoteId = rid, tmdbId = tmdbId, genreIds = null, releaseDate = null, vote = null, votes = null, popularity = null, fetchedAt = 1)
    private fun doc(tmdb: Int, note: Double) = """"movie:$tmdb":{"i":"tt1","t":{"at":$now,"v":$note},"o":{"at":$now,"v":{"imdb":$note}}}"""

    @Test fun deuxAppareils_memesIdentifiants_memeClassement_leServeurGagne() = runBlocking {
        ratings = listOf(doc(1, 6.0), doc(2, 9.0), doc(3, 7.5)).joinToString(",")
        val tv = Device("tv"); val phone = Device("phone")
        tv.catalog("Un", "Deux", "Trois", known = mapOf("Un" to 1, "Trois" to 3))
        phone.catalog("Un", "Deux", "Trois", known = mapOf("Deux" to 2, "Trois" to 99))   // conflit sur « Trois »
        tv.ranking.syncShared(7)
        phone.ranking.syncShared(7)
        assertEquals(mapOf("Un" to 1, "Deux" to 2, "Trois" to 3), phone.ids())
        now += TitleIdShare.EVERY_MS + 1
        tv.ranking.syncShared(7)
        assertEquals(phone.ids(), tv.ids())
        for (d in listOf(tv, phone)) {
            ctx.getSharedPreferences("title_rating", Context.MODE_PRIVATE).edit().clear().commit()   // chaque appareil a ses préférences
            d.ranking.apply(7, "MOVIE")
        }
        assertEquals(listOf("Deux", "Trois", "Un"), tv.order())
        assertEquals(tv.order(), phone.order())
    }

    @Test fun identifiantsNeufs_toutesLesNotesConnuesSontRelues() = runBlocking {
        ratings = doc(1, 9.0)
        val tv = Device("tv")
        tv.catalog("Un")
        assertEquals(0, tv.ranking.syncShared(7))        // notes reçues, mais aucun titre reconnu
        server += listOf<Any>("movie", "Un", 2020, 1)
        now += TitleIdShare.EVERY_MS + 1                 // sans relecture complète (since=0), seules les notes neuves arriveraient : aucune
        assertEquals(1, tv.ranking.syncShared(7))
    }

    @Test fun pagination_reprise_puisSeulementLesNouveaux() {
        repeat(5) { server += listOf<Any>("movie", "Film $it", 2020, it + 1) }
        val tv = Device("tv")
        tv.catalog(*Array(5) { "Film $it" })
        broken = { if (it == "GET/2") 503 else null }
        assertEquals(2, tv.sync())                       // la première page est gardée et reportée
        assertEquals(0, tv.sync())                       // pas avant dix minutes
        assertEquals(listOf("GET/0", "GET/2"), calls)
        broken = { null }; calls.clear(); now += TitleIdShare.RETRY_MS + 1
        assertEquals(3, tv.sync())
        assertEquals(listOf("GET/2", "GET/4"), calls)
        calls.clear(); assertEquals(0, tv.sync()); assertTrue(calls.isEmpty())   // au plus une fois par heure
        now += TitleIdShare.EVERY_MS + 1; tv.sync()
        assertEquals(listOf("GET/5"), calls)
    }

    @Test fun baseRecreee_ouAutreJeton_toutEstRecu_etReponseIllisibleGardeLeCurseur() = runBlocking {
        repeat(3) { server += listOf<Any>("movie", "Film $it", 2020, it + 1) }
        val tv = Device("tv")
        tv.sync()
        tv.db.openHelper.writableDatabase.execSQL("DELETE FROM title_id")
        calls.clear(); now += TitleIdShare.EVERY_MS + 1; tv.sync()
        assertEquals(listOf("GET/0", "GET/2"), calls)
        tokens.save("autre", "appareil")
        calls.clear(); tv.sync()                          // autre jeton : sans attendre l'heure
        assertEquals(listOf("GET/0", "GET/2"), calls)
        tv.store.edit().putLong("after", 50).commit()
        calls.clear(); now += TitleIdShare.EVERY_MS + 1
        broken = { if (it == "GET/50") 200 else null }
        tv.sync()                                         // réponse illisible : panne ordinaire, curseur gardé
        assertEquals(50L, tv.store.getLong("after", 0))
    }

    @Test fun plafondQuotidien_parPaquetsDe500() {
        val tv = Device("tv")
        val titles = Array(10_600) { "Film $it" }
        tv.catalog(*titles, known = titles.withIndex().associate { (i, t) -> t to i + 1 })
        pageSize = 2000
        tv.sync()
        assertEquals(TitleIdShare.DAILY_CAP, posted.sum()); assertTrue(posted.all { it == 500 })
        now += TitleIdShare.EVERY_MS + 1; tv.sync()
        assertEquals(TitleIdShare.DAILY_CAP, posted.sum())
        now += 25 * 3600_000L; tv.sync()
        assertEquals(10_600, posted.sum())
        assertEquals(10_600, server.size)
    }

    @Test fun titresHorsContrat_ignoresSansBoucler() {
        val tv = Device("tv")
        tv.catalog("Bon", "Mau\u0007vais", known = mapOf("Bon" to 1, "Mau\u0007vais" to 2))
        runBlocking {
            tv.db.movieDao().upsertAll(listOf(movie("Antique", 1800)))
            tv.db.genreDao().upsertMeta(listOf(meta("Antique", 3)))
        }
        tv.sync()
        assertEquals(listOf("Bon"), server.map { it[1] })
        assertTrue(runBlocking { tv.db.titleIdDao().localMovies(7, 500) }.isEmpty())
    }

    @Test fun ancienServeur404_rienEnvoye() {
        val tv = Device("tv")
        tv.catalog("Un", known = mapOf("Un" to 1))
        broken = { 404 }
        assertEquals(0, tv.sync()); assertEquals(0, tv.sync())
        assertEquals(listOf("GET/0"), calls)
    }

    @Test fun envoiEnPanne_rienMarqueCommeEnvoye() {
        val tv = Device("tv")
        tv.catalog("Un", known = mapOf("Un" to 1))
        broken = { if (it == "POST") -1 else null }
        tv.sync()
        assertEquals(1, runBlocking { tv.db.titleIdDao().localMovies(7, 500) }.size)
        broken = { null }; now += TitleIdShare.RETRY_MS + 1; tv.sync()
        assertEquals(listOf("Un"), server.map { it[1] })
        assertTrue(runBlocking { tv.db.titleIdDao().localMovies(7, 500) }.isEmpty())
    }

    // ── Fiche « identifiant seul » (metaVer 0) reçue d'un autre appareil ───────────────────────────────────────────────

    private fun completer(db: UltraDb, answer: () -> TmdbSearchMeta?) = runBlocking {
        val api = object : TmdbApi {
            override fun isEnabled() = true
            override suspend fun searchId(kind: TmdbKind, query: TmdbQuery, lang: String): Int? = null
            override suspend fun details(kind: TmdbKind, id: Int, lang: String): TmdbDetails? = null
            override suspend fun metaDetails(kind: TmdbKind, id: Int, lang: String): TmdbSearchMeta? = answer()
        }
        val tmdb = TmdbRepository(api, db.tmdbDao(), prefs, TmdbExternalIdsStore(ctx))
        TitleMetaEnricher(ctx, api, db.genreDao(), tmdb, GenreDetector(db.genreDao())).run(7, "MOVIE", pauseMs = 0, reclassify = false)
    }
    private fun identifiedOnly(): UltraDb = newDb().also { db ->
        runBlocking {
            db.movieDao().upsertAll(listOf(movie("Un")))
            db.genreDao().upsertMeta(listOf(meta("Un", 1).copy(metaVer = 0)))
        }
    }

    @Test fun ficheIdentifiantSeul_coupureReseau_resteACompleter() = runBlocking {
        val db = identifiedOnly()
        assertEquals(0, completer(db) { throw IOException("hors ligne") })
        assertEquals(0, db.genreDao().metaRow(7, "MOVIE", "Un")!!.metaVer)
    }

    /** Une fiche toujours en panne ne bloque pas les suivantes, et le passage se termine. */
    @Test fun ficheIdentifiantSeul_enPanne_lesSuivantesPassent() = runBlocking {
        val db = identifiedOnly()
        db.movieDao().upsertAll(listOf(movie("Deux")))
        db.genreDao().upsertMeta(listOf(meta("Deux", 2).copy(metaVer = 0)))
        var calls = 0
        assertEquals(1, completer(db) { if (++calls == 1 || calls > 2) throw IOException("502") else null })
        assertEquals(1, listOf("Un", "Deux").count { db.genreDao().metaRow(7, "MOVIE", it)!!.metaVer == 2 })
    }

    @Test fun ficheIdentifiantSeul_introuvableChezTmdb_close() = runBlocking {
        val db = identifiedOnly()
        assertEquals(1, completer(db) { null })
        assertEquals(2, db.genreDao().metaRow(7, "MOVIE", "Un")!!.metaVer)
    }
}
