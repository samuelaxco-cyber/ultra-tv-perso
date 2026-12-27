package com.ultratv.tv.nativeapp.data.tmdb

import com.ultratv.tv.nativeapp.data.db.MovieEntity
import com.ultratv.tv.nativeapp.data.db.SeriesEntity
import com.ultratv.tv.nativeapp.data.db.VodInfoEntity
import com.ultratv.tv.nativeapp.data.repo.TitleCleaner
import org.json.JSONObject

const val TMDB_TTL_MS = 30L * 24 * 3_600_000
/** Réponse « introuvable » : on retente plus tôt (un titre peut arriver au catalogue TMDB). */
const val TMDB_NEGATIVE_TTL_MS = 3L * 24 * 3_600_000

/** Titre nettoyé + année servant à la recherche TMDB quand la source ne donne pas de `tmdb_id`. */
data class TmdbQuery(val title: String, val year: Int?)

fun tmdbQueryFor(rawName: String, knownYear: Int?): TmdbQuery {
    val c = TitleCleaner.clean(rawName)
    return TmdbQuery(c.title.ifBlank { rawName }.trim(), knownYear ?: c.year)
}

/** Identifiant TMDB fourni par la source : seulement un entier strictement positif. */
fun parseSourceTmdbId(raw: String?): Int? = raw?.trim()?.toIntOrNull()?.takeIf { it > 0 }

fun isFresh(row: TmdbInfoEntity, lang: String, nowMs: Long): Boolean {
    if (row.lang != lang || (row.tmdbId != null && row.releaseDate == null)) return false
    val ttl = if (row.tmdbId == null) TMDB_NEGATIVE_TTL_MS else TMDB_TTL_MS
    return nowMs - row.fetchedAt < ttl
}

/** Ce que porte un résultat de recherche TMDB, sans requête « détails » (catégories Ultra TV). */
data class TmdbSearchMeta(
    val tmdbId: Int, val genreIds: List<Int>, val releaseDate: String?, val vote: Double?, val votes: Int?, val popularity: Double?,
    val origLang: String? = null, val countries: List<String> = emptyList(), val keywords: List<String> = emptyList(),
    /** Fiche complète seulement : IMDb, saga, âge conseillé (AG_ALL / AG_13 / AG_16), plateformes au Canada, réalisateurs, 3 premiers rôles. */
    val imdbId: String? = null,
    val collection: TmdbNamed? = null,
    val age: String? = null,
    val providers: List<TmdbNamed> = emptyList(),
    val directors: List<TmdbNamed> = emptyList(),
    val cast: List<TmdbNamed> = emptyList(),
)

/** Identifiant et nom TMDB (saga, personne, plateforme). */
data class TmdbNamed(val id: Int, val name: String)

