package com.ultratv.tv.nativeapp.data.db

import java.util.Calendar
import java.util.GregorianCalendar

/**
 * Date de sortie complète servant au tri « Date de sortie » (colonne `sortDate`, entier AAAAMMJJ, 0 = inconnue).
 * Ordre de préférence :
 *  1. la date TMDB (`title_meta.releaseDate`), sauf si son année s'écarte de plus de 2 ans de celle du fournisseur
 *     (mauvaise correspondance : un vieux film sauterait en tête de liste) ;
 *  2. la date complète du fournisseur (`providerDate`, puis la fiche `vod_info` pour les films) ;
 *  3. l'année seule, écrite AAAA0000 : après les titres datés de la même année.
 * Une date impossible, avant 1888 ou à plus de [FUTURE_DAYS] jours dans le futur est ignorée (on passe à la source suivante) :
 * une date fantaisiste ne doit pas rester en haut de la liste.
 */
object SortDate {
    /** Avance tolérée sur aujourd'hui : un titre peut arriver au catalogue un peu avant sa sortie officielle. */
    const val FUTURE_DAYS = 31

    /** Plus grande date acceptée (AAAAMMJJ) : [today] + [FUTURE_DAYS] jours. */
    fun cap(today: Calendar = GregorianCalendar()): Int {
        val c = today.clone() as Calendar
        c.add(Calendar.DAY_OF_MONTH, FUTURE_DAYS)
        return c.get(Calendar.YEAR) * 10_000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)
    }

    private val ISO = Regex("""^\s*(\d{4})-(\d{2})-(\d{2})""")

    /** « AAAA-MM-JJ… » → AAAAMMJJ ; 0 si absente ou impossible. */
    fun parse(raw: String?): Int {
        val g = ISO.find(raw ?: return 0)?.groupValues ?: return 0
        val y = g[1].toInt(); val m = g[2].toInt(); val d = g[3].toInt()
        return if (y >= 1888 && m in 1..12 && d in 1..31) y * 10_000 + m * 100 + d else 0
    }

    /** Valeur d'une ligne qui vient d'être lue chez le fournisseur (sans TMDB) : même règle que le SQL ci-dessous. */
    fun initial(providerDate: Int, year: Int?, cap: Int = cap()): Int = when {
        providerDate in 18_880_101..cap -> providerDate
        year != null && year in 1888..cap / 10_000 -> year * 10_000
        else -> 0
    }
}

// Le même calcul en SQL (recalcul après synchro ou fiches TMDB, et migration 30 → 31). Toutes les recherches passent par une clé primaire.
// `:cap` = [SortDate.cap].
private const val X_DATE = "CAST(REPLACE(SUBSTR(x.releaseDate, 1, 10), '-', '') AS INTEGER)"
private const val V_DATE = "CAST(REPLACE(SUBSTR(v.releaseDate, 1, 10), '-', '') AS INTEGER)"
private const val ISO_GLOB = "GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]*'"
private const val X_OK = "x.releaseDate $ISO_GLOB AND $X_DATE BETWEEN 18880101 AND :cap AND $X_DATE / 100 % 100 BETWEEN 1 AND 12 AND $X_DATE % 100 BETWEEN 1 AND 31"
private const val V_OK = "v.releaseDate $ISO_GLOB AND $V_DATE BETWEEN 18880101 AND :cap AND $V_DATE / 100 % 100 BETWEEN 1 AND 12 AND $V_DATE % 100 BETWEEN 1 AND 31"

internal const val MOVIE_SORT_DATE = "COALESCE(" +
    "(SELECT $X_DATE FROM title_meta x WHERE x.providerId = movie.providerId AND x.kind = 'MOVIE' AND x.remoteId = movie.remoteId AND $X_OK " +
    "AND (COALESCE(movie.year, 0) <= 0 OR ABS($X_DATE / 10000 - movie.year) <= 2)), " +
    "CASE WHEN movie.providerDate BETWEEN 18880101 AND :cap THEN movie.providerDate END, " +
    "(SELECT $V_DATE FROM vod_info v WHERE v.providerId = movie.providerId AND v.remoteId = movie.remoteId AND $V_OK), " +
    "CASE WHEN movie.year BETWEEN 1888 AND :cap / 10000 THEN movie.year * 10000 END, 0)"

internal const val SERIES_SORT_DATE = "COALESCE(" +
    "(SELECT $X_DATE FROM title_meta x WHERE x.providerId = series.providerId AND x.kind = 'SERIES' AND x.remoteId = series.remoteId AND $X_OK " +
    "AND (COALESCE(series.year, 0) <= 0 OR ABS($X_DATE / 10000 - series.year) <= 2)), " +
    "CASE WHEN series.providerDate BETWEEN 18880101 AND :cap THEN series.providerDate END, " +
    "CASE WHEN series.year BETWEEN 1888 AND :cap / 10000 THEN series.year * 10000 END, 0)"
