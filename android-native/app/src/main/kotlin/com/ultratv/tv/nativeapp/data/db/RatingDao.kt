package com.ultratv.tv.nativeapp.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * Notes externes d'un titre (Trakt, IMDb, Rotten Tomatoes, Metacritic). Clé = titre et année du catalogue, pas un identifiant
 * de ligne : toutes les copies d'un film partagent la même note et elle survit aux synchros. [year] 0 = année inconnue.
 * Une fiche ouverte par identifiant TMDB a aussi sa ligne (« #tmdb:27205 »).
 */
@Entity(tableName = "title_rating", primaryKeys = ["kind", "title", "year"])
data class TitleRatingEntity(
    /** "MOVIE" ou "SERIES". */
    val kind: String,
    val title: String,
    val year: Int,
    val trakt: Double?,
    val imdb: Double?,
    val rt: Int?,
    val mc: Int?,
    /** Moyenne sur 10 des seules sources présentes ; null = aucune source n'a de note. */
    val score: Double?,
    /** Une source n'a pas pu être lue (panne, limite du jour) : à compléter dès [nextAt]. */
    val partial: Boolean,
    val savedAt: Long,
    /** Pas de nouvelle lecture avant cette date. */
    val nextAt: Long,
)

/** Titre du catalogue dont la note combinée reste à lire ; [tmdbId] évite une recherche par titre. */
data class RatingPending(val title: String, val year: Int?, val tmdbId: Int?, /** Déjà vérifié une fois (note partielle ou ancienne). */ val seen: Boolean = false)

/** Note du fournisseur si elle est plausible (sur 10), sinon rien. */
private const val PROVIDER = "(CASE WHEN rating > 0 AND rating <= 10 THEN rating END)"
private const val MOVIE_SCORE = "(SELECT r.score FROM title_rating r WHERE r.kind = 'MOVIE' AND r.title = movie.title AND r.year = COALESCE(movie.year, 0))"
private const val SERIES_SCORE = "(SELECT r.score FROM title_rating r WHERE r.kind = 'SERIES' AND r.title = series.title AND r.year = COALESCE(series.year, 0))"
/** Titre à lire : jamais lu, incomplet et de nouveau disponible, ou trop ancien. */
private const val DUE = "(r.title IS NULL OR (r.partial = 1 AND r.nextAt <= :now) OR r.savedAt <= :oldBefore) AND TRIM(m.title) != '' AND LENGTH(m.title) <= 120"

/**
 * Plafond de CLASSEMENT d'un titre dont la note combinée n'est pas encore connue : les notes des fournisseurs sont
 * souvent fantaisistes (des milliers de 10/10). Un titre non vérifié ne passe donc jamais devant un titre vérifié à 7 ou plus.
 * Seul l'ordre est plafonné : la note affichée et le filtre « 8+ » gardent la valeur du fournisseur.
 */
const val UNVERIFIED_RANK = 7.0

@Dao
interface RatingDao {
    @Query("SELECT * FROM title_rating WHERE kind = :kind AND title = :title AND year = :year")
    suspend fun get(kind: String, title: String, year: Int): TitleRatingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(rows: List<TitleRatingEntity>)

    @Query("SELECT * FROM title_rating WHERE kind = :kind AND title IN (:titles)")
    suspend fun ofTitles(kind: String, titles: List<String>): List<TitleRatingEntity>

    /** Titres du catalogue correspondant à des identifiants TMDB (notes reçues en bloc du serveur). */
    @Query("SELECT m.title AS title, m.year AS year, MIN(t.tmdbId) AS tmdbId, 0 AS seen FROM title_meta t JOIN movie m ON m.providerId = t.providerId AND m.remoteId = t.remoteId WHERE t.providerId = :pid AND t.kind = 'MOVIE' AND t.tmdbId IN (:ids) AND TRIM(m.title) != '' GROUP BY m.title, m.year")
    suspend fun moviesByTmdb(pid: Long, ids: List<Int>): List<RatingPending>

    @Query("SELECT m.title AS title, m.year AS year, MIN(t.tmdbId) AS tmdbId, 0 AS seen FROM title_meta t JOIN series m ON m.providerId = t.providerId AND m.remoteId = t.remoteId WHERE t.providerId = :pid AND t.kind = 'SERIES' AND t.tmdbId IN (:ids) AND TRIM(m.title) != '' GROUP BY m.title, m.year")
    suspend fun seriesByTmdb(pid: Long, ids: List<Int>): List<RatingPending>

    /** Reporte les notes connues dans le classement ; seules les lignes qui changent sont écrites. Retourne leur nombre.
     *  [since] > 0 : seulement les titres dont la note a été enregistrée depuis (bien plus rapide sur un grand catalogue). */
    @Query("UPDATE movie SET sortRating = COALESCE($MOVIE_SCORE, $PROVIDER), sortRank = COALESCE($MOVIE_SCORE, MIN($PROVIDER, $UNVERIFIED_RANK)) WHERE providerId = :pid AND (sortRating IS NOT COALESCE($MOVIE_SCORE, $PROVIDER) OR sortRank IS NOT COALESCE($MOVIE_SCORE, MIN($PROVIDER, $UNVERIFIED_RANK))) AND (:since = 0 OR title IN (SELECT title FROM title_rating WHERE kind = 'MOVIE' AND savedAt >= :since))")
    suspend fun applyMovies(pid: Long, since: Long = 0): Int

    @Query("UPDATE series SET sortRating = COALESCE($SERIES_SCORE, $PROVIDER), sortRank = COALESCE($SERIES_SCORE, MIN($PROVIDER, $UNVERIFIED_RANK)) WHERE providerId = :pid AND (sortRating IS NOT COALESCE($SERIES_SCORE, $PROVIDER) OR sortRank IS NOT COALESCE($SERIES_SCORE, MIN($PROVIDER, $UNVERIFIED_RANK))) AND (:since = 0 OR title IN (SELECT title FROM title_rating WHERE kind = 'SERIES' AND savedAt >= :since))")
    suspend fun applySeries(pid: Long, since: Long = 0): Int

    /** Titres connus du public d'abord (au moins 200 votes TMDB), les mieux notés en tête : le haut du classement devient juste le premier. */
    @Query("SELECT m.title AS title, m.year AS year, t.tmdbId AS tmdbId, (r.title IS NOT NULL) AS seen FROM title_meta t JOIN movie m ON m.providerId = t.providerId AND m.remoteId = t.remoteId LEFT JOIN title_rating r ON r.kind = 'MOVIE' AND r.title = m.title AND r.year = COALESCE(m.year, 0) WHERE t.providerId = :pid AND t.kind = 'MOVIE' AND t.votes >= 200 AND $DUE ORDER BY t.vote DESC LIMIT :limit")
    suspend fun knownMovies(pid: Long, now: Long, oldBefore: Long, limit: Int): List<RatingPending>

    @Query("SELECT m.title AS title, m.year AS year, t.tmdbId AS tmdbId, (r.title IS NOT NULL) AS seen FROM title_meta t JOIN series m ON m.providerId = t.providerId AND m.remoteId = t.remoteId LEFT JOIN title_rating r ON r.kind = 'SERIES' AND r.title = m.title AND r.year = COALESCE(m.year, 0) WHERE t.providerId = :pid AND t.kind = 'SERIES' AND t.votes >= 200 AND $DUE ORDER BY t.vote DESC LIMIT :limit")
    suspend fun knownSeries(pid: Long, now: Long, oldBefore: Long, limit: Int): List<RatingPending>

    /** Les autres, dans l'ordre du classement actuel. */
    @Query("SELECT m.title AS title, m.year AS year, t.tmdbId AS tmdbId, (r.title IS NOT NULL) AS seen FROM movie m LEFT JOIN title_rating r ON r.kind = 'MOVIE' AND r.title = m.title AND r.year = COALESCE(m.year, 0) LEFT JOIN title_meta t ON t.providerId = m.providerId AND t.kind = 'MOVIE' AND t.remoteId = m.remoteId WHERE m.providerId = :pid AND $DUE ORDER BY m.sortRank DESC, m.sortRating DESC, m.addedKey DESC, m.remoteId DESC LIMIT :limit")
    suspend fun otherMovies(pid: Long, now: Long, oldBefore: Long, limit: Int): List<RatingPending>

    @Query("SELECT m.title AS title, m.year AS year, t.tmdbId AS tmdbId, (r.title IS NOT NULL) AS seen FROM series m LEFT JOIN title_rating r ON r.kind = 'SERIES' AND r.title = m.title AND r.year = COALESCE(m.year, 0) LEFT JOIN title_meta t ON t.providerId = m.providerId AND t.kind = 'SERIES' AND t.remoteId = m.remoteId WHERE m.providerId = :pid AND $DUE ORDER BY m.sortRank DESC, m.sortRating DESC, m.addedKey DESC, m.remoteId DESC LIMIT :limit")
    suspend fun otherSeries(pid: Long, now: Long, oldBefore: Long, limit: Int): List<RatingPending>

    /** Titres distincts du catalogue, et combien ont déjà été vérifiés (avec ou sans note au bout). */
    @Query("SELECT COUNT(*) FROM (SELECT DISTINCT title, COALESCE(year, 0) FROM movie WHERE providerId = :pid)")
    suspend fun totalMovies(pid: Long): Int

    @Query("SELECT COUNT(*) FROM (SELECT DISTINCT title, COALESCE(year, 0) FROM series WHERE providerId = :pid)")
    suspend fun totalSeries(pid: Long): Int

    @Query("SELECT COUNT(*) FROM (SELECT DISTINCT title AS t, COALESCE(year, 0) AS y FROM movie WHERE providerId = :pid) c WHERE EXISTS (SELECT 1 FROM title_rating r WHERE r.kind = 'MOVIE' AND r.title = c.t AND r.year = c.y)")
    suspend fun doneMovies(pid: Long): Int

    @Query("SELECT COUNT(*) FROM (SELECT DISTINCT title AS t, COALESCE(year, 0) AS y FROM series WHERE providerId = :pid) c WHERE EXISTS (SELECT 1 FROM title_rating r WHERE r.kind = 'SERIES' AND r.title = c.t AND r.year = c.y)")
    suspend fun doneSeries(pid: Long): Int
}
