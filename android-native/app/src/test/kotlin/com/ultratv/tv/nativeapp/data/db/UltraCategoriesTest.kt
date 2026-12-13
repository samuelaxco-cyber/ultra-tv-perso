package com.ultratv.tv.nativeapp.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.data.repo.CatalogLists
import com.ultratv.tv.nativeapp.data.repo.GenreDetector
import com.ultratv.tv.nativeapp.data.repo.TitleMetaEnricher
import com.ultratv.tv.nativeapp.data.tmdb.TmdbApi
import com.ultratv.tv.nativeapp.data.tmdb.TmdbDetails
import com.ultratv.tv.nativeapp.data.tmdb.TmdbKind
import com.ultratv.tv.nativeapp.data.tmdb.TmdbParser
import com.ultratv.tv.nativeapp.data.tmdb.TmdbQuery
import com.ultratv.tv.nativeapp.data.tmdb.TmdbSearchMeta
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

/** Catégories Ultra TV : lecture d'un résultat de recherche TMDB, enrichissement par lots, listes (Nouveautés, Populaires, Les mieux notés, décennies). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UltraCategoriesTest {
    private lateinit var db: UltraDb
    private lateinit var detector: GenreDetector
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, UltraDb::class.java).allowMainThreadQueries().build()
        detector = GenreDetector(db.genreDao())
        ctx.getSharedPreferences("title_meta", Context.MODE_PRIVATE).edit().clear().commit()
    }
    @After fun tearDown() { db.close() }

    private fun movie(rid: String, name: String, year: Int?, added: Long) =
        MovieEntity(providerId = 1, remoteId = rid, name = name, poster = null, categoryId = "c", streamUrl = "http://serveur-fictif.invalid/$rid", container = "mp4", year = year, rating = null, plot = null, lang = "", addedKey = added)

    private fun repo(api: TmdbApi): com.ultratv.tv.nativeapp.data.tmdb.TmdbRepository {
        runBlocking { db.profileDao().insert(com.ultratv.tv.nativeapp.data.profile.ProfileEntity(name = "Principal", color = 1, initial = "P")) }
        val profiles = com.ultratv.tv.nativeapp.data.profile.ProfileRepository(db.profileDao(), com.ultratv.tv.nativeapp.data.profile.InMemoryProfileStateStore(), kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default))
        return com.ultratv.tv.nativeapp.data.tmdb.TmdbRepository(api, db.tmdbDao(), com.ultratv.tv.nativeapp.data.prefs.UserPreferencesStore(ctx, profiles), com.ultratv.tv.nativeapp.data.tmdb.TmdbExternalIdsStore(ctx))
    }

    private suspend fun codesOf(rid: String) = db.genreDao().genresOf(1, "MOVIE", listOf(rid)).map { it.genre }.toSet()

    @Test fun recherche_leResultatDeLaBonneAnnee_etSesChamps() {
        val json = """{"results":[
            {"id":11,"genre_ids":[18],"release_date":"1998-03-01","vote_average":6.1,"vote_count":40,"popularity":2.5},
            {"id":22,"genre_ids":[28,878],"release_date":"2024-06-14","vote_average":7.8,"vote_count":2100,"popularity":88.4}]}"""
        val m = TmdbParser.searchBestMeta(json, 2024)!!
        assertEquals(TmdbSearchMeta(22, listOf(28, 878), "2024-06-14", 7.8, 2100, 88.4), m)
        assertEquals(11, TmdbParser.searchBestMeta(json, null)!!.tmdbId)
        assertNull(TmdbParser.searchBestMeta("""{"results":[]}""", 2024))
        // Série : première diffusion.
        assertEquals("2019-01-04", TmdbParser.searchBestMeta("""{"results":[{"id":5,"first_air_date":"2019-01-04"}]}""", null)!!.releaseDate)
    }

    @Test fun nouveautes_fenetreDe12Mois_etAnneeDuFournisseurSansDate() {
        val now = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 13) }.timeInMillis
        val w = CatalogLists.newWindow(now)
        assertEquals("2025-12-13", w.from); assertEquals("2027-01-12", w.to); assertEquals(2026, w.minYear)
        assertEquals(2026, CatalogLists.newWindow(Calendar.getInstance().apply { set(2027, Calendar.MARCH, 2) }.timeInMillis).minYear)
        assertEquals(2027, CatalogLists.newWindow(Calendar.getInstance().apply { set(2027, Calendar.SEPTEMBER, 2) }.timeInMillis).minYear)
    }

    @Test fun ordre_listesThemesPaysGenresDecenniesAutres_etPetitsPaysRetires() {
        val e = listOf("D_1990" to 9, "DRAMA" to 5, "OTHER" to 50, "L_TOP" to 3, "ACTION" to 8, "L_NEW" to 1, "D_2020" to 4,
            "C_US" to 400, "C_KR" to 12, "C_IS" to 2, "T_CHRISTMAS" to 20, "T_ZOMBIE" to 1)
        assertEquals(listOf("L_NEW", "L_TOP", "T_CHRISTMAS", "C_US", "C_KR", "ACTION", "DRAMA", "D_2020", "D_1990", "OTHER"), CatalogLists.sorted(e, { it.first }, { it.second }).map { it.first })
    }

    @Test fun themes_motsEntiers_etOrigine() {
        val t = com.ultratv.tv.nativeapp.data.repo.UltraThemes
        assertEquals(listOf("T_CHRISTMAS", "T_SUPERHERO"), t.themesOf("christmas eve|superhero|public transport"))
        assertEquals(emptyList<String>(), t.themesOf("transport|catastrophe|spacecraft designer"))
        assertEquals(listOf("T_SPACE"), t.themesOf("outer space"))
        assertEquals("C_QC", t.originOf("CA,US", "fr")); assertEquals("C_CA", t.originOf("CA", "en")); assertEquals("C_KR", t.originOf("KR", "ko"))
        assertNull(t.originOf(null, "fr"))
    }

    @Test fun ficheTmdb_motsClesEtPays() {
        val film = """{"id":603,"genres":[{"id":28,"name":"Action"}],"release_date":"1999-03-31","vote_average":8.2,"vote_count":26000,"popularity":90.1,
            "original_language":"en","origin_country":["US"],"production_countries":[{"iso_3166_1":"US"},{"iso_3166_1":"AU"}],
            "keywords":{"keywords":[{"id":1,"name":"Artificial Intelligence (A.I.)"},{"id":2,"name":"dystopia"}]}}"""
        val m = TmdbParser.metaDetails(film)!!
        assertEquals(listOf("US", "AU"), m.countries); assertEquals("en", m.origLang); assertEquals(listOf("artificial intelligence (a.i.)", "dystopia"), m.keywords)
        assertEquals(listOf("T_POST_APO", "T_AI_ROBOT"), com.ultratv.tv.nativeapp.data.repo.UltraThemes.themesOf(m.keywords.joinToString("|")))
        val serie = """{"id":5,"genres":[],"first_air_date":"2021-09-17","origin_country":["KR"],"original_language":"ko","keywords":{"results":[{"id":9,"name":"survival"}]}}"""
        val s = TmdbParser.metaDetails(serie)!!
        assertEquals("2021-09-17", s.releaseDate); assertEquals(listOf("KR"), s.countries); assertEquals(listOf("survival"), s.keywords)
    }

    private class FakeApi(val answers: Map<String, TmdbSearchMeta?>) : TmdbApi {
        val asked = mutableListOf<TmdbQuery>()
        override fun isEnabled() = true
        override suspend fun searchId(kind: TmdbKind, query: TmdbQuery, lang: String): Int? = null
        override suspend fun details(kind: TmdbKind, id: Int, lang: String): TmdbDetails? = null
        val details = mutableListOf<Int>()
        override suspend fun searchMeta(kind: TmdbKind, query: TmdbQuery, lang: String): TmdbSearchMeta? { asked += query; return answers["${query.title}|${query.year}"] }
        override suspend fun metaDetails(kind: TmdbKind, id: Int, lang: String): TmdbSearchMeta? { details += id; return fiches[id] }
        var fiches: Map<Int, TmdbSearchMeta> = emptyMap()
    }

    @Test fun enrichissement_puisListes_etGenresTmdb() = runBlocking {
        val today = Calendar.getInstance()
        val recent = String.format(java.util.Locale.ROOT, "%04d-%02d-01", today.get(Calendar.YEAR), today.get(Calendar.MONTH) + 1)
        db.movieDao().upsertAll(listOf(
            movie("1", "Orbite basse (2024)", 2024, added = 30),
            movie("2", "Le Vieux Phare", 1975, added = 20),
            movie("3", "Titre Inconnu", 2011, added = 10),
        ))
        val api = FakeApi(mapOf(
            "Orbite basse|2024" to TmdbSearchMeta(22, listOf(28, 878), recent, 7.9, 2500, 120.0),
            "Le Vieux Phare|null" to TmdbSearchMeta(33, listOf(18), "1974-05-02", 8.1, 1500, 3.0),
        ))
        // Fiche complète du film 1 : mots-clés (super-héros, Noël) et pays (Québec : Canada + français).
        api.fiches = mapOf(22 to TmdbSearchMeta(22, listOf(28, 878), recent, 7.9, 2500, null, "fr", listOf("CA", "FR"), listOf("superhero", "christmas party", "transport")))
        val tmdb = repo(api)
        val enricher = TitleMetaEnricher(ctx, api, db.genreDao(), tmdb, detector)
        assertEquals(3, enricher.run(1, "MOVIE", pauseMs = 0, reclassify = false))
        // Le plus récemment ajouté d'abord ; une année absente chez TMDB est retentée sans année.
        assertEquals("Orbite basse", api.asked.first().title)
        assertTrue(api.asked.contains(TmdbQuery("Le Vieux Phare", null)))
        assertEquals(3, db.genreDao().metaDone(1, "MOVIE"))
        assertEquals(0, enricher.run(1, "MOVIE", pauseMs = 0, reclassify = false))   // rien à refaire (l'inconnu est mémorisé)

        detector.runScan(1, "MOVIE", pauseMs = 0)
        assertEquals(setOf("ACTION", "SCIFI", CatalogLists.NEW, CatalogLists.POPULAR, CatalogLists.TOP, "D_2020", "T_SUPERHERO", "T_CHRISTMAS", "C_QC"), codesOf("1"))
        assertEquals(listOf(22, 33), api.details.sorted())
        // Date TMDB (1974) plutôt que l'année du fournisseur ; 1 500 votes à 8,1 : mieux notés.
        assertEquals(setOf("DRAMA", CatalogLists.POPULAR, CatalogLists.TOP, "D_OLD"), codesOf("2"))
        // Introuvable chez TMDB : décennie d'après le fournisseur (genresOf omet « Autres »).
        assertEquals(setOf("D_2010"), codesOf("3"))
        val counts = db.genreDao().observeCounts(1, "MOVIE").first().associate { it.categoryId to it.n }
        assertEquals(1, counts[CatalogLists.NEW]); assertEquals(2, counts[CatalogLists.TOP])
    }

    @Test fun plafondDuJour_arreteLaLecture() = runBlocking {
        db.movieDao().upsertAll((1..3).map { movie("$it", "Film $it", 2020, added = it.toLong()) })
        ctx.getSharedPreferences("title_meta", Context.MODE_PRIVATE).edit().putString("day", "2026-12-13").putInt("n", TitleMetaEnricher.DAILY_CAP - 1).commit()
        val api = FakeApi(emptyMap())
        val tmdb = repo(api)
        assertEquals(1, TitleMetaEnricher(ctx, api, db.genreDao(), tmdb, detector).run(1, "MOVIE", pauseMs = 0, today = "2026-12-13", reclassify = false))
    }

    @Test fun combinaison_familleET_memeFamilleOU() = runBlocking {
        db.movieDao().upsertAll(listOf(movie("1", "A", 2020, 1), movie("2", "B", 2021, 2), movie("3", "C", 2019, 3), movie("4", "D", 2018, 4)))
        val g = db.genreDao()
        fun row(r: String, c: String) = TitleGenreEntity(1, "MOVIE", r, c, 0)
        g.insertAll(listOf(row("1", "C_CA"), row("1", "ACTION"), row("2", "C_CA"), row("2", "COMEDY"), row("3", "C_FR"), row("3", "ACTION"), row("4", "C_US"), row("4", "ACTION")))
        suspend fun ids(vararg codes: String): List<String> {
            val c = CatalogLists.combo(codes.toList())
            val src = db.movieDao().pagedGenreByTitle(1, c.g1, c.n1, c.g2, c.n2, c.g3, c.n3, c.g4, c.n4, c.g5, c.n5, 0, emptyList(), 0, 0, 0)
            return (src.load(androidx.paging.PagingSource.LoadParams.Refresh(null, 50, false)) as androidx.paging.PagingSource.LoadResult.Page).data.map { it.remoteId }.sorted()
        }
        assertEquals(listOf("1"), ids("C_CA", "ACTION"))
        assertEquals(listOf("1", "3"), ids("C_CA", "C_FR", "ACTION"))
        assertEquals(listOf("1", "3", "4"), ids("ACTION"))
        val cc = CatalogLists.combo(listOf("C_CA", "ACTION"))
        assertEquals(1, g.observeComboCountMovies(1, cc.g1, cc.n1, cc.g2, cc.n2, cc.g3, cc.n3, cc.g4, cc.n4, cc.g5, cc.n5).first())
    }
}
