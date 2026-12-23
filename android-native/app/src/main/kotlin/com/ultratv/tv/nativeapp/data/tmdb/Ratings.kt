package com.ultratv.tv.nativeapp.data.tmdb

import android.content.Context
import com.ultratv.tv.nativeapp.BuildConfig
import com.ultratv.tv.nativeapp.data.config.DeviceTokenStore
import com.ultratv.tv.nativeapp.data.config.WorkerUrl
import com.ultratv.tv.nativeapp.data.db.RatingDao
import com.ultratv.tv.nativeapp.data.db.RatingPending
import com.ultratv.tv.nativeapp.data.db.TitleRatingEntity
import com.ultratv.tv.nativeapp.data.prefs.UserPreferencesStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Résultat d'une demande de notes. [ratings] peut être une ancienne valeur quand [outcome] est un échec. */
data class RatingLookup(val ratings: ExternalRatings?, val outcome: Outcome, val retryAfterMs: Long = 0, val quota: Boolean = false) {
    enum class Outcome { CACHED, FETCHED, FAILED, UNPAIRED }
    /** Rien de plus à attendre pour l'instant : réponse complète, ou appareil non relié. */
    val settled get() = outcome == Outcome.UNPAIRED || (outcome != Outcome.FAILED && ratings?.partial != true && retryAfterMs == 0L)
}

/**
 * Client `/api/ratings` du Worker (appareil appairé). Mémoire puis base locale (`title_rating`) : un titre déjà lu ne refait
 * pas l'appel pendant [FULL_TTL_MS]. Réponse partielle (une source en panne, limite du jour) : gardée, redemandée plus tard.
 * Réseau absent, Worker en panne : l'ancienne note reste affichée ; à défaut null, et l'écran garde la note habituelle.
 */
