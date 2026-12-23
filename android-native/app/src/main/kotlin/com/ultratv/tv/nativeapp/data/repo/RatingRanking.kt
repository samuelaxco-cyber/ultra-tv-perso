package com.ultratv.tv.nativeapp.data.repo

import android.content.Context
import com.ultratv.tv.nativeapp.data.db.ProviderRawDao
import com.ultratv.tv.nativeapp.data.db.RatingDao
import com.ultratv.tv.nativeapp.data.db.RatingPending
import com.ultratv.tv.nativeapp.data.tmdb.RatingLookup
import com.ultratv.tv.nativeapp.data.tmdb.RatingsClient
import com.ultratv.tv.nativeapp.data.tmdb.TmdbKind
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Avancement des notes combinées d'un type : [done] titres vérifiés sur [total] ; [quota] = limite du jour atteinte. */
data class RatingProgress(val done: Int, val total: Int, val quota: Boolean = false, val paired: Boolean = true)

/**
 * Classement par note combinée. Lire les quatre sources de tout le catalogue d'un coup est impossible (OMDb gratuit : 1 000
 * titres par jour), alors :
 *  - [ensure] lit les notes en tâche de fond, un titre toutes les [PAUSE_MS], au plus [DAILY_CAP] par jour et par appareil, les
 *    titres les plus connus et les mieux notés d'abord ; le Worker garde chaque note et la partage entre les appareils ;
 *  - [apply] reporte les notes lues dans le classement. Appelé à l'OUVERTURE d'une liste, au lancement et après une synchro, jamais pendant
 *    qu'on la parcourt : les affiches ne changent pas de place sous la télécommande.
 */