object TmdbParser {
    /** Même choix que [searchBest] (bonne année à un an près, sinon le premier), avec les champs du résultat retenu. */
    fun searchBestMeta(json: String, year: Int?): TmdbSearchMeta? {
        val arr = runCatching { JSONObject(json).optJSONArray("results") }.getOrNull() ?: return null
        var first: JSONObject? = null
        var pick: JSONObject? = null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optInt("id", 0) <= 0) continue
            if (first == null) first = o
            val y = (o.optString("release_date").ifBlank { o.optString("first_air_date") }).take(4).toIntOrNull()
            if (year != null && y != null && kotlin.math.abs(y - year) <= 1) { pick = o; break }
        }
        val o = pick ?: first ?: return null
        val g = o.optJSONArray("genre_ids")?.let { a -> (0 until a.length()).map { a.optInt(it, 0) }.filter { it > 0 } }.orEmpty()
        return metaOf(o, g, codes(o.optJSONArray("origin_country")), emptyList())
    }

    /**
     * Fiche `movie|tv/{id}?append_to_response=keywords` : genres, sortie, note, popularité, langue originale, pays d'origine
     * (`origin_country`, sinon pays de production) et mots-clés (films : `keywords.keywords`, séries : `keywords.results`).
     */
    fun metaDetails(json: String): TmdbSearchMeta? {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
        if (o.optInt("id", 0) <= 0) return null
        val g = o.optJSONArray("genres")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optInt("id", 0)?.takeIf { v -> v > 0 } } }.orEmpty()
        val prod = o.optJSONArray("production_countries")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("iso_3166_1")?.takeIf { c -> c.length == 2 } } }.orEmpty()
        val countries = (codes(o.optJSONArray("origin_country")) + prod).distinct()
        val kw = o.optJSONObject("keywords")?.let { k -> k.optJSONArray("keywords") ?: k.optJSONArray("results") }
        val words = kw?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name")?.trim()?.lowercase()?.takeIf { w -> w.isNotEmpty() } } }.orEmpty()
        val imdb = (o.optString("imdb_id").takeIf { it.startsWith("tt") } ?: o.optJSONObject("external_ids")?.optString("imdb_id")?.takeIf { it.startsWith("tt") })
        val coll = o.optJSONObject("belongs_to_collection")?.let { named(it) }
        val credits = o.optJSONObject("credits")
        val directors = (credits?.optJSONArray("crew")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.takeIf { p -> p.optString("job") == "Director" }?.let(::named) } }.orEmpty() +
            o.optJSONArray("created_by")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::named) } }.orEmpty()).distinctBy { it.id }
        val cast = credits?.optJSONArray("cast")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::named) } }.orEmpty().take(3)
        val providers = o.optJSONObject("watch/providers")?.optJSONObject("results")?.optJSONObject("CA")?.optJSONArray("flatrate")?.let { a ->
            (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { p -> p.optInt("provider_id", 0).takeIf { it > 0 }?.let { id -> TmdbNamed(id, p.optString("provider_name")) } } }
        }.orEmpty().filter { it.name.isNotBlank() }
        return metaOf(o, g, countries, words).copy(imdbId = imdb, collection = coll, age = ageOf(o), providers = providers, directors = directors, cast = cast)
    }

    private fun named(p: JSONObject): TmdbNamed? = p.optInt("id", 0).takeIf { it > 0 }?.let { id -> p.optString("name").trim().takeIf { it.isNotEmpty() }?.let { TmdbNamed(id, it) } }

    /**
     * Âge conseillé : classement du Canada, sinon des États-Unis, sinon de la France (films : release_dates ; séries :
     * content_ratings), ramené à trois paliers — tous publics, 13 ans et plus, 16 ans et plus. Inconnu : null.
     */
    fun ageOf(o: JSONObject): String? {
        fun certs(country: String): List<String> {
            val out = ArrayList<String>()
            o.optJSONObject("release_dates")?.optJSONArray("results")?.let { a ->
                for (i in 0 until a.length()) { val r = a.optJSONObject(i) ?: continue; if (r.optString("iso_3166_1") != country) continue
                    val d = r.optJSONArray("release_dates") ?: continue
                    for (j in 0 until d.length()) d.optJSONObject(j)?.optString("certification")?.trim()?.takeIf { it.isNotEmpty() }?.let(out::add) }
            }
            o.optJSONObject("content_ratings")?.optJSONArray("results")?.let { a ->
                for (i in 0 until a.length()) { val r = a.optJSONObject(i) ?: continue; if (r.optString("iso_3166_1") == country) r.optString("rating").trim().takeIf { it.isNotEmpty() }?.let(out::add) }
            }
            return out
        }
        for (c in listOf("CA", "US", "FR")) certs(c).firstNotNullOfOrNull(::ageBucket)?.let { return it }
        return null
    }

    /** Une cote (« 14A », « PG-13 », « TV-MA », « 13+ », « 12 »…) → AG_ALL / AG_13 / AG_16, ou null si inconnue. */
    fun ageBucket(cert: String): String? = when (cert.uppercase().replace(" ", "")) {
        "G", "PG", "E", "U", "TP", "TV-Y", "TV-Y7", "TV-Y7-FV", "TV-G", "TV-PG", "C", "C8", "8+", "TOUS", "TOUSPUBLICS", "10", "0", "6" -> "AG_ALL"
        "PG-13", "14A", "13+", "14+", "TV-14", "12", "PG13" -> "AG_13"
        "R", "18A", "16+", "18+", "NC-17", "A", "TV-MA", "16", "18", "X" -> "AG_16"
        else -> null
    }

    private fun codes(a: org.json.JSONArray?): List<String> = a?.let { (0 until it.length()).map { i -> it.optString(i) }.filter { c -> c.length == 2 } }.orEmpty()

    private fun metaOf(o: JSONObject, g: List<Int>, countries: List<String>, keywords: List<String>) = TmdbSearchMeta(
        o.optInt("id"), g,
        o.optString("release_date").ifBlank { o.optString("first_air_date") }.takeIf { it.length >= 4 },
        o.optDouble("vote_average", Double.NaN).takeIf { !it.isNaN() },
        o.optInt("vote_count", -1).takeIf { it >= 0 },
        o.optDouble("popularity", Double.NaN).takeIf { !it.isNaN() },
        o.optString("original_language").takeIf { it.length == 2 },
        countries, keywords,
    )

    /** Meilleur résultat d'une recherche : celui de la bonne année s'il y en a un, sinon le premier. */
    fun searchBest(json: String, year: Int?): Int? {
        val arr = runCatching { JSONObject(json).optJSONArray("results") }.getOrNull() ?: return null
        var first: Int? = null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optInt("id", 0).takeIf { it > 0 } ?: continue
            if (first == null) first = id
            val y = (o.optString("release_date").ifBlank { o.optString("first_air_date") }).take(4).toIntOrNull()
            if (year != null && y != null && kotlin.math.abs(y - year) <= 1) return id
        }
        return first
    }

    /** `poster_path` du meilleur résultat qui en porte un (année voisine d'abord, sinon le premier avec affiche). */
    fun searchBestPoster(json: String, year: Int?): String? {
        val arr = runCatching { JSONObject(json).optJSONArray("results") }.getOrNull() ?: return null
        var first: String? = null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val path = o.optString("poster_path").takeIf { it.isNotBlank() && it != "null" && it.startsWith("/") } ?: continue
            if (first == null) first = path
            val y = (o.optString("release_date").ifBlank { o.optString("first_air_date") }).take(4).toIntOrNull()
            if (year != null && y != null && kotlin.math.abs(y - year) <= 1) return path
        }
        return first
    }

    /**
     * Titres d'une réponse `recommendations` / `similar` : dans l'ordre de TMDB, sans doublon (titre normalisé + année).
     * [tv] : séries (champs `name` / `first_air_date`) plutôt que films.
     */
    fun related(json: String, tv: Boolean): List<PersonCredit> {
        val arr = runCatching { JSONObject(json).optJSONArray("results") }.getOrNull() ?: return emptyList()
        val out = LinkedHashMap<String, PersonCredit>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = o.optString(if (tv) "name" else "title").trim().takeIf { it.isNotEmpty() && it != "null" } ?: continue
            val original = o.optString(if (tv) "original_name" else "original_title").trim().takeIf { it.isNotEmpty() && it != "null" && it != title }
            val year = o.optString(if (tv) "first_air_date" else "release_date").take(4).toIntOrNull()
            out.putIfAbsent("${PersonLogic.key(title)}|${year ?: ""}", PersonCredit(tv, title, original, year))
        }
        return out.values.toList()
    }

    private val IMDB_ID = Regex("^tt[0-9]{5,10}$")

    /** Identifiant IMDb valide (« tt » + chiffres) ; null sinon. */
    fun imdbIdOf(raw: String?): String? = raw?.trim()?.takeIf { IMDB_ID.matches(it) }

    fun details(json: String): TmdbDetails? {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val id = o.optInt("id", 0).takeIf { it > 0 } ?: return null
        fun str(k: String) = o.optString(k).takeIf { it.isNotBlank() && it != "null" }
        val cast = o.optJSONObject("credits")?.optJSONArray("cast")?.let { a ->
            (0 until minOf(a.length(), 12)).mapNotNull { a.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } }
        }.orEmpty()
        // Photos : distribution et réalisation (le réalisateur figure aussi dans la ligne « Distribution » de la fiche).
        val photos = HashMap<String, String>()
        fun addPhotos(a: org.json.JSONArray?, keep: (JSONObject) -> Boolean) {
            for (i in 0 until (a?.length() ?: 0)) {
                val p = a!!.optJSONObject(i) ?: continue
                if (!keep(p)) continue
                val name = p.optString("name").trim().lowercase().takeIf { it.isNotEmpty() } ?: continue
                val path = p.optString("profile_path").takeIf { it.startsWith("/") } ?: continue
                photos.putIfAbsent(name, path)
            }
        }
        addPhotos(o.optJSONObject("credits")?.optJSONArray("cast")) { true }
        addPhotos(o.optJSONObject("credits")?.optJSONArray("crew")) { it.optString("job") == "Director" }
        val vids = o.optJSONObject("videos")?.optJSONArray("results")
        // Langue demandée d'abord (seules elle, l'anglais et « sans langue » sont renvoyées), l'anglais ensuite.
        val yt = (0 until (vids?.length() ?: 0)).mapNotNull { vids!!.optJSONObject(it) }
            .filter { it.optString("site") == "YouTube" && it.optString("key").isNotBlank() }
            .sortedBy { when (it.optString("iso_639_1")) { "en" -> 1; "", "null" -> 2; else -> 0 } }
        val trailer = (yt.firstOrNull { it.optString("type") == "Trailer" && it.optBoolean("official", false) }
            ?: yt.firstOrNull { it.optString("type") == "Trailer" } ?: yt.firstOrNull())?.optString("key")
        return TmdbDetails(
            tmdbId = id, overview = str("overview"), posterPath = str("poster_path"), backdropPath = str("backdrop_path"),
            rating = o.optDouble("vote_average", 0.0).takeIf { it > 0.0 }, cast = cast, trailerKey = trailer,
            originalLanguage = str("original_language"), photos = photos,
            genreIds = o.optJSONArray("genres")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optInt("id", 0)?.takeIf { g -> g > 0 } } }.orEmpty(),
            imdbId = imdbIdOf(o.optJSONObject("external_ids")?.optString("imdb_id")) ?: imdbIdOf(o.optString("imdb_id")),
            tvdbId = o.optJSONObject("external_ids")?.optInt("tvdb_id", 0)?.takeIf { it > 0 },
            releaseDate = str("release_date") ?: str("first_air_date"),
        )
    }
}

