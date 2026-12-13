package com.ultratv.tv.nativeapp.data.repo

import android.content.Context
import com.ultratv.tv.nativeapp.data.db.GenreDao
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Listes Wikidata (base ouverte, licence CC0, sans clé ni compte) des catégories Ultra TV : titres primés (Oscars, Palme
 * d'or, Golden Globes, Emmy, César, prix canadiens et québécois) et adaptations (livre, BD ou manga, jeu vidéo). Chaque
 * liste est une requête SPARQL qui rend les identifiants IMDb des œuvres concernées ; le détecteur les rapproche des
 * fiches TMDB (title_meta.imdbId). Relues au plus une fois par semaine, l'une après l'autre ; une liste en échec garde
 * son ancienne version et sera retentée le lendemain. Rien d'identifiant n'est envoyé : la requête est la même pour tous.
 *
 * Identifiants Wikidata vérifiés le 13 déc. 2026 (libellés anglais lus sur wikidata.org) : Q19020 Academy Awards,
 * Q179808 Palme d'Or, Q1011547 Golden Globes, Q1044427 Primetime Emmy Award, Q174389 César Award, Q3459735 Canadian Screen
 * Awards, Q1502249 Genie Awards, Q2111259 Prix Iris, Q3404702 Gémeaux Awards ; Q8261 novel, Q7725634 literary work,
 * Q49084 short story, Q1667921 novel series, Q47461344 written work ; Q1004 comic, Q725377 graphic novel, Q14406742 comic
 * book series, Q21198342 manga series, Q838795 comic strip, Q1760610 comic book ; Q7889 video game, Q7058673 video game series.
 */
@Singleton
class WikidataLists @Inject constructor(
    @ApplicationContext private val context: Context,
    okHttp: OkHttpClient,
    private val dao: GenreDao,
) {
    private val http = okHttp.newBuilder().readTimeout(90, TimeUnit.SECONDS).callTimeout(120, TimeUnit.SECONDS).build()
    private val store by lazy { context.getSharedPreferences("wikidata_lists", Context.MODE_PRIVATE) }

    /** Relit les listes périmées (plus d'une semaine, ou jamais lues). Retourne le nombre de listes mises à jour. */
    suspend fun refreshIfStale(nowMs: Long = System.currentTimeMillis(), pauseMs: Long = 2_000): Int = withContext(Dispatchers.IO) {
        var updated = 0
        for ((code, query) in QUERIES) {
            val last = store.getLong("at:$code", 0L)
            val tried = store.getLong("try:$code", 0L)
            if (nowMs - last < WEEK_MS || nowMs - tried < DAY_MS) continue
            store.edit().putLong("try:$code", nowMs).apply()
            val ids = runCatching { fetch(query) }.getOrNull()
            if (ids != null && ids.isNotEmpty()) {
                dao.replaceWd(code, ids)
                store.edit().putLong("at:$code", nowMs).apply()
                updated++
            }
            if (pauseMs > 0) delay(pauseMs)
        }
        updated
    }

    private fun fetch(query: String): Set<String>? {
        val url = ENDPOINT.toHttpUrl().newBuilder().addQueryParameter("query", query).build()
        val req = Request.Builder().url(url).header("Accept", "text/tab-separated-values").header("User-Agent", USER_AGENT).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            return parseTsv(r.body?.string() ?: return null)
        }
    }

    companion object {
        const val ENDPOINT = "https://query.wikidata.org/sparql"
        const val USER_AGENT = "UltraTV/1.5 (personal media app)"
        private const val DAY_MS = 24 * 3600_000L
        private const val WEEK_MS = 7 * DAY_MS

        /** Œuvres primées : le prix lui-même, ou une de ses catégories (« Oscar du meilleur film » fait partie des Academy Awards). */
        private fun won(vararg groups: String): String {
            val v = groups.joinToString(" ") { "wd:$it" }
            return "SELECT DISTINCT ?imdb WHERE { VALUES ?g { $v } { ?w wdt:P166 ?g } UNION { ?a wdt:P31|wdt:P361 ?g . ?w wdt:P166 ?a } ?w wdt:P345 ?imdb }"
        }

        /** Œuvres « basées sur » (P144) une œuvre de l'un de ces types. */
        private fun basedOn(vararg types: String): String {
            val v = types.joinToString(" ") { "wd:$it" }
            return "SELECT DISTINCT ?imdb WHERE { VALUES ?t { $v } ?src wdt:P31 ?t . ?w wdt:P144 ?src ; wdt:P345 ?imdb }"
        }

        val QUERIES: List<Pair<String, String>> = listOf(
            "PR_OSCAR" to won("Q19020"),
            "PR_PALME" to won("Q179808"),
            "PR_GLOBE" to won("Q1011547"),
            "PR_EMMY" to won("Q1044427"),
            "PR_CESAR" to won("Q174389"),
            "PR_CANADA" to won("Q3459735", "Q1502249"),
            "PR_QUEBEC" to won("Q2111259", "Q3404702"),
            "AD_BOOK" to basedOn("Q8261", "Q7725634", "Q49084", "Q1667921", "Q47461344"),
            "AD_COMIC" to basedOn("Q1004", "Q725377", "Q14406742", "Q21198342", "Q838795", "Q1760610"),
            "AD_GAME" to basedOn("Q7889", "Q7058673"),
        )

        /** Réponse TSV de Wikidata (en-tête « ?imdb », puis « "tt0133093" » par ligne) → identifiants IMDb valides. */
        fun parseTsv(body: String): Set<String> =
            body.lineSequence().drop(1).map { it.trim().trim('"') }.filter { IMDB.matches(it) }.toSet()

        private val IMDB = Regex("tt[0-9]{5,10}")
    }
}
