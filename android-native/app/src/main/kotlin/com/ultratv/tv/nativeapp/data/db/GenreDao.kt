package com.ultratv.tv.nativeapp.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.ultratv.tv.nativeapp.data.repo.CatalogLists
import kotlinx.coroutines.flow.Flow

/**
 * Genre automatique d'un titre (jointure titre ↔ genre). Clé par (source, type, identifiant fournisseur) et non par `id` :
 * l'upsert de synchro est un REPLACE qui change l'`id` mais garde le `remoteId`, donc le calcul survit aux synchros.
 * [lvl] = masque des données disponibles au moment du calcul (1 genre de la liste, 2 genre de la fiche, 4 genre TMDB) :
 * quand une fiche ou un enrichissement TMDB apporte une donnée de plus, le titre est recalculé (et lui seul).
 */
@Entity(
    tableName = "title_genre",
    primaryKeys = ["providerId", "kind", "remoteId", "genre"],
    indices = [Index(value = ["providerId", "kind", "genre", "remoteId"])],
)
data class TitleGenreEntity(
    val providerId: Long,
    /** "MOVIE" ou "SERIES". */
    val kind: String,
    val remoteId: String,
    /** Code de [com.ultratv.tv.nativeapp.data.repo.Genre]. */
    val genre: String,
    @ColumnInfo(defaultValue = "0") val lvl: Int = 0,
)

/**
 * Fiche légère d'un titre, tirée d'UNE recherche TMDB (le résultat de recherche porte déjà genres, date de sortie, note,
 * nombre de votes et popularité) : sert aux catégories Ultra TV (genres, Nouveautés, Populaires, Les mieux notés,
 * décennies), indépendantes du fournisseur. [tmdbId] null = titre introuvable chez TMDB (pas redemandé).
 */
@Entity(tableName = "title_meta", primaryKeys = ["providerId", "kind", "remoteId"])
data class TitleMetaEntity(
    val providerId: Long,
    /** "MOVIE" ou "SERIES". */
    val kind: String,
    val remoteId: String,
    val tmdbId: Int?,
    val genreIds: String?,
    /** AAAA-MM-JJ (sortie en salle, ou première diffusion d'une série). */
    val releaseDate: String?,
    val vote: Double?,
    val votes: Int?,
    val popularity: Double?,
    val fetchedAt: Long,
    /** Langue originale TMDB (« fr », « ko »…). */
    val origLang: String? = null,
    /** Pays d'origine (codes ISO, le principal d'abord), séparés par des virgules. */
    val countries: String? = null,
    /** Mots-clés TMDB en minuscules, séparés par « | » (thèmes : Noël, super-héros…). */
    val keywords: String? = null,
    /** Identifiant IMDb (« tt0133093 ») : rapproche le titre des listes Wikidata (prix, adaptations). */
    val imdbId: String? = null,
    /**
     * 0 : identifiant TMDB seul, partagé par un autre appareil ([TitleIdDao]), aucune donnée ; 1 : fiche de la 1.5.47 (sans sagas,
     * équipe, âge ni plateformes) ; 2 : fiche complète. Les fiches 0 et 1 sont lues une fois par identifiant, sans recherche.
     */
    @ColumnInfo(defaultValue = "1") val metaVer: Int = 1,
)

/** Facette d'un titre tirée de sa fiche TMDB : saga (SG_), réalisateur (RE_), acteur (AC_), plateforme (PF_), âge (AG_). */
@Entity(tableName = "title_facet", primaryKeys = ["providerId", "kind", "remoteId", "code"])
data class TitleFacetEntity(val providerId: Long, val kind: String, val remoteId: String, val code: String)

/** Titre d'une liste Wikidata (prix gagnés, adaptations), repéré par son identifiant IMDb. Commune à toutes les sources. */
@Entity(tableName = "wd_title", primaryKeys = ["imdbId", "list"])
data class WdTitleEntity(val imdbId: String, val list: String)

/** Nom affiché d'une catégorie dynamique (« Matrix - Saga », « Christopher Nolan », « Netflix »), par code. */
@Entity(tableName = "cat_name")
data class CatNameEntity(@androidx.room.PrimaryKey val code: String, val name: String)

/** Titre à enrichir : nom brut et année du fournisseur (même requête que la fiche TMDB). */
/** Titre à lire chez TMDB ; [tmdbId] connu (fiche 1 à compléter) : la recherche est sautée. */
data class MetaPending(val remoteId: String, val name: String, val year: Int?, val tmdbId: Int? = null)