/**
 * Bande-annonce YouTube. La lecture se fait DANS l'appli (lecteur officiel intégré, voir `ui/trailer/TrailerPlayer`) :
 * aucune ouverture de l'application ou du site YouTube. [webUrl] ne sert qu'au QR code proposé en dernier recours.
 */
object TmdbTrailer {
    fun webUrl(key: String) = "https://www.youtube.com/watch?v=$key"

    /** Clé YouTube extraite d'une valeur de bande-annonce (watch?v=, youtu.be/, embed/, shorts/, clé brute) ; null si absente. */
    fun keyOf(urlOrKey: String): String? = YoutubeKey.of(urlOrKey)
}

private fun String?.orNullIfBlank(): String? = this?.takeIf { it.isNotBlank() }

/**
 * Synopsis : celui de TMDB quand il est dans la langue de l'appli (autre que l'anglais), sinon celui de la source.
 * Les fournisseurs livrent souvent le résumé anglais : une interface française affichait « After the world's… ».
 * TMDB renvoie un résumé VIDE quand la traduction manque : la source reprend alors la main.
 */
internal fun preferredPlot(source: String?, t: TmdbInfoEntity): String? {
    val localized = t.overview.orNullIfBlank()?.takeIf { t.lang.isNotBlank() && !t.lang.startsWith("en") }
    return localized ?: source.orNullIfBlank() ?: t.overview
}