@Singleton
class RatingsClient(
    okHttp: OkHttpClient,
    private val tokens: DeviceTokenStore,
    private val prefs: UserPreferencesStore,
    private val dao: RatingDao,
    private val clock: () -> Long,
) {
    @Inject constructor(okHttp: OkHttpClient, tokens: DeviceTokenStore, prefs: UserPreferencesStore, dao: RatingDao, @ApplicationContext context: Context) :
        this(okHttp, tokens, prefs, dao, System::currentTimeMillis) {
        // Cache de la 1.5.55 (un seul fichier relu et réécrit en entier à chaque note) : remplacé par la base.
        runCatching { context.deleteSharedPreferences("external_ratings_cache_v2") }
    }

    private val http = okHttp.newBuilder().followRedirects(false).followSslRedirects(false).build()
    // Un écran peut présenter de nombreuses affiches en même temps ; limiter la pression réseau.
    private val requests = Semaphore(2)
    private data class CacheEntry(val lookup: RatingLookup, val until: Long)
    private val cache = object : LinkedHashMap<String, CacheEntry>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>?) = size > 200
    }
    private val versions = ConcurrentHashMap<String, Long>()

    /** Change à chaque note enregistrée pour ce type ("MOVIE" / "SERIES") : le classement sait s'il doit être refait. */
    fun version(kind: String): Long = versions[kind] ?: 0L

    /** Par identifiant TMDB ; [title] / [year] du catalogue : la même note vaut alors pour la carte et le classement. */
    suspend fun forTmdb(kind: TmdbKind, tmdbId: Int, title: String? = null, year: Int? = null): ExternalRatings? = byTmdb(kind, tmdbId, title, year).ratings

    /** Recherche par titre et année lorsque le catalogue ne fournit pas d'identifiant TMDB. */
    suspend fun forTitle(kind: TmdbKind, title: String, year: Int?): ExternalRatings? = lookup(kind, title, year, null).ratings

    /** Note d'une carte, puis ses mises à jour tant qu'elle est incomplète (source revenue, quota du lendemain). */
    fun watchTitle(kind: TmdbKind, title: String, year: Int?): Flow<ExternalRatings?> = watch { lookup(kind, title, year, null) }

    /** Idem pour une fiche. */
    fun watchTmdb(kind: TmdbKind, tmdbId: Int, title: String?, year: Int?): Flow<ExternalRatings?> = watch { byTmdb(kind, tmdbId, title, year) }

    private fun watch(ask: suspend () -> RatingLookup): Flow<ExternalRatings?> = flow {
        var failures = 0
        while (true) {
            val l = ask()
            emit(l.ratings)
            if (l.settled) break
            // Pannes répétées : 1, 2, 4… jusqu'à 15 min, jamais une rafale.
            if (l.outcome == RatingLookup.Outcome.FAILED) failures++ else failures = 0
            val backoff = if (failures > 1) minOf(FAIL_RETRY_MS shl minOf(failures - 1, 4), 15 * 60_000L) else 0L
            delay(maxOf(l.retryAfterMs, FAIL_RETRY_MS, backoff))
        }
    }

    private suspend fun byTmdb(kind: TmdbKind, tmdbId: Int, title: String?, year: Int?): RatingLookup =
        fetch(kind, "#tmdb:$tmdbId", 0, mapOf("tmdb" to tmdbId.toString()), alias = title?.takeIf { it.isNotBlank() }?.let { it to (year ?: 0) })

    /** Demande complète (état compris) pour un titre du catalogue ; [tmdbId] connu : la recherche par titre est évitée.
     *  [background] : tâche de fond ; le serveur lui réserve une part seulement du quota du jour. */
    suspend fun lookup(kind: TmdbKind, title: String, year: Int?, tmdbId: Int?, background: Boolean = false): RatingLookup {
        val clean = title.trim().take(120)
        if (clean.isEmpty()) return RatingLookup(null, RatingLookup.Outcome.CACHED)
        val params = if (tmdbId != null && tmdbId > 0) mapOf("tmdb" to tmdbId.toString())
        else buildMap { put("title", clean); year?.takeIf { it in 1900..2099 }?.let { put("year", it.toString()) } }
        return fetch(kind, title, year ?: 0, if (background) params + ("bg" to "1") else params, alias = null)
    }

    private suspend fun fetch(kind: TmdbKind, title: String, year: Int, params: Map<String, String>, alias: Pair<String, Int>?): RatingLookup {
        val k = rowKind(kind)
        val key = "$k:$title:$year"
        val now = clock()
        synchronized(cache) {
            cache[key]?.let { e ->
                // Horloge reculée : l'entrée est relue plutôt que gardée des années.
                if (now < e.until && e.until - now <= FULL_TTL_MS) return e.lookup.copy(retryAfterMs = if (e.lookup.settled) 0 else e.until - now)
                cache.remove(key)
            }
        }
        val row = runCatching { withContext(Dispatchers.IO) { dao.get(k, title, year) } }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it; null }
        val old = row?.toRatings()
        if (!tokens.isPaired) return RatingLookup(old, RatingLookup.Outcome.UNPAIRED)
        if (row != null && now < row.nextAt && now >= row.savedAt) {
            return remember(key, RatingLookup(old, RatingLookup.Outcome.CACHED, if (row.partial) row.nextAt - now else 0L, quota = row.partial), row.nextAt)
        }
        val res = requests.withPermit { withContext(Dispatchers.IO) { call(kind, params) } }
        val parsed = when (res) {
            is Reply.Ok -> res.answer
            // Panne : l'ancienne note vaut mieux que rien ; nouvel essai après une pause, pas à chaque recomposition.
            is Reply.Failed -> return remember(key, RatingLookup(old, RatingLookup.Outcome.FAILED, res.retryAfterMs), now + res.retryAfterMs)
        }
        val merged = if (parsed.partial) parsed.ratings.orOlder(old).copy(partial = true) else parsed.ratings
        val value = merged.takeUnless { it.isEmpty }
        val nextAt = now + if (parsed.partial) parsed.retryAfterMs.coerceIn(FAIL_RETRY_MS, FULL_TTL_MS) else FULL_TTL_MS
        val fresh = TitleRatingEntity(k, title, year, merged.trakt, merged.imdb, merged.rt, merged.mc, merged.average, parsed.partial, now, nextAt)
        val rows = listOfNotNull(fresh, alias?.takeIf { it.first != title }?.let { fresh.copy(title = it.first, year = it.second) })
        runCatching { withContext(Dispatchers.IO) { dao.save(rows) } }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        alias?.let { synchronized(cache) { cache.remove("$k:${it.first}:${it.second}") } }
        versions.merge(k, 1L, Long::plus)
        return remember(key, RatingLookup(value, RatingLookup.Outcome.FETCHED, if (parsed.partial) nextAt - now else 0L, parsed.quota), nextAt)
    }

    private fun remember(key: String, l: RatingLookup, until: Long): RatingLookup {
        // Une relecture est toujours « en cache », sauf un échec, qui reste un échec.
        val kept = if (l.outcome == RatingLookup.Outcome.FETCHED) l.copy(outcome = RatingLookup.Outcome.CACHED) else l
        synchronized(cache) { cache[key] = CacheEntry(kept, until) }
        return l
    }

    /** Une page de [known] : notes par type et identifiant TMDB ; [next] = page suivante, null à la fin. */
    class KnownPage(val now: Long, val next: String?, val ratings: Map<TmdbKind, Map<Int, KnownRating>>)

    /** Page des notes déjà gardées par le serveur et écrites depuis [since] (heure du serveur) ; null = panne ou serveur trop ancien. */
    suspend fun known(since: Long, after: String?): KnownPage? = withContext(Dispatchers.IO) {
        try {
            val token = tokens.token()
            val base = WorkerUrl.normalize(WorkerUrl.resolve(prefs.flow.first().workerBaseUrl), BuildConfig.DEBUG)
            if (token == null || base == null) return@withContext null
            val url = "$base/api/ratings/all".toHttpUrl().newBuilder().addQueryParameter("since", since.toString())
            if (after != null) url.addQueryParameter("after", after)
            http.newCall(Request.Builder().url(url.build()).header("Authorization", "Bearer $token").get().build()).execute().use { res ->
                if (res.code != 200) null else RatingsLogic.knownPage(res.body?.string().orEmpty())
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
    }

    /**
     * Enregistre les notes reçues en bloc pour ces titres : exactement celles du serveur, donc les mêmes sur tous les appareils.
     * Seules les lignes qui changent sont écrites. Une note incomplète ne remplace jamais une note complète. Retourne leur nombre.
     */
    suspend fun saveKnown(kind: TmdbKind, titles: List<Pair<RatingPending, KnownRating>>): Int = withContext(Dispatchers.IO) {
        val k = rowKind(kind); val now = clock()
        val old = titles.map { it.first.title }.distinct().chunked(500).flatMap { dao.ofTitles(k, it) }.associateBy { it.title to it.year }
        val rows = titles.mapNotNull { (t, r) ->
            val v = r.ratings; val prev = old[t.title to (t.year ?: 0)]
            if (prev != null && !prev.partial && v.partial) return@mapNotNull null
            val nextAt = if (v.partial) now + 3600_000L else minOf(r.at, now) + FULL_TTL_MS
            TitleRatingEntity(k, t.title, t.year ?: 0, v.trakt, v.imdb, v.rt, v.mc, v.average, v.partial, now, nextAt)
                .takeUnless { prev != null && prev.copy(savedAt = now, nextAt = nextAt) == it }
        }
        if (rows.isEmpty()) return@withContext 0
        rows.chunked(500).forEach { dao.save(it) }
        synchronized(cache) { rows.forEach { cache.remove("$k:${it.title}:${it.year}") } }
        versions.merge(k, 1L, Long::plus)
        rows.size
    }

    private sealed interface Reply {
        data class Ok(val answer: RatingAnswer) : Reply
        data class Failed(val retryAfterMs: Long) : Reply
    }

    private suspend fun call(kind: TmdbKind, params: Map<String, String>): Reply = try {
        val token = tokens.token()
        val base = WorkerUrl.normalize(WorkerUrl.resolve(prefs.flow.first().workerBaseUrl), BuildConfig.DEBUG)
        if (token == null || base == null) Reply.Failed(FAIL_RETRY_MS) else {
            val url = "$base/api/ratings".toHttpUrl().newBuilder().addQueryParameter("kind", if (kind == TmdbKind.MOVIE) "movie" else "tv")
            params.forEach { (name, value) -> url.addQueryParameter(name, value) }
            val req = Request.Builder().url(url.build()).header("Authorization", "Bearer $token").get().build()
            http.newCall(req).execute().use { res ->
                val retry = (res.header("Retry-After")?.toLongOrNull()?.times(1000) ?: FAIL_RETRY_MS).coerceIn(FAIL_RETRY_MS, 24 * 3600_000L)
                RatingsLogic.answer(res.code, res.body?.string().orEmpty(), retry)?.let { Reply.Ok(it) } ?: Reply.Failed(retry)
            }
        }
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { Reply.Failed(FAIL_RETRY_MS) }

    companion object {
        const val FULL_TTL_MS = 7 * 24 * 3600_000L
        const val FAIL_RETRY_MS = 60_000L
        fun rowKind(kind: TmdbKind) = if (kind == TmdbKind.MOVIE) "MOVIE" else "SERIES"
    }
}

private fun TitleRatingEntity.toRatings(): ExternalRatings? = ExternalRatings(imdb, rt, mc, trakt, partial).takeUnless { it.isEmpty }
