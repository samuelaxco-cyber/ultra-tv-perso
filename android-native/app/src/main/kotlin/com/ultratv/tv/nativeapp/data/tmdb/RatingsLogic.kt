package com.ultratv.tv.nativeapp.data.tmdb

import org.json.JSONObject

/** Notes externes d'un titre : Trakt (sur 10), IMDb (sur 10), Rotten Tomatoes (%), Metacritic (sur 100). Champ nul = source absente. */
data class ExternalRatings(val imdb: Double? = null, val rt: Int? = null, val mc: Int? = null, val trakt: Double? = null, val partial: Boolean = false) {
    val isEmpty get() = imdb == null && rt == null && mc == null && trakt == null
    /** Moyenne sur 10 des seules sources présentes : une source absente ne compte pas (jamais comme un zéro). */
    val average: Double? get() = listOfNotNull(trakt?.takeIf { it in 0.0..10.0 }, imdb?.takeIf { it in 0.0..10.0 }, rt?.takeIf { it in 0..100 }?.div(10.0), mc?.takeIf { it in 0..100 }?.div(10.0)).takeIf { it.isNotEmpty() }?.average()
    /** Complète les sources absentes avec une lecture plus ancienne. */
    fun orOlder(old: ExternalRatings?) = if (old == null) this else copy(imdb = imdb ?: old.imdb, rt = rt ?: old.rt, mc = mc ?: old.mc, trakt = trakt ?: old.trakt)
}

/** Note gardée par le serveur, lue à la date [at] (la plus ancienne de ses sources). */
data class KnownRating(val ratings: ExternalRatings, val at: Long)

/** Réponse exploitable du Worker ; [partial] : une source n'a pas pu être lue, à redemander après [retryAfterMs]. */
data class RatingAnswer(val ratings: ExternalRatings, val partial: Boolean, val quota: Boolean, val retryAfterMs: Long)

/** Une source et sa note, dans son échelle d'origine (« IMDb » / « 8.8 », « Rotten Tomatoes » / « 87% »). */
data class RatingSource(val name: String, val short: String, val value: String)

object RatingsLogic {
    /** Réponse `/api/ratings` → notes, null si rien d'exploitable. */
    fun parse(json: String): ExternalRatings? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val r = root.optJSONObject("ratings") ?: return null
        val imdb = r.optDouble("imdb", Double.NaN).takeIf { it.isFinite() && it > 0 && it <= 10 }
        val rt = r.optInt("rt", -1).takeIf { it in 0..100 }
        val mc = r.optInt("mc", -1).takeIf { it in 0..100 }
        val trakt = r.optDouble("trakt", Double.NaN).takeIf { it.isFinite() && it > 0 && it <= 10 }
        return ExternalRatings(imdb, rt, mc, trakt, root.optBoolean("partial", false)).takeUnless { it.isEmpty }
    }

    /**
     * Réponse complète du Worker, null si c'est une panne (à ne pas enregistrer). 200 sans note = « aucune note », réponse valable ;
     * 429 « ratings_quota » = limite du jour : titre à compléter plus tard, pas une panne.
     */
    fun answer(code: Int, body: String, retryAfterMs: Long): RatingAnswer? {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val wait = root.optLong("retryAfter", 0L).takeIf { it > 0 }?.times(1000) ?: retryAfterMs
        if (code == 429 && root.optString("error") == "ratings_quota") return RatingAnswer(ExternalRatings(), partial = true, quota = true, retryAfterMs = wait)
        if (code != 200 || !root.has("ratings")) return null
        return RatingAnswer(parse(body) ?: ExternalRatings(), root.optBoolean("partial", false), root.optBoolean("quota", false), wait)
    }

    /** Page de `/api/ratings/all` ; null si illisible. Une source configurée sur le serveur mais jamais lue pour un titre = note incomplète. */
    fun knownPage(body: String): RatingsClient.KnownPage? = runCatching {
        val o = org.json.JSONObject(body)
        val now = o.getLong("now"); val src = o.optString("src"); val r = o.getJSONObject("r")
        val out = mapOf(TmdbKind.MOVIE to HashMap<Int, KnownRating>(), TmdbKind.TV to HashMap())
        for (key in r.keys()) {
            val kind = when (key.substringBefore(':')) { "movie" -> TmdbKind.MOVIE; "tv" -> TmdbKind.TV; else -> continue }
            val id = key.substringAfter(':').toIntOrNull() ?: continue
            val d = r.optJSONObject(key) ?: continue
            val t = d.optJSONObject("t"); val om = d.optJSONObject("o"); val v = om?.optJSONObject("v")
            if (t == null && om == null) continue
            fun num(x: org.json.JSONObject?, n: String) = x?.optDouble(n, Double.NaN)?.takeIf { !it.isNaN() }
            val ratings = ExternalRatings(num(v, "imdb"), num(v, "rt")?.toInt(), num(v, "mc")?.toInt(), num(t, "v"), partial = ('t' in src && t == null) || ('o' in src && om == null))
            out.getValue(kind)[id] = KnownRating(ratings, listOfNotNull(t, om).minOf { it.optLong("at") })
        }
        RatingsClient.KnownPage(now, if (o.isNull("next")) null else o.optString("next").takeIf { it.isNotEmpty() }, out)
    }.getOrNull()

    private fun one(v: Double) = String.format(java.util.Locale.ROOT, "%.1f", v)

    /** « ★ 8.1 » : la moyenne combinée, sinon la note du fournisseur / TMDB ([fallback]). Null si rien de plausible. */
    fun star(r: ExternalRatings?, fallback: Double?): String? = (r?.average ?: fallback?.takeIf { it > 0 && it <= 10 })?.let { "★ " + one(it) }

    /** Les sources qui composent la moyenne, dans un ordre fixe ; une source absente n'est pas citée. */
    fun sources(r: ExternalRatings?): List<RatingSource> = if (r == null) emptyList() else listOfNotNull(
        r.trakt?.let { RatingSource("Trakt", "Trakt", one(it)) },
        r.imdb?.let { RatingSource("IMDb", "IMDb", one(it)) },
        r.rt?.let { RatingSource("Rotten Tomatoes", "RT", "$it%") },
        r.mc?.let { RatingSource("Metacritic", "Metacritic", "$it") },
    )

    /** Ligne méta d'une fiche : « ★ 8.1 », « Trakt 7.7 », « IMDb 8.8 », « RT 87% », « Metacritic 74 ». Rien de connu : liste vide. */
    fun labels(r: ExternalRatings?, fallback: Double?): List<String> = listOfNotNull(star(r, fallback)) + sources(r).map { "${it.short} ${it.value}" }
}