/** Données brutes d'un titre à classer. [mask] est calculé en SQL (même expression que le test de péremption). */
data class GenreSource(
    val id: Long,
    val remoteId: String,
    val genre: String?,
    val vodGenre: String?,
    val tmdbGenreIds: String?,
    val origLang: String?,
    val mask: Int,
    val keywords: String? = null,
    val countries: String? = null,
)

/** Genre automatique d'un titre (lecture pour « Parce que vous avez regardé »). */
data class TitleGenreRow(val remoteId: String, val genre: String)

@Dao
interface GenreDao {
    @Query("SELECT remoteId AS remoteId, genre AS genre FROM title_genre WHERE providerId = :pid AND kind = :kind AND remoteId IN (:remoteIds) AND genre != 'OTHER'")
    suspend fun genresOf(pid: Long, kind: String, remoteIds: List<String>): List<TitleGenreRow>

    // Titres à (re)classer : aucune ligne de genre au niveau de données actuel (nouveau titre, ou donnée apparue depuis).
    // Une fiche « identifiant seul » (metaVer 0, [TitleIdDao]) ne compte pas : le titre sera recalculé quand elle sera lue.
    // Pagination par clé (id > :afterId) : chaque lot repart de l'index, jamais d'OFFSET.
    @Query("""
        SELECT m.id AS id, m.remoteId AS remoteId, m.genre AS genre, v.genre AS vodGenre, COALESCE(NULLIF(TRIM(t.genreIds), ''), x.genreIds) AS tmdbGenreIds, COALESCE(t.originalLanguage, x.origLang) AS origLang, x.keywords AS keywords, x.countries AS countries,
          (CASE WHEN TRIM(COALESCE(m.genre, '')) != '' THEN 1 ELSE 0 END + CASE WHEN TRIM(COALESCE(v.genre, '')) != '' THEN 2 ELSE 0 END + CASE WHEN TRIM(COALESCE(t.genreIds, '')) != '' THEN 4 ELSE 0 END + CASE WHEN x.remoteId IS NOT NULL AND (x.metaVer > 0 OR x.tmdbId IS NULL) THEN 8 ELSE 0 END) AS mask
        FROM movie m
        LEFT JOIN vod_info v ON v.providerId = m.providerId AND v.remoteId = m.remoteId
        LEFT JOIN tmdb_info t ON t.kind = 'movie' AND t.providerId = m.providerId AND t.remoteId = m.remoteId
        LEFT JOIN title_meta x ON x.providerId = m.providerId AND x.kind = 'MOVIE' AND x.remoteId = m.remoteId
        WHERE m.providerId = :pid AND m.id > :afterId
        AND NOT EXISTS (SELECT 1 FROM title_genre g WHERE g.providerId = m.providerId AND g.kind = 'MOVIE' AND g.remoteId = m.remoteId
          AND g.lvl = (CASE WHEN TRIM(COALESCE(m.genre, '')) != '' THEN 1 ELSE 0 END + CASE WHEN TRIM(COALESCE(v.genre, '')) != '' THEN 2 ELSE 0 END + CASE WHEN TRIM(COALESCE(t.genreIds, '')) != '' THEN 4 ELSE 0 END + CASE WHEN x.remoteId IS NOT NULL AND (x.metaVer > 0 OR x.tmdbId IS NULL) THEN 8 ELSE 0 END))
        ORDER BY m.id LIMIT :limit
    """)
    suspend fun pendingMovies(pid: Long, afterId: Long, limit: Int): List<GenreSource>

