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

    @Test fun ordre_listesThemesPaysGenresDecenniesAutres_etPaysRetires() {
        val e = listOf("D_1990" to 9, "DRAMA" to 5, "OTHER" to 50, "L_TOP" to 3, "ACTION" to 8, "L_NEW" to 1, "D_2020" to 4,
            "C_US" to 400, "C_KR" to 12, "C_IS" to 2, "T_CHRISTMAS" to 20, "T_ZOMBIE" to 1)
        assertEquals(listOf("L_NEW", "L_TOP", "T_CHRISTMAS", "ACTION", "DRAMA", "D_2020", "D_1990", "OTHER"), CatalogLists.sorted(e, { it.first }, { it.second }).map { it.first })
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
        assertEquals(setOf("ACTION", "SCIFI", CatalogLists.NEW, CatalogLists.POPULAR, CatalogLists.TOP, "D_2020", "Y_${today.get(Calendar.YEAR)}", "T_SUPERHERO", "T_CHRISTMAS", "C_QC"), codesOf("1"))
        assertEquals(listOf(22, 33), api.details.sorted())
        // Date TMDB (1974) plutôt que l'année du fournisseur ; 1 500 votes à 8,1 : mieux notés.
        assertEquals(setOf("DRAMA", CatalogLists.POPULAR, CatalogLists.TOP, "D_OLD"), codesOf("2"))
        // Introuvable chez TMDB : décennie d'après le fournisseur (genresOf omet « Autres »).
        assertEquals(setOf("D_2010"), codesOf("3"))
        val counts = db.genreDao().observeCounts(1, "MOVIE").first().associate { it.categoryId to it.n }
        assertEquals(1, counts[CatalogLists.NEW]); assertEquals(2, counts[CatalogLists.TOP])
    }

    @Test fun enrichissement_reclasseParDateDeSortie() = runBlocking {
        db.movieDao().upsertAll(listOf(movie("1", "Janvier", 2025, added = 30), movie("2", "Novembre", 2025, added = 20)))
        val api = FakeApi(mapOf("Janvier|2025" to TmdbSearchMeta(1, listOf(18), "2025-01-10", 7.0, 10, 1.0),
            "Novembre|2025" to TmdbSearchMeta(2, listOf(18), "2025-11-20", 7.0, 10, 1.0)))
        suspend fun order() = (db.movieDao().pagedFilteredByYear(1, 0, listOf(""), 0, 0, 0)
            .load(androidx.paging.PagingSource.LoadParams.Refresh(null, 50, false)) as androidx.paging.PagingSource.LoadResult.Page).data.map { it.remoteId }
        assertEquals(listOf("1", "2"), order())   // année seule : date d'ajout
        TitleMetaEnricher(ctx, api, db.genreDao(), repo(api), detector).run(1, "MOVIE", pauseMs = 0, reclassify = false)
        assertEquals(listOf("2", "1"), order())
        assertEquals(20251120, db.movieDao().byRemoteId(1, "2")!!.sortDate)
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
            val src = db.movieDao().pagedGenreByTitle(1, c.codes, c.nf, 0, emptyList(), 0, 0, 0)
            return (src.load(androidx.paging.PagingSource.LoadParams.Refresh(null, 50, false)) as androidx.paging.PagingSource.LoadResult.Page).data.map { it.remoteId }.sorted()
        }
        assertEquals(listOf("1"), ids("C_CA", "ACTION"))
        assertEquals(listOf("1", "3"), ids("C_CA", "C_FR", "ACTION"))
        assertEquals(listOf("1", "3", "4"), ids("ACTION"))
        val cc = CatalogLists.combo(listOf("C_CA", "ACTION"))
        assertEquals(1, g.observeComboCountMovies(1, cc.codes, cc.nf).first())
    }

    // ── Fiche complète (1.5.48) : sagas, équipe, âge, plateformes, IMDb ; listes Wikidata ─────────────────────────────

    @Test fun ficheComplete_sagaEquipeAgePlateformesImdb() {
        val json = """{"id":603,"imdb_id":"tt0133093","genres":[{"id":28}],"release_date":"1999-03-31","vote_average":8.2,"vote_count":26000,
            "belongs_to_collection":{"id":2344,"name":"Matrix - Saga"},
            "credits":{"cast":[{"id":6384,"name":"Keanu Reeves"},{"id":2975,"name":"Laurence Fishburne"},{"id":530,"name":"Carrie-Anne Moss"},{"id":1331,"name":"Hugo Weaving"}],
                       "crew":[{"id":9340,"name":"Lana Wachowski","job":"Director"},{"id":9339,"name":"Lilly Wachowski","job":"Director"}]},
            "release_dates":{"results":[{"iso_3166_1":"US","release_dates":[{"certification":"R"}]},{"iso_3166_1":"CA","release_dates":[{"certification":""},{"certification":"14A"}]}]},
            "watch/providers":{"results":{"CA":{"flatrate":[{"provider_id":8,"provider_name":"Netflix"}]}}}}"""
        val m = TmdbParser.metaDetails(json)!!
        assertEquals("tt0133093", m.imdbId)
        assertEquals(com.ultratv.tv.nativeapp.data.tmdb.TmdbNamed(2344, "Matrix - Saga"), m.collection)
        assertEquals("AG_13", m.age)   // le Canada d'abord (14A), pas les États-Unis (R)
        assertEquals(listOf("Netflix"), m.providers.map { it.name })
        assertEquals(listOf(9340, 9339), m.directors.map { it.id })
        assertEquals(listOf("Keanu Reeves", "Laurence Fishburne", "Carrie-Anne Moss"), m.cast.map { it.name })
        // Série : créateurs comme réalisateurs, âge par content_ratings, IMDb par external_ids.
        val tv = TmdbParser.metaDetails("""{"id":1399,"created_by":[{"id":9813,"name":"David Benioff"}],"external_ids":{"imdb_id":"tt0944947"},
            "content_ratings":{"results":[{"iso_3166_1":"US","rating":"TV-MA"}]}}""")!!
        assertEquals("tt0944947", tv.imdbId); assertEquals("AG_16", tv.age); assertEquals(listOf("David Benioff"), tv.directors.map { it.name })
        assertEquals("AG_ALL", TmdbParser.ageBucket("PG")); assertEquals("AG_13", TmdbParser.ageBucket("13+")); assertEquals(null, TmdbParser.ageBucket("NR"))
    }

    @Test fun facettesEtWikidata_deviennentDesCategories_etSeCombinent() = runBlocking {
        db.movieDao().upsertAll(listOf(movie("1", "La Matrice", 1999, 30), movie("2", "La Matrice rechargée", 2003, 20), movie("3", "Petit Film", 2010, 10)))
        val api = FakeApi(mapOf("La Matrice|1999" to TmdbSearchMeta(603, listOf(28), "1999-03-31", 8.2, 26000, 80.0),
            "La Matrice rechargée|2003" to TmdbSearchMeta(604, listOf(28), "2003-05-15", 7.0, 10000, 40.0),
            "Petit Film|2010" to TmdbSearchMeta(700, listOf(18), "2010-01-01", 6.0, 50, 1.0)))
        val keanu = com.ultratv.tv.nativeapp.data.tmdb.TmdbNamed(6384, "Keanu Reeves")
        val saga = com.ultratv.tv.nativeapp.data.tmdb.TmdbNamed(2344, "Matrix - Saga")
        api.fiches = mapOf(
            603 to TmdbSearchMeta(603, listOf(28), "1999-03-31", 8.2, 26000, 80.0, imdbId = "tt0133093", collection = saga, age = "AG_13",
                providers = listOf(com.ultratv.tv.nativeapp.data.tmdb.TmdbNamed(8, "Netflix")), cast = listOf(keanu)),
            604 to TmdbSearchMeta(604, listOf(28), "2003-05-15", 7.0, 10000, 40.0, imdbId = "tt0234215", collection = saga, age = "AG_16", cast = listOf(keanu)),
            700 to TmdbSearchMeta(700, listOf(18), "2010-01-01", 6.0, 50, 1.0, imdbId = "tt9999999", age = "AG_ALL"),
        )
        db.genreDao().replaceWd("PR_OSCAR", setOf("tt0133093"))
        db.genreDao().replaceWd("AD_BOOK", emptySet())   // liste vide (panne) : rien n'est écrit
        assertEquals(0, db.genreDao().wdCount("AD_BOOK"))
        TitleMetaEnricher(ctx, api, db.genreDao(), repo(api), detector).run(1, "MOVIE", pauseMs = 0, reclassify = false)
        detector.runScan(1, "MOVIE", pauseMs = 0)
        assertTrue(codesOf("1").containsAll(setOf("SG_2344", "AC_6384", "PF_8", "AG_13", "PR_OSCAR", "ACTION")))
        assertTrue(codesOf("2").containsAll(setOf("SG_2344", "AC_6384", "AG_16")) && "PR_OSCAR" !in codesOf("2"))
        assertEquals("Matrix - Saga", db.genreDao().allNames()["SG_2344"])

        suspend fun ids(vararg codes: String): List<String> {
            val c = CatalogLists.combo(codes.toList())
            val src = db.movieDao().pagedGenreByTitle(1, c.codes, c.nf, 0, emptyList(), 0, 0, 0)
            return (src.load(androidx.paging.PagingSource.LoadParams.Refresh(null, 50, false)) as androidx.paging.PagingSource.LoadResult.Page).data.map { it.remoteId }.sorted()
        }
        assertEquals(listOf("1", "2"), ids("SG_2344"))
        assertEquals(listOf("1"), ids("SG_2344", "PR_OSCAR"))          // saga ET oscarisé
        assertEquals(listOf("1", "2"), ids("AG_13", "AG_16"))           // 13+ OU 16+
        assertEquals(listOf("2"), ids("AG_16", "AC_6384"))              // 16+ ET Keanu Reeves
    }

    @Test fun ficheDeLa1547_relueUneFois_sansRecherche() = runBlocking {
        db.movieDao().upsertAll(listOf(movie("1", "La Matrice", 1999, 30)))
        db.genreDao().upsertMeta(listOf(TitleMetaEntity(1, "MOVIE", "1", 603, "28", "1999-03-31", 8.2, 26000, 80.0, 1L)))
        assertEquals(0, db.genreDao().metaDone(1, "MOVIE"))
        val api = FakeApi(emptyMap())
        api.fiches = mapOf(603 to TmdbSearchMeta(603, listOf(28), "1999-03-31", 8.2, 26000, 80.0, imdbId = "tt0133093"))
        val e = TitleMetaEnricher(ctx, api, db.genreDao(), repo(api), detector)
        assertEquals(1, e.run(1, "MOVIE", pauseMs = 0, reclassify = false))
        assertTrue(api.asked.isEmpty())
        assertEquals(listOf(603), api.details)
        assertEquals("tt0133093", db.genreDao().metaRow(1, "MOVIE", "1")!!.imdbId)
        assertEquals(1, db.genreDao().metaDone(1, "MOVIE"))
        assertEquals(0, e.run(1, "MOVIE", pauseMs = 0, reclassify = false))
    }

    @Test fun wikidata_tsv_etSeuils() {
        assertEquals(setOf("tt0133093", "tt0944947"), com.ultratv.tv.nativeapp.data.repo.WikidataLists.parseTsv("?imdb\n\"tt0133093\"\n\"tt0944947\"\n\"nm123\"\n"))
        data class C(val c: String, val n: Int)
        val out = CatalogLists.sorted(listOf(C("SG_1", 1), C("SG_2", 2), C("RE_1", 2), C("RE_2", 3), C("PR_OSCAR", 1), C("ACTION", 9), C("L_NEW", 3)), { it.c }, { it.n }).map { it.c }
        assertEquals(listOf("L_NEW", "PR_OSCAR", "ACTION", "SG_2", "RE_2"), out)
        assertEquals(2, CatalogLists.combo(listOf("AG_13", "AG_16", "PF_8")).nf)
    }

    @Test fun anneesRecentes_troisDernieres_memeFamilleQueLesDecennies() = runBlocking {
        db.movieDao().upsertAll(listOf(movie("1", "Neuf", 2026, 30), movie("2", "Récent", 2024, 20), movie("3", "Vieux", 2019, 10)))
        val now = java.util.Calendar.getInstance().apply { set(2026, 11, 13) }.timeInMillis
        assertEquals(listOf(2026, 2025, 2024), CatalogLists.recentYears(now))
        detector.rebuildLists(1, "MOVIE", now)
        assertTrue("Y_2026" in codesOf("1") && "Y_2024" in codesOf("2"))
        assertTrue(codesOf("3").none { it.startsWith("Y_") })
        assertEquals(CatalogLists.familyIndex("D_2020"), CatalogLists.familyIndex("Y_2025"))
        assertEquals(1, CatalogLists.combo(listOf("Y_2026", "Y_2025")).nf)     // 2026 OU 2025
        data class C(val c: String, val n: Int)
        assertEquals(listOf("L_NEW", "Y_2026", "Y_2025", "ACTION", "D_2020"),
            CatalogLists.sorted(listOf(C("D_2020", 5), C("ACTION", 9), C("Y_2025", 4), C("Y_2026", 2), C("L_NEW", 3)), { it.c }, { it.n }).map { it.c })
    }

    @Test fun panneau_famillesDansLOrdre_teteSansTitre() {
        val chips = listOf(com.ultratv.tv.nativeapp.ui.catalog.CategoryChip("\u0000all", "Tous", 9),
            com.ultratv.tv.nativeapp.ui.catalog.CategoryChip("L_NEW", "", 3, true), com.ultratv.tv.nativeapp.ui.catalog.CategoryChip("Y_2026", "", 2, true),
            com.ultratv.tv.nativeapp.ui.catalog.CategoryChip("PR_OSCAR", "", 2, true), com.ultratv.tv.nativeapp.ui.catalog.CategoryChip("ACTION", "", 5, true),
            com.ultratv.tv.nativeapp.ui.catalog.CategoryChip("DRAMA", "", 4, true))
        val s = com.ultratv.tv.nativeapp.ui.catalog.categorySections(chips)
        assertEquals(listOf(null, "L_NEW", "PR_OSCAR", "ACTION"), s.map { it.first })
        assertEquals(listOf("L_NEW", "Y_2026"), s[1].second.map { it.remoteId })   // listes et années ensemble, dans l'ordre de l'écran
        assertEquals(listOf("ACTION", "DRAMA"), s.last().second.map { it.remoteId })
    }

    // ── Demande du 30 déc. : Dernières sorties, 2026, 2025, 2024, Populaires, puis moins de catégories inutiles ──────────
    @Test fun tete_dernieresSorties_annees_populaires() {
        val codes = listOf("DRAMA", "L_TOP", "L_POP", "Y_2024", "PR_OSCAR", "Y_2026", "L_NEW", "Y_2025")
        val expected = listOf("L_NEW", "Y_2026", "Y_2025", "Y_2024", "L_POP", "L_TOP")
        assertEquals(expected + listOf("PR_OSCAR", "DRAMA"), CatalogLists.sorted(codes, { it }, { 9 }))
        // Listes refaites en base : revenues à la fin, elles reprennent leur place sans bouger les autres.
        assertEquals(expected + listOf("DRAMA", "PR_OSCAR"), CatalogLists.headFirst(listOf("DRAMA", "PR_OSCAR", "L_POP", "L_TOP", "Y_2024", "Y_2025", "Y_2026", "L_NEW")) { it })
    }

    @Test fun rangees_sansDoublonsNiLonguesSuites() {
        val all = listOf("L_NEW", "Y_2026", "L_POP", "ACTION", "AG_13", "D_2020", "D_1990", "OTHER") + (1..20).map { "SG_$it" } + (1..20).map { "AC_$it" } + (1..20).map { "PF_$it" }
        val rows = CatalogLists.forRows(all) { it }
        assertEquals(listOf("L_NEW", "Y_2026", "L_POP", "ACTION", "D_1990"), rows.take(5))
        assertTrue(rows.none { it.startsWith("AG_") || it == "OTHER" || it == "D_2020" })
        assertEquals(listOf(6, 2, 5), listOf("SG_", "AC_", "PF_").map { p -> rows.count { it.startsWith(p) } })
        assertEquals(listOf("OTHER"), CatalogLists.forRows(listOf("OTHER")) { it })   // jamais un écran vide
    }

    @Test fun plateformes_memeServiceMemeCategorie() {
        val p = com.ultratv.tv.nativeapp.data.repo.PlatformNames
        assertEquals("Amazon Prime Video", p.clean("Amazon Prime Video with Ads"))
        assertEquals("Netflix", p.clean("Netflix Standard with Ads"))
        assertEquals("Paramount Plus", p.clean("Paramount Plus Basic with Ads"))
        assertEquals("BritBox", p.clean("BritBox Apple TV Channel "))
        assertEquals("YouTube Premium", p.clean("YouTube Premium"))
        assertEquals(
            mapOf("PF_2100" to "PF_119", "PF_582" to "PF_531", "PF_2303" to "PF_531"),
            p.aliases(mapOf("PF_119" to "Amazon Prime Video", "PF_2100" to "Amazon Prime Video with Ads", "PF_8" to "Netflix", "PF_230" to "Crave", "SG_1" to "Netflix",
                "PF_531" to "Paramount+", "PF_582" to "Paramount+ Amazon Channel", "PF_2303" to "Paramount Plus Premium")),
        )
    }

    @Test fun plateformes_fonduesEnBase_sansPerdreDeTitre() = runBlocking {
        db.movieDao().upsertAll(listOf(movie("1", "Un", 2010, 30), movie("2", "Deux", 2011, 20), movie("3", "Trois", 2012, 10)))
        fun f(id: String, c: String) = TitleFacetEntity(1, "MOVIE", id, c)
        db.genreDao().insertFacets(listOf(f("1", "PF_119"), f("1", "PF_2100"), f("2", "PF_2100"), f("3", "PF_8")))
        db.genreDao().upsertNames(listOf(CatNameEntity("PF_119", "Amazon Prime Video"), CatNameEntity("PF_2100", "Amazon Prime Video with Ads"), CatNameEntity("PF_8", "Netflix")))
        repeat(2) { detector.rebuildLists(1, "MOVIE") }
        assertEquals(listOf("PF_119"), codesOf("1").filter { it.startsWith("PF_") })
        assertEquals(listOf("PF_119"), codesOf("2").filter { it.startsWith("PF_") })
        assertEquals(listOf("PF_8"), codesOf("3").filter { it.startsWith("PF_") })
    }

    @Test fun dernieresSorties_parDateDeSortie_saufTriChoisi() {
        val d = com.ultratv.tv.nativeapp.ui.catalog.CatalogFilter.DEFAULT
        val S = com.ultratv.tv.nativeapp.ui.catalog.CatalogFilter.Sort.entries.associateBy { it.name }
        assertEquals(S["YEAR"], d.sortFor("L_NEW")); assertEquals(S["PROVIDER"], d.sortFor("ACTION")); assertEquals(S["PROVIDER"], d.sortFor(null))
        assertEquals(S["RATING"], d.copy(sort = S.getValue("RATING")).sortFor("L_NEW"))
    }
}
