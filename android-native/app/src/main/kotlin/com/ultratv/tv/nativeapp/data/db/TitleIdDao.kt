package com.ultratv.tv.nativeapp.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

/**
 * Identifiant TMDB d'un titre, partagé entre les appareils. Comme [TitleRatingEntity], la clé est le titre et l'année du
 * catalogue (pas une ligne ni une source) : elle vaut pour toutes les copies et survit aux synchros. [year] 0 = inconnue.
 */
@Entity(tableName = "title_id", primaryKeys = ["kind", "title", "year"])
data class TitleIdEntity(
    /** "MOVIE" ou "SERIES". */
    val kind: String,
    val title: String,
    val year: Int,
    val tmdbId: Int,
    /** 0 = pas encore envoyé au serveur. */
    @ColumnInfo(defaultValue = "0") val pushed: Int = 0,
)

/** Titre identifié localement, pas encore dans `title_id`. */
data class TitleIdRow(val title: String, val year: Int, val tmdbId: Int)

/*
 * Les CROSS JOIN fixent l'ordre des jointures : `movie.title` n'a pas d'index, SQLite ne doit jamais partir de `title_id`.
 */
private const val MOVIES_CHANGED =
    "FROM movie m CROSS JOIN title_id i ON i.kind = 'MOVIE' AND i.title = m.title AND i.year = COALESCE(m.year, 0) " +
        "LEFT JOIN title_meta x ON x.providerId = m.providerId AND x.kind = 'MOVIE' AND x.remoteId = m.remoteId " +
        "WHERE m.providerId = :pid AND (x.remoteId IS NULL OR x.tmdbId IS NOT i.tmdbId)"

private const val SERIES_CHANGED =
    "FROM series m CROSS JOIN title_id i ON i.kind = 'SERIES' AND i.title = m.title AND i.year = COALESCE(m.year, 0) " +
        "LEFT JOIN title_meta x ON x.providerId = m.providerId AND x.kind = 'SERIES' AND x.remoteId = m.remoteId " +
        "WHERE m.providerId = :pid AND (x.remoteId IS NULL OR x.tmdbId IS NOT i.tmdbId)"

@Dao
interface TitleIdDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(rows: List<TitleIdEntity>)

    /** Titres reconnus ici, à envoyer. Deux œuvres au même titre et à la même année (identifiants différents) : jamais partagées. */
    @Query(
        "SELECT m.title AS title, COALESCE(m.year, 0) AS year, MIN(x.tmdbId) AS tmdbId " +
            "FROM title_meta x CROSS JOIN movie m ON m.providerId = x.providerId AND m.remoteId = x.remoteId " +
            "WHERE x.providerId = :pid AND x.kind = 'MOVIE' AND x.tmdbId IS NOT NULL AND TRIM(m.title) != '' AND LENGTH(m.title) <= 200 " +
            "AND NOT EXISTS (SELECT 1 FROM title_id i WHERE i.kind = 'MOVIE' AND i.title = m.title AND i.year = COALESCE(m.year, 0)) " +
            "GROUP BY m.title, COALESCE(m.year, 0) HAVING MIN(x.tmdbId) = MAX(x.tmdbId) LIMIT :limit"
    )
    suspend fun localMovies(pid: Long, limit: Int): List<TitleIdRow>

    @Query(
        "SELECT m.title AS title, COALESCE(m.year, 0) AS year, MIN(x.tmdbId) AS tmdbId " +
            "FROM title_meta x CROSS JOIN series m ON m.providerId = x.providerId AND m.remoteId = x.remoteId " +
            "WHERE x.providerId = :pid AND x.kind = 'SERIES' AND x.tmdbId IS NOT NULL AND TRIM(m.title) != '' AND LENGTH(m.title) <= 200 " +
            "AND NOT EXISTS (SELECT 1 FROM title_id i WHERE i.kind = 'SERIES' AND i.title = m.title AND i.year = COALESCE(m.year, 0)) " +
            "GROUP BY m.title, COALESCE(m.year, 0) HAVING MIN(x.tmdbId) = MAX(x.tmdbId) LIMIT :limit"
    )
    suspend fun localSeries(pid: Long, limit: Int): List<TitleIdRow>

    /**
     * Écrit dans `title_meta` les identifiants connus : la fiche manque, ou porte un autre identifiant (ses anciennes données et
     * facettes sont alors effacées). La fiche écrite n'a que l'identifiant (metaVer 0) : [GenreDao.metaPendingMovies] la reprend
     * sans refaire la recherche. Une fiche au même identifiant n'est jamais touchée. Retourne le nombre de fiches écrites.
     */
    @Transaction
    suspend fun applyMovies(pid: Long, now: Long): Int {
        val n = countMovies(pid)
        if (n == 0) return 0
        // Les facettes d'abord : la sélection dépend de l'ancien identifiant.
        deleteFacetsMovies(pid)
        writeMovies(pid, now)
        return n
    }

    @Query("SELECT COUNT(*) " + MOVIES_CHANGED)
    suspend fun countMovies(pid: Long): Int

    @Query("DELETE FROM title_facet WHERE providerId = :pid AND kind = 'MOVIE' AND remoteId IN (SELECT m.remoteId " + MOVIES_CHANGED + ")")
    suspend fun deleteFacetsMovies(pid: Long)

    @Query("INSERT OR REPLACE INTO title_meta (providerId, kind, remoteId, tmdbId, fetchedAt, metaVer) SELECT m.providerId, 'MOVIE', m.remoteId, i.tmdbId, :now, 0 " + MOVIES_CHANGED)
    suspend fun writeMovies(pid: Long, now: Long)

    @Transaction
    suspend fun applySeries(pid: Long, now: Long): Int {
        val n = countSeries(pid)
        if (n == 0) return 0
        // Les facettes d'abord : la sélection dépend de l'ancien identifiant.
        deleteFacetsSeries(pid)
        writeSeries(pid, now)
        return n
    }

    @Query("SELECT COUNT(*) " + SERIES_CHANGED)
    suspend fun countSeries(pid: Long): Int

    @Query("DELETE FROM title_facet WHERE providerId = :pid AND kind = 'SERIES' AND remoteId IN (SELECT m.remoteId " + SERIES_CHANGED + ")")
    suspend fun deleteFacetsSeries(pid: Long)

    @Query("INSERT OR REPLACE INTO title_meta (providerId, kind, remoteId, tmdbId, fetchedAt, metaVer) SELECT m.providerId, 'SERIES', m.remoteId, i.tmdbId, :now, 0 " + SERIES_CHANGED)
    suspend fun writeSeries(pid: Long, now: Long)
}