    @Query("""
        SELECT s.id AS id, s.remoteId AS remoteId, s.genre AS genre, NULL AS vodGenre, COALESCE(NULLIF(TRIM(t.genreIds), ''), x.genreIds) AS tmdbGenreIds, COALESCE(t.originalLanguage, x.origLang) AS origLang, x.keywords AS keywords, x.countries AS countries,
          (CASE WHEN TRIM(COALESCE(s.genre, '')) != '' THEN 1 ELSE 0 END + CASE WHEN TRIM(COALESCE(t.genreIds, '')) != '' THEN 4 ELSE 0 END + CASE WHEN x.remoteId IS NOT NULL AND (x.metaVer > 0 OR x.tmdbId IS NULL) THEN 8 ELSE 0 END) AS mask
        FROM series s
        LEFT JOIN tmdb_info t ON t.kind = 'tv' AND t.providerId = s.providerId AND t.remoteId = s.remoteId
        LEFT JOIN title_meta x ON x.providerId = s.providerId AND x.kind = 'SERIES' AND x.remoteId = s.remoteId
        WHERE s.providerId = :pid AND s.id > :afterId
        AND NOT EXISTS (SELECT 1 FROM title_genre g WHERE g.providerId = s.providerId AND g.kind = 'SERIES' AND g.remoteId = s.remoteId
          AND g.lvl = (CASE WHEN TRIM(COALESCE(s.genre, '')) != '' THEN 1 ELSE 0 END + CASE WHEN TRIM(COALESCE(t.genreIds, '')) != '' THEN 4 ELSE 0 END + CASE WHEN x.remoteId IS NOT NULL AND (x.metaVer > 0 OR x.tmdbId IS NULL) THEN 8 ELSE 0 END))
        ORDER BY s.id LIMIT :limit
    """)
    suspend fun pendingSeries(pid: Long, afterId: Long, limit: Int): List<GenreSource>

    @Query("SELECT COUNT(*) FROM movie WHERE providerId = :pid")
    suspend fun movieCount(pid: Long): Int

    @Query("SELECT COUNT(*) FROM series WHERE providerId = :pid")
    suspend fun seriesCount(pid: Long): Int

    @Query("SELECT COUNT(DISTINCT remoteId) FROM title_genre WHERE providerId = :pid AND kind = :kind")
    suspend fun classifiedCount(pid: Long, kind: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rows: List<TitleGenreEntity>)

    @Query("DELETE FROM title_genre WHERE providerId = :pid AND kind = :kind AND remoteId IN (:remoteIds)")
    suspend fun deleteFor(pid: Long, kind: String, remoteIds: List<String>)

    /** Remplace les genres d'un lot de titres en UNE transaction (courte : le lecteur de l'écran n'attend jamais longtemps). */
    @Transaction
    suspend fun replaceBatch(pid: Long, kind: String, remoteIds: List<String>, rows: List<TitleGenreEntity>) {
        deleteFor(pid, kind, remoteIds)
        insertAll(rows)
    }

    /** Titres disparus du catalogue (synchro, catégorie désactivée) : leurs genres sont purgés. */
    @Query("DELETE FROM title_genre WHERE providerId = :pid AND kind = 'MOVIE' AND NOT EXISTS (SELECT 1 FROM movie m WHERE m.providerId = title_genre.providerId AND m.remoteId = title_genre.remoteId)")
    suspend fun purgeMovies(pid: Long)

    @Query("DELETE FROM title_genre WHERE providerId = :pid AND kind = 'SERIES' AND NOT EXISTS (SELECT 1 FROM series s WHERE s.providerId = title_genre.providerId AND s.remoteId = title_genre.remoteId)")
    suspend fun purgeSeries(pid: Long)

    /**
     * Nombre de titres par genre, en UNE requête GROUP BY servie par l'index (providerId, kind, genre, remoteId). Les acteurs,
     * réalisateurs, sagas et plateformes trop peu fournis pour être affichés ([CatalogLists.sorted]) sont écartés ici : avec
     * eux, plus de 13 000 lignes ne tenaient pas en une lecture, et une écriture entre deux morceaux fermait l'appli.
     */
    @Query(
        "SELECT genre AS categoryId, COUNT(*) AS n, 0 AS sections FROM title_genre WHERE providerId = :pid AND kind = :kind GROUP BY genre " +
            "HAVING COUNT(*) >= CASE substr(genre, 1, 3) WHEN 'SG_' THEN ${CatalogLists.MIN_SAGA_TITLES} WHEN 'RE_' THEN ${CatalogLists.MIN_DIRECTOR_TITLES} " +
            "WHEN 'AC_' THEN ${CatalogLists.MIN_ACTOR_TITLES} WHEN 'PF_' THEN ${CatalogLists.MIN_PLATFORM_TITLES} ELSE 1 END",
    )
    fun observeCounts(pid: Long, kind: String): Flow<List<CategoryCount>>

    @Query("DELETE FROM title_genre WHERE providerId = :pid")
    suspend fun deleteForProvider(pid: Long)