/** La source reste prioritaire (sauf le synopsis traduit, [preferredPlot]) ; TMDB comble ce qu'elle ne fournit pas. */
fun mergeVodInfo(src: VodInfoEntity?, movie: MovieEntity, t: TmdbInfoEntity?): VodInfoEntity? {
    if (t?.tmdbId == null) return src
    val base = src ?: VodInfoEntity(providerId = movie.providerId, remoteId = movie.remoteId)
    return base.copy(
        plot = preferredPlot(base.plot, t),
        cast = base.cast.orNullIfBlank() ?: t.cast,
        releaseDate = base.releaseDate.orNullIfBlank() ?: t.releaseDate.orNullIfBlank(),
        rating = base.rating?.takeIf { it > 0.0 } ?: t.rating,
        backdrop = base.backdrop.orNullIfBlank() ?: t.backdropUrl,
        // TMDB d'abord : sa bande-annonce est vérifiée et dans la langue de l'appli ; celle des sources est souvent morte.
        trailer = t.trailerKey.orNullIfBlank()?.let(TmdbTrailer::webUrl) ?: base.trailer.orNullIfBlank(),
        tmdbId = base.tmdbId.orNullIfBlank() ?: t.tmdbId.toString(),
    )
}

fun mergeMovie(m: MovieEntity, t: TmdbInfoEntity?): MovieEntity =
    if (t?.tmdbId == null) m else m.copy(
        poster = m.poster.orNullIfBlank() ?: t.posterUrl,
        backdrop = m.backdrop.orNullIfBlank() ?: t.backdropUrl,
        plot = preferredPlot(m.plot, t),
        cast = m.cast.orNullIfBlank() ?: t.cast,
        rating = m.rating?.takeIf { it > 0.0 } ?: t.rating,
    )

fun mergeSeries(s: SeriesEntity, t: TmdbInfoEntity?): SeriesEntity =
    if (t?.tmdbId == null) s else s.copy(
        poster = s.poster.orNullIfBlank() ?: t.posterUrl,
        backdrop = s.backdrop.orNullIfBlank() ?: t.backdropUrl,
        plot = preferredPlot(s.plot, t),
        cast = s.cast.orNullIfBlank() ?: t.cast,
        rating = s.rating?.takeIf { it > 0.0 } ?: t.rating,
    )
