package com.ultratv.tv.nativeapp.data.repo

import android.content.Context
import com.ultratv.tv.nativeapp.data.db.GenreDao
import com.ultratv.tv.nativeapp.data.db.MetaPending
import com.ultratv.tv.nativeapp.data.db.TitleMetaEntity
import com.ultratv.tv.nativeapp.data.tmdb.TmdbApi
import com.ultratv.tv.nativeapp.data.tmdb.TmdbKind
import com.ultratv.tv.nativeapp.data.tmdb.TmdbRepository
import com.ultratv.tv.nativeapp.data.tmdb.TmdbSearchMeta
import com.ultratv.tv.nativeapp.data.tmdb.tmdbQueryFor
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Catégories Ultra TV : classe le catalogue d'après TMDB (l'équivalent ouvert d'IMDb), indépendamment des catégories du
 * fournisseur. une recherche TMDB puis la fiche du titre trouvé (genres, sortie, note, popularité, pays et langue d'origine, mots-clés), en tâche
 * de fond, lentement ([PAUSE_MS] entre deux titres) et au plus [DAILY_CAP] titres par jour et par appareil : le Worker
 * (offre gratuite) n'est jamais saturé. Les titres ajoutés le plus récemment passent d'abord ; un titre introuvable est
 * mémorisé (pas redemandé). Toutes les [RECLASSIFY_EVERY] fiches, le détecteur de genres reclasse ce qui a changé.
 */
@Singleton
class TitleMetaEnricher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: TmdbApi,
    private val dao: GenreDao,
    private val tmdb: TmdbRepository,
    private val detector: GenreDetector,
) {
    /** Avancement par type ("MOVIE" / "SERIES") : fiches lues sur titres à lire ; clé absente = rien en cours. */
    private val _progress = MutableStateFlow<Map<String, GenreDetector.Progress>>(emptyMap())
    val progress: StateFlow<Map<String, GenreDetector.Progress>> = _progress

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val store by lazy { context.getSharedPreferences("title_meta", Context.MODE_PRIVATE) }

    fun ensure(providerId: Long, kind: String) {
        if (!api.isEnabled()) return
        val key = "$providerId:$kind"
        if (jobs[key]?.isActive == true) return
        jobs[key] = scope.launch {
            try { run(providerId, kind) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
            finally { _progress.value = _progress.value - kind; detector.ensure(providerId, kind) }
        }
    }

    /** Un passage (testable) : retourne le nombre de fiches écrites. S'arrête au plafond du jour, à une erreur réseau ou à la fin. */
    suspend fun run(providerId: Long, kind: String, pauseMs: Long = PAUSE_MS, today: String = today(), reclassify: Boolean = true): Int {
        val movies = kind == "MOVIE"
        val tk = if (movies) TmdbKind.MOVIE else TmdbKind.TV
        val total = if (movies) dao.metaTotalMovies(providerId) else dao.metaTotalSeries(providerId)
        var done = dao.metaDone(providerId, kind).coerceAtMost(total)
        var written = 0
        val lang = tmdb.lang()
        while (true) {
            val left = DAILY_CAP - usedToday(today)
            if (left <= 0) break
            val batch: List<MetaPending> = if (movies) dao.metaPendingMovies(providerId, minOf(BATCH, left)) else dao.metaPendingSeries(providerId, minOf(BATCH, left))
            if (batch.isEmpty()) break
            _progress.value = _progress.value + (kind to GenreDetector.Progress(done, total))
            val out = ArrayList<TitleMetaEntity>(batch.size)
            try {
                for (t in batch) {
                    val q = tmdbQueryFor(t.name, t.year)
                    if (q.title.isBlank()) { out += row(providerId, kind, t.remoteId, null); continue }
                    var m: TmdbSearchMeta? = api.searchMeta(tk, q, lang)
                    if (m == null && q.year != null) { delay(pauseMs); m = api.searchMeta(tk, q.copy(year = null), lang) }
                    // Fiche complète : mots-clés (thèmes) et pays d'origine ; à défaut, le résultat de recherche.
                    // Fiche refusée ou en échec (ancien Worker sans « keywords ») : le résultat de recherche suffit pour ce titre.
                    if (m != null) {
                        delay(pauseMs)
                        val found: TmdbSearchMeta = m
                        val d = try { api.metaDetails(tk, found.tmdbId, lang) } catch (e: java.io.IOException) { if (e is com.ultratv.tv.nativeapp.data.tmdb.TmdbRateLimitedException) throw e; null }
                        m = d?.let { it.copy(popularity = it.popularity ?: found.popularity) } ?: found
                    }
                    out += row(providerId, kind, t.remoteId, m)
                    countToday(today)
                    delay(pauseMs)
                }
            } catch (e: java.io.IOException) {
                // Réseau, Worker ou 429 : ce qui est lu est gardé, le reste attendra le prochain passage.
                if (out.isNotEmpty()) dao.upsertMeta(out)
                return written + out.size
            }
            dao.upsertMeta(out)
            written += out.size
            done = (done + out.size).coerceAtMost(total)
            _progress.value = _progress.value + (kind to GenreDetector.Progress(done, total))
            if (reclassify && written % RECLASSIFY_EVERY < BATCH) detector.ensure(providerId, kind)
        }
        return written
    }

    private fun row(pid: Long, kind: String, rid: String, m: TmdbSearchMeta?) = TitleMetaEntity(
        providerId = pid, kind = kind, remoteId = rid, tmdbId = m?.tmdbId,
        genreIds = m?.genreIds?.takeIf { it.isNotEmpty() }?.joinToString(","), releaseDate = m?.releaseDate,
        vote = m?.vote, votes = m?.votes, popularity = m?.popularity, fetchedAt = System.currentTimeMillis(),
        origLang = m?.origLang, countries = m?.countries?.takeIf { it.isNotEmpty() }?.joinToString(","),
        keywords = m?.keywords?.takeIf { it.isNotEmpty() }?.joinToString("|"),
    )

    private fun usedToday(day: String): Int = if (store.getString("day", "") == day) store.getInt("n", 0) else 0
    private fun countToday(day: String) {
        val n = usedToday(day) + 1
        store.edit().putString("day", day).putInt("n", n).apply()
    }

    companion object {
        /** Pause entre deux requêtes (recherche, puis fiche) : environ 1 500 titres à l'heure, sans rafale. */
        const val PAUSE_MS = 1_200L
        /** Plafond quotidien de titres par appareil (deux requêtes au Worker par titre trouvé). */
        const val DAILY_CAP = 5_000
        const val BATCH = 40
        const val RECLASSIFY_EVERY = 400
        fun today(): String = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date())
    }
}