    // ── Fiches légères TMDB (catégories Ultra TV) ──────────────────────────────────────────────────────────────────────
    /** Titres sans fiche légère, les plus récemment ajoutés d'abord (une copie par groupe de versions). */
    @Query("SELECT m.remoteId AS remoteId, m.name AS name, m.year AS year, x.tmdbId AS tmdbId FROM movie m LEFT JOIN title_meta x ON x.providerId = m.providerId AND x.kind = 'MOVIE' AND x.remoteId = m.remoteId WHERE m.providerId = :pid AND m.repAll = 1 AND (x.remoteId IS NULL OR (x.metaVer < 2 AND x.tmdbId IS NOT NULL)) ORDER BY m.addedKey DESC, m.id DESC LIMIT :limit")
    suspend fun metaPendingMovies(pid: Long, limit: Int): List<MetaPending>

    @Query("SELECT s.remoteId AS remoteId, s.name AS name, s.year AS year, x.tmdbId AS tmdbId FROM series s LEFT JOIN title_meta x ON x.providerId = s.providerId AND x.kind = 'SERIES' AND x.remoteId = s.remoteId WHERE s.providerId = :pid AND s.repAll = 1 AND (x.remoteId IS NULL OR (x.metaVer < 2 AND x.tmdbId IS NOT NULL)) ORDER BY s.addedKey DESC, s.id DESC LIMIT :limit")
    suspend fun metaPendingSeries(pid: Long, limit: Int): List<MetaPending>

    @Query("SELECT COUNT(*) FROM movie m WHERE m.providerId = :pid AND m.repAll = 1")
    suspend fun metaTotalMovies(pid: Long): Int

    @Query("SELECT COUNT(*) FROM series s WHERE s.providerId = :pid AND s.repAll = 1")
    suspend fun metaTotalSeries(pid: Long): Int

    @Query("SELECT COUNT(*) FROM title_meta WHERE providerId = :pid AND kind = :kind AND (metaVer >= 2 OR tmdbId IS NULL)")
    suspend fun metaDone(pid: Long, kind: String): Int

    @Query("SELECT * FROM title_meta WHERE providerId = :pid AND kind = :kind AND remoteId = :remoteId")
    suspend fun metaRow(pid: Long, kind: String, remoteId: String): TitleMetaEntity?