@Singleton
class RatingRanking(
    private val context: Context,
    private val client: RatingsClient,
    private val dao: RatingDao,
    private val stamp: suspend (Long) -> Long,
    private val clock: () -> Long,
) {
    @Inject constructor(@ApplicationContext context: Context, client: RatingsClient, dao: RatingDao, providers: ProviderRawDao) :
        this(context, client, dao, { id -> providers.observeCatalogStamp(id).first() ?: 0L }, System::currentTimeMillis)

    private val _progress = MutableStateFlow<Map<String, RatingProgress>>(emptyMap())
    /** Par type ("MOVIE" / "SERIES") ; clé absente = pas encore calculé. */
    val progress: StateFlow<Map<String, RatingProgress>> = _progress

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private class Applied(val version: Long, val catalog: Long, val at: Long)
    private val applyLock = Mutex()
    private val applied = ConcurrentHashMap<String, Applied>()
    private val store by lazy { context.getSharedPreferences("title_rating", Context.MODE_PRIVATE) }
    private var job: Job? = null
    private var jobPid = -1L
    @Volatile private var preferred = "MOVIE"

    /** Classement à jour des notes connues et du dernier catalogue ; immédiat si rien n'a changé depuis le dernier appel. */
    suspend fun apply(pid: Long, kind: String): Int = withContext(Dispatchers.IO) {
        applyLock.withLock {
            val key = "$pid:$kind"
            val version = client.version(kind); val catalog = stamp(pid); val now = clock()
            val last = applied[key] ?: restore(key, now)
            if (last != null && last.version == version && last.catalog == catalog) return@withLock 0
            // Même catalogue : seulement les notes arrivées depuis (une minute de marge). Catalogue neuf ou premier passage : tout.
            val since = if (last != null && last.catalog == catalog && now >= last.at) last.at - 60_000L else 0L
            val n = if (kind == "MOVIE") dao.applyMovies(pid, since) else dao.applySeries(pid, since)
            applied[key] = Applied(version, catalog, now)
            store.edit().putString("applied_$key", "${com.ultratv.tv.nativeapp.BuildConfig.VERSION_CODE}:$catalog:$now").apply()
            n
        }
    }

    /**
     * Dernier report d'un lancement précédent : sans lui, chaque démarrage reparcourait tout le catalogue (des dizaines de
     * milliers de titres sur une box lente). Version de notes à -1 : les notes arrivées depuis sont toujours reprises.
     * Nouvelle version de l'appli : tout est recalculé une fois (les règles de classement ont pu changer).
     */
    private fun restore(key: String, now: Long): Applied? {
        val (app, catalog, at) = store.getString("applied_$key", null)?.split(':')?.mapNotNull { it.toLongOrNull() }?.takeIf { it.size == 3 } ?: return null
        return if (app != com.ultratv.tv.nativeapp.BuildConfig.VERSION_CODE.toLong() || at > now) null else Applied(-1L, catalog, at)
    }

    /** Lance (ou laisse continuer) la lecture des notes de cette source ; [kind] = le type que l'on regarde passe d'abord. */
    @Synchronized fun ensure(pid: Long, kind: String? = null) {
        if (kind != null) preferred = kind
        scope.launch { for (k in KINDS) try { apply(pid, k) } catch (e: CancellationException) { throw e } catch (_: Exception) { /* base occupée : à la prochaine ouverture */ } }
        if (job?.isActive == true && jobPid == pid) return
        job?.cancel()
        jobPid = pid
        job = scope.launch {
            try { run(pid) } catch (e: CancellationException) { throw e } catch (_: Exception) { /* base occupée : au prochain passage */ }
        }
    }

    /** Un passage (testable) : nombre de titres lus. S'arrête à la fin, au plafond du jour, après 3 pannes de suite ou si l'appareil n'est pas relié. */
    suspend fun run(pid: Long, pauseMs: Long = PAUSE_MS, failPauseMs: Long = FAIL_PAUSE_MS, today: String = TitleMetaEnricher.today(), cap: Int = DAILY_CAP): Int {
        for (k in KINDS) count(pid, k)
        val tried = HashSet<String>()
        var failures = 0
        var read = 0
        while (true) {
            val first = preferred
            val kind = listOf(first, KINDS.first { it != first }).firstOrNull { k -> pending(pid, k).any { keyOf(k, it) !in tried } } ?: return read
            for (t in pending(pid, kind)) {
                if (!tried.add(keyOf(kind, t))) continue
                if (usedToday(today) >= cap) return read
                val l = client.lookup(if (kind == "MOVIE") TmdbKind.MOVIE else TmdbKind.TV, t.title, t.year, t.tmdbId, background = true)
                when (l.outcome) {
                    RatingLookup.Outcome.UNPAIRED -> { _progress.update { m -> m.mapValues { it.value.copy(paired = false) } }; return read }
                    RatingLookup.Outcome.FAILED -> {
                        if (++failures >= MAX_FAILURES) return read
                        delay(if (failPauseMs == 0L) 0L else maxOf(failPauseMs, l.retryAfterMs))
                    }
                    RatingLookup.Outcome.FETCHED -> {
                        failures = 0; read++
                        countToday(today)
                        val seen = t.seen
                        _progress.update { m -> m[kind]?.let { p -> m + (kind to p.copy(done = if (seen) p.done else minOf(p.done + 1, p.total), quota = l.quota)) } ?: m }
                        delay(pauseMs)
                    }
                    RatingLookup.Outcome.CACHED -> Unit
                }
                if (preferred != first) break
            }
        }
    }

    private suspend fun count(pid: Long, kind: String) {
        val p = if (kind == "MOVIE") RatingProgress(dao.doneMovies(pid), dao.totalMovies(pid)) else RatingProgress(dao.doneSeries(pid), dao.totalSeries(pid))
        _progress.update { it + (kind to p) }
    }

    private suspend fun pending(pid: Long, kind: String): List<RatingPending> {
        val now = clock(); val old = now - REFRESH_MS
        return if (kind == "MOVIE") dao.knownMovies(pid, now, old, BATCH).ifEmpty { dao.otherMovies(pid, now, old, BATCH) }
        else dao.knownSeries(pid, now, old, BATCH).ifEmpty { dao.otherSeries(pid, now, old, BATCH) }
    }

    private fun keyOf(kind: String, t: RatingPending) = "$kind:${t.title}:${t.year}"
    private fun usedToday(day: String): Int = if (store.getString("day", "") == day) store.getInt("n", 0) else 0
    private fun countToday(day: String) { val n = usedToday(day) + 1; store.edit().putString("day", day).putInt("n", n).apply() }

    companion object {
        private val KINDS = listOf("MOVIE", "SERIES")
        /** Environ 900 titres à l'heure ; laisse de la place, sous la limite du Worker, aux affiches et aux fiches ouvertes. */
        const val PAUSE_MS = 4_000L
        const val FAIL_PAUSE_MS = 30_000L
        const val DAILY_CAP = 3_000
        const val MAX_FAILURES = 3
        const val BATCH = 40
        /** Une note complète est relue après un mois par la tâche de fond (7 jours quand on ouvre le titre). */
        const val REFRESH_MS = 30 * 24 * 3600_000L
    }
}