    // ── Facettes (sagas, équipe, âge, plateformes), noms des catégories dynamiques, listes Wikidata ──────────────────
    @Query("DELETE FROM title_facet WHERE providerId = :pid AND kind = :kind AND remoteId IN (:remoteIds)")
    suspend fun deleteFacets(pid: Long, kind: String, remoteIds: List<String>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFacets(rows: List<TitleFacetEntity>)

    /** Tri « Date de sortie » des titres dont la fiche vient d'arriver ; seules les lignes qui changent sont écrites. */
    @Query("UPDATE movie SET sortDate = $MOVIE_SORT_DATE WHERE providerId = :pid AND remoteId IN (:ids) AND sortDate IS NOT $MOVIE_SORT_DATE")
    suspend fun refreshSortDatesMovies(pid: Long, ids: List<String>, cap: Int): Int

    @Query("UPDATE series SET sortDate = $SERIES_SORT_DATE WHERE providerId = :pid AND remoteId IN (:ids) AND sortDate IS NOT $SERIES_SORT_DATE")
    suspend fun refreshSortDatesSeries(pid: Long, ids: List<String>, cap: Int): Int

    /** Fiches et facettes d'un lot, en une transaction (les facettes d'un titre relu remplacent les anciennes). */
    @androidx.room.Transaction
    suspend fun saveMeta(pid: Long, kind: String, meta: List<TitleMetaEntity>, facets: List<TitleFacetEntity>, names: List<CatNameEntity>) {
        upsertMeta(meta)
        deleteFacets(pid, kind, meta.map { it.remoteId })
        insertFacets(facets)
        upsertNames(names)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNames(rows: List<CatNameEntity>)

    /** Émet à chaque changement des noms ; la valeur ne sert qu'à relire [allNames]. */
    @Query("SELECT COUNT(*) FROM cat_name")
    fun observeNameChanges(): Flow<Int>

    @Query("SELECT * FROM cat_name WHERE code > :after ORDER BY code LIMIT :limit")
    suspend fun namesAfter(after: String, limit: Int): List<CatNameEntity>

    /** Tous les noms, par pages : des dizaines de milliers de lignes ne tiennent pas en une seule lecture (voir [observeCounts]). */
    suspend fun allNames(page: Int = 2_000): Map<String, String> {
        val out = HashMap<String, String>()
        var after = ""
        while (true) {
            val rows = namesAfter(after, page)
            rows.forEach { out[it.code] = it.name }
            if (rows.size < page) return out
            after = rows.last().code
        }
    }

    @Query("DELETE FROM title_facet WHERE providerId = :pid")
    suspend fun deleteFacetsForProvider(pid: Long)

    @Query("DELETE FROM wd_title WHERE list = :list")
    suspend fun deleteWd(list: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertWd(rows: List<WdTitleEntity>)

    /** Remplace une liste Wikidata en entier (rien n'est touché si la nouvelle est vide : panne, pas une liste vidée). */
    @androidx.room.Transaction
    suspend fun replaceWd(list: String, imdbIds: Collection<String>) {
        if (imdbIds.isEmpty()) return
        deleteWd(list)
        imdbIds.chunked(500).forEach { c -> insertWd(c.map { WdTitleEntity(it, list) }) }
    }

    @Query("SELECT COUNT(*) FROM wd_title WHERE list = :list")
    suspend fun wdCount(list: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMeta(rows: List<TitleMetaEntity>)

    @Query("DELETE FROM title_meta WHERE providerId = :pid")
    suspend fun deleteMetaForProvider(pid: Long)

    /** Facettes (sagas, réalisateurs, acteurs, plateformes, âge) rangées comme catégories, refaites à chaque passage. */
    @Query("INSERT OR IGNORE INTO title_genre (providerId, kind, remoteId, genre, lvl) SELECT providerId, kind, remoteId, code, -1 FROM title_facet WHERE providerId = :pid AND kind = :kind")
    suspend fun insertFacetLists(pid: Long, kind: String)

    @Query("SELECT * FROM cat_name WHERE code GLOB 'PF_*'")
    suspend fun platformNames(): List<CatNameEntity>

    @Query("INSERT OR IGNORE INTO title_genre (providerId, kind, remoteId, genre, lvl) SELECT providerId, kind, remoteId, :to, -1 FROM title_genre WHERE providerId = :pid AND kind = :kind AND genre = :from")
    suspend fun copyCategory(pid: Long, kind: String, from: String, to: String)

    @Query("DELETE FROM title_genre WHERE providerId = :pid AND kind = :kind AND genre = :code")
    suspend fun deleteCategory(pid: Long, kind: String, code: String)

    /** [insertFacetLists], les doublons d'une plateforme ([aliases] : code → code gardé) fondus en une seule catégorie. */
    @Transaction
    suspend fun insertFacetListsMerged(pid: Long, kind: String, aliases: Map<String, String>) {
        insertFacetLists(pid, kind)
        aliases.forEach { (from, to) -> copyCategory(pid, kind, from, to); deleteCategory(pid, kind, from) }
    }

    /** Prix et adaptations : titres dont l'identifiant IMDb figure dans une liste Wikidata. */
    @Query("INSERT OR IGNORE INTO title_genre (providerId, kind, remoteId, genre, lvl) SELECT x.providerId, x.kind, x.remoteId, w.list, -1 FROM title_meta x JOIN wd_title w ON w.imdbId = x.imdbId WHERE x.providerId = :pid AND x.kind = :kind AND x.imdbId IS NOT NULL")
    suspend fun insertWdLists(pid: Long, kind: String)

    // ── Listes Ultra TV (lignes de title_genre avec lvl = -1, refaites à chaque passage du détecteur) ──────────────────
    @Query("DELETE FROM title_genre WHERE providerId = :pid AND kind = :kind AND lvl = -1")
    suspend fun deleteLists(pid: Long, kind: String)

    /** Année de sortie : date TMDB si connue, sinon année du fournisseur. Décennies (D_2020…) et classiques (D_OLD). */
    @Query("""
        INSERT OR IGNORE INTO title_genre (providerId, kind, remoteId, genre, lvl)
        SELECT m.providerId, 'MOVIE', m.remoteId,
          CASE WHEN y >= 2020 THEN 'D_2020' WHEN y >= 2010 THEN 'D_2010' WHEN y >= 2000 THEN 'D_2000' WHEN y >= 1990 THEN 'D_1990' WHEN y >= 1980 THEN 'D_1980' ELSE 'D_OLD' END, -1
        FROM (SELECT m.providerId AS providerId, m.remoteId AS remoteId, COALESCE(CAST(NULLIF(SUBSTR(x.releaseDate, 1, 4), '') AS INTEGER), m.year) AS y
              FROM movie m LEFT JOIN title_meta x ON x.providerId = m.providerId AND x.kind = 'MOVIE' AND x.remoteId = m.remoteId
              WHERE m.providerId = :pid) m
        WHERE y BETWEEN 1900 AND 2100
    """)
    suspend fun insertDecadesMovies(pid: Long)

    @Query("""
        INSERT OR IGNORE INTO title_genre (providerId, kind, remoteId, genre, lvl)
        SELECT m.providerId, 'SERIES', m.remoteId,
          CASE WHEN y >= 2020 THEN 'D_2020' WHEN y >= 2010 THEN 'D_2010' WHEN y >= 2000 THEN 'D_2000' WHEN y >= 1990 THEN 'D_1990' WHEN y >= 1980 THEN 'D_1980' ELSE 'D_OLD' END, -1
        FROM (SELECT s.providerId AS providerId, s.remoteId AS remoteId, COALESCE(CAST(NULLIF(SUBSTR(x.releaseDate, 1, 4), '') AS INTEGER), s.year) AS y
              FROM series s LEFT JOIN title_meta x ON x.providerId = s.providerId AND x.kind = 'SERIES' AND x.remoteId = s.remoteId
              WHERE s.providerId = :pid) m
        WHERE y BETWEEN 1900 AND 2100
    """)
    suspend fun insertDecadesSeries(pid: Long)

    /** Années récentes (Y_2026, Y_2025…) : année de sortie TMDB, sinon celle du fournisseur, entre [minYear] et [maxYear]. */
    @Query("""
        INSERT OR IGNORE INTO title_genre (providerId, kind, remoteId, genre, lvl)
        SELECT m.providerId, 'MOVIE', m.remoteId, 'Y_' || y, -1
        FROM (SELECT m.providerId AS providerId, m.remoteId AS remoteId, COALESCE(CAST(NULLIF(SUBSTR(x.releaseDate, 1, 4), '') AS INTEGER), m.year) AS y
              FROM movie m LEFT JOIN title_meta x ON x.providerId = m.providerId AND x.kind = 'MOVIE' AND x.remoteId = m.remoteId
              WHERE m.providerId = :pid) m
        WHERE y BETWEEN :minYear AND :maxYear
    """)
    suspend fun insertYearsMovies(pid: Long, minYear: Int, maxYear: Int)

    @Query("""
        INSERT OR IGNORE INTO title_genre (providerId, kind, remoteId, genre, lvl)
        SELECT m.providerId, 'SERIES', m.remoteId, 'Y_' || y, -1
        FROM (SELECT s.providerId AS providerId, s.remoteId AS remoteId, COALESCE(CAST(NULLIF(SUBSTR(x.releaseDate, 1, 4), '') AS INTEGER), s.year) AS y
              FROM series s LEFT JOIN title_meta x ON x.providerId = s.providerId AND x.kind = 'SERIES' AND x.remoteId = s.remoteId
              WHERE s.providerId = :pid) m
        WHERE y BETWEEN :minYear AND :maxYear
    """)
    suspend fun insertYearsSeries(pid: Long, minYear: Int, maxYear: Int)

    /** Nouveautés : sortie TMDB entre [from] et [to] (AAAA-MM-JJ) ; sans date TMDB, année du fournisseur ≥ [minYear]. */
    @Query("""
        INSERT OR IGNORE INTO title_genre (providerId, kind, remoteId, genre, lvl)
        SELECT m.providerId, 'MOVIE', m.remoteId, 'L_NEW', -1 FROM movie m
        LEFT JOIN title_meta x ON x.providerId = m.providerId AND x.kind = 'MOVIE' AND x.remoteId = m.remoteId
        WHERE m.providerId = :pid AND (CASE WHEN COALESCE(x.releaseDate, '') != '' THEN x.releaseDate BETWEEN :from AND :to ELSE COALESCE(m.year, 0) >= :minYear END)
    """)
    suspend fun insertNewMovies(pid: Long, from: String, to: String, minYear: Int)

    @Query("""
        INSERT OR IGNORE INTO title_genre (providerId, kind, remoteId, genre, lvl)
        SELECT s.providerId, 'SERIES', s.remoteId, 'L_NEW', -1 FROM series s
        LEFT JOIN title_meta x ON x.providerId = s.providerId AND x.kind = 'SERIES' AND x.remoteId = s.remoteId
        WHERE s.providerId = :pid AND (CASE WHEN COALESCE(x.releaseDate, '') != '' THEN x.releaseDate BETWEEN :from AND :to ELSE COALESCE(s.year, 0) >= :minYear END)
    """)
    suspend fun insertNewSeries(pid: Long, from: String, to: String, minYear: Int)

    /** Les mieux notés : note TMDB ≥ [minVote] sur au moins [minVotes] votes. */
    @Query("INSERT OR IGNORE INTO title_genre (providerId, kind, remoteId, genre, lvl) SELECT providerId, kind, remoteId, 'L_TOP', -1 FROM title_meta WHERE providerId = :pid AND kind = :kind AND vote >= :minVote AND votes >= :minVotes")
    suspend fun insertTop(pid: Long, kind: String, minVote: Double, minVotes: Int)

    /** Populaires : les [limit] titres les plus populaires chez TMDB (popularité lue à l'enrichissement). */
    @Query("INSERT OR IGNORE INTO title_genre (providerId, kind, remoteId, genre, lvl) SELECT providerId, kind, remoteId, 'L_POP', -1 FROM title_meta WHERE providerId = :pid AND kind = :kind AND popularity > 0 ORDER BY popularity DESC LIMIT :limit")
    suspend fun insertPopular(pid: Long, kind: String, limit: Int)

    // ── Catégories combinées (voir CatalogLists.Combo) : nombre de titres, une copie par groupe de versions ──────────────
    @Query("SELECT COUNT(*) FROM movie m WHERE m.providerId = :pid AND m.repAll = 1 AND (:nf = 0 OR (SELECT COUNT(DISTINCT CASE WHEN substr(g.genre, 1, 2) = 'L_' THEN 0 WHEN substr(g.genre, 1, 2) = 'T_' THEN 1 WHEN substr(g.genre, 1, 2) = 'C_' THEN 2 WHEN substr(g.genre, 1, 2) = 'D_' THEN 4 WHEN substr(g.genre, 1, 2) = 'Y_' THEN 4 WHEN substr(g.genre, 1, 3) = 'PR_' THEN 5 WHEN substr(g.genre, 1, 3) = 'AD_' THEN 6 WHEN substr(g.genre, 1, 3) = 'AG_' THEN 7 WHEN substr(g.genre, 1, 3) = 'PF_' THEN 8 WHEN substr(g.genre, 1, 3) = 'SG_' THEN 9 WHEN substr(g.genre, 1, 3) = 'RE_' THEN 10 WHEN substr(g.genre, 1, 3) = 'AC_' THEN 11 ELSE 3 END) FROM title_genre g WHERE g.providerId = m.providerId AND g.kind = 'MOVIE' AND g.remoteId = m.remoteId AND g.genre IN (:codes)) = :nf)")
    fun observeComboCountMovies(pid: Long, codes: List<String>, nf: Int): Flow<Int>

    @Query("SELECT COUNT(*) FROM series m WHERE m.providerId = :pid AND m.repAll = 1 AND (:nf = 0 OR (SELECT COUNT(DISTINCT CASE WHEN substr(g.genre, 1, 2) = 'L_' THEN 0 WHEN substr(g.genre, 1, 2) = 'T_' THEN 1 WHEN substr(g.genre, 1, 2) = 'C_' THEN 2 WHEN substr(g.genre, 1, 2) = 'D_' THEN 4 WHEN substr(g.genre, 1, 2) = 'Y_' THEN 4 WHEN substr(g.genre, 1, 3) = 'PR_' THEN 5 WHEN substr(g.genre, 1, 3) = 'AD_' THEN 6 WHEN substr(g.genre, 1, 3) = 'AG_' THEN 7 WHEN substr(g.genre, 1, 3) = 'PF_' THEN 8 WHEN substr(g.genre, 1, 3) = 'SG_' THEN 9 WHEN substr(g.genre, 1, 3) = 'RE_' THEN 10 WHEN substr(g.genre, 1, 3) = 'AC_' THEN 11 ELSE 3 END) FROM title_genre g WHERE g.providerId = m.providerId AND g.kind = 'SERIES' AND g.remoteId = m.remoteId AND g.genre IN (:codes)) = :nf)")
    fun observeComboCountSeries(pid: Long, codes: List<String>, nf: Int): Flow<Int>
}
