package com.ultratv.tv.nativeapp.data.repo

import android.content.Context
import android.content.SharedPreferences
import com.ultratv.tv.nativeapp.BuildConfig
import com.ultratv.tv.nativeapp.data.config.DeviceTokenStore
import com.ultratv.tv.nativeapp.data.config.WorkerUrl
import com.ultratv.tv.nativeapp.data.db.TitleIdDao
import com.ultratv.tv.nativeapp.data.db.TitleIdEntity
import com.ultratv.tv.nativeapp.data.db.TitleIdRow
import com.ultratv.tv.nativeapp.data.db.UltraDb
import com.ultratv.tv.nativeapp.data.prefs.UserPreferencesStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * Échange « titre du catalogue → identifiant TMDB » par le Worker (`/api/titles`). Chaque appareil reconnaît ses titres à son
 * rythme : sans cet échange, un titre pas encore reconnu ne reçoit pas sa note et la télé ne classe pas comme le téléphone.
 * Un passage : recevoir ce qui est nouveau (le serveur gagne sur le local), le reporter sur les fiches, puis envoyer les
 * titres reconnus ici. Le premier identifiant déposé sur le serveur est celui de tous les appareils.
 */
@Singleton
class TitleIdShare(
    okHttp: OkHttpClient,
    private val tokens: DeviceTokenStore,
    private val prefs: UserPreferencesStore,
    private val dao: TitleIdDao,
    private val store: SharedPreferences,
    /** Faux = table `title_id` vide : la base a été recréée depuis le dernier passage, tout est à recevoir. */
    private val hasRows: suspend () -> Boolean,
    private val clock: () -> Long,
) {
    @Inject constructor(okHttp: OkHttpClient, tokens: DeviceTokenStore, prefs: UserPreferencesStore, db: UltraDb, @ApplicationContext context: Context) :
        this(
            okHttp, tokens, prefs, db.titleIdDao(), context.getSharedPreferences("title_id", Context.MODE_PRIVATE),
            { db.openHelper.readableDatabase.query("SELECT 1 FROM title_id LIMIT 1").use { it.moveToFirst() } }, System::currentTimeMillis,
        )

    private val http = okHttp.newBuilder().followRedirects(false).followSslRedirects(false).build()
    private val lock = Mutex()
    private val json = "application/json".toMediaType()

    private class Server(val base: String, val token: String)
    private class Page(val next: Long?, val last: Long, val rows: List<TitleIdEntity>)

    /** Serveur trop ancien (404) : rien à échanger avant le prochain passage. */
    private class Outdated : Exception()
    private class Unavailable(val retryAfterMs: Long = 0) : Exception()

    /** Retourne le nombre de fiches dont l'identifiant a changé. */
    suspend fun run(pid: Long): Int = lock.withLock {
        withContext(Dispatchers.IO) {
            val token = tokens.token() ?: return@withContext 0
            val base = WorkerUrl.normalize(WorkerUrl.resolve(prefs.flow.first().workerBaseUrl), BuildConfig.DEBUG) ?: return@withContext 0
            val server = Server(base, token)
            forgetIfOtherServer(server)
            val now = clock()
            // Date dans le futur (horloge reculée) : ignorée plutôt que d'attendre des années.
            val at = store.getLong("at_$pid", 0L)
            val retryAt = store.getLong("retry_at", 0L)
            if ((at in 1..now && now - at < EVERY_MS) || (now < retryAt && retryAt - now <= MAX_RETRY_MS)) return@withContext 0

            var received = 0; var sent = 0; var changed = 0
            var failure: Exception? = null
            try {
                receive(server) { received += it }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { failure = e }
            if (failure !is Outdated) {
                try {
                    // Les pages déjà enregistrées sont reportées même si la suite a échoué.
                    changed = dao.applyMovies(pid, clock()) + dao.applySeries(pid, clock())
                    if (failure == null) send(server, pid) { sent += it }
                } catch (e: CancellationException) { throw e } catch (e: Exception) { failure = e }
            }
            when (val f = failure) {
                null, is Outdated -> store.edit().putLong("at_$pid", now).remove("retry_at").apply()
                else -> store.edit().putLong("retry_at", clock() + maxOf(RETRY_MS, (f as? Unavailable)?.retryAfterMs ?: 0L).coerceAtMost(MAX_RETRY_MS)).apply()
            }
            val failed = failure?.takeIf { it !is Outdated }?.javaClass?.simpleName
            if (received + sent + changed > 0 || failed != null) com.ultratv.tv.nativeapp.RemoteLog.info("ratings", "identifiants partagés : reçus=$received envoyés=$sent fiches=$changed" + (failed?.let { " échec=$it" } ?: ""))
            changed
        }
    }

    /** Autre serveur, autre appareil ou nouveau jeton : le curseur et les délais ne veulent plus rien dire. */
    private fun forgetIfOtherServer(server: Server) {
        val id = MessageDigest.getInstance("SHA-256").digest("${server.base}|${tokens.deviceId()}|${server.token}".toByteArray())
            .joinToString("") { "%02x".format(it) }
        if (store.getString("server", null) == id) return
        store.edit().apply {
            store.all.keys.filter { it.startsWith("at_") }.forEach { remove(it) }
            remove("after"); remove("retry_at"); putString("server", id)
        }.apply()
    }

    private suspend fun receive(server: Server, got: (Int) -> Unit) {
        var after = store.getLong("after", 0L)
        if (after > 0 && !hasRows()) after = 0
        var restarted = false
        repeat(MAX_PAGES) {
            coroutineContext.ensureActive()
            val page = page(server, after)
            // La fin du serveur est avant notre curseur : sa table a été recréée, on reprend une fois depuis le début.
            if (page.last < after) {
                if (restarted) throw Unavailable()
                restarted = true; after = 0
                store.edit().putLong("after", 0L).apply()
                return@repeat
            }
            if (page.rows.isNotEmpty()) dao.save(page.rows)
            got(page.rows.size)
            store.edit().putLong("after", page.last).apply()
            val next = page.next
            if (next == null || next <= after) return
            after = next
        }
    }

    private fun page(server: Server, after: Long): Page {
        val url = "${server.base}/api/titles".toHttpUrl().newBuilder().addQueryParameter("after", after.toString()).build()
        val body = call(Request.Builder().url(url).get(), server).second ?: throw Unavailable()
        val o = JSONObject(body)
        val t = o.getJSONArray("t")
        val rows = ArrayList<TitleIdEntity>(t.length())
        for (i in 0 until t.length()) {
            val e = t.optJSONArray(i) ?: continue
            val kind = when (e.optString(0)) { "movie" -> "MOVIE"; "tv" -> "SERIES"; else -> continue }
            val title = e.optString(1); val tmdb = e.optInt(3)
            if (title.isNotEmpty() && tmdb > 0) rows += TitleIdEntity(kind, title, e.optInt(2), tmdb, pushed = 1)
        }
        return Page(if (o.isNull("next")) null else o.getLong("next"), o.getLong("last"), rows)
    }

    /** Titres reconnus ici et absents de `title_id`, par paquets ; enregistrés seulement quand le serveur les a pris. */
    private suspend fun send(server: Server, pid: Long, done: (Int) -> Unit) {
        for ((kind, wire) in KINDS) {
            val tried = HashSet<TitleIdRow>()
            while (true) {
                coroutineContext.ensureActive()
                val day = day()
                val left = DAILY_CAP - (if (store.getString("day", "") == day) store.getInt("n", 0) else 0)
                if (left <= 0) return
                val limit = minOf(BATCH, left)
                // Chaque ligne lue finit dans title_id : la requête avance. [tried] empêche toute boucle sans fin.
                val rows = (if (kind == "MOVIE") dao.localMovies(pid, limit) else dao.localSeries(pid, limit)).filter(tried::add)
                if (rows.isEmpty()) break
                val (good, bad) = rows.partition { accepted(it) }
                // Refusés par le contrat du serveur : gardés ici (jamais envoyés) pour ne pas revenir à chaque paquet.
                if (bad.isNotEmpty()) dao.save(bad.map { TitleIdEntity(kind, it.title, it.year, it.tmdbId, pushed = 0) })
                if (good.isEmpty()) continue
                val payload = JSONObject().put("kind", wire)
                    .put("t", JSONArray().apply { good.forEach { put(JSONArray().put(it.title).put(it.year).put(it.tmdbId)) } })
                val url = "${server.base}/api/titles".toHttpUrl()
                val code = call(Request.Builder().url(url).post(payload.toString().toRequestBody(json)), server, refused = 400).first
                val ok = code == 200
                dao.save(good.map { TitleIdEntity(kind, it.title, it.year, it.tmdbId, pushed = if (ok) 1 else 0) })
                // Un paquet refusé (400) compte aussi : il a coûté une requête et ne sera pas renvoyé.
                store.edit().putString("day", day).putInt("n", DAILY_CAP - left + good.size).apply()
                if (ok) done(good.size)
            }
        }
    }

    /** Code et corps d'une réponse 200 ; [refused] est rendu à l'appelant, tout autre code lève. */
    private fun call(request: Request.Builder, server: Server, refused: Int = 200): Pair<Int, String?> =
        http.newCall(request.header("Authorization", "Bearer ${server.token}").build()).execute().use { res ->
            when (res.code) {
                200 -> 200 to res.body?.string()
                refused -> res.code to null
                404 -> throw Outdated()
                else -> throw Unavailable((res.header("Retry-After")?.toLongOrNull() ?: 0L).coerceIn(0L, MAX_RETRY_MS / 1000) * 1000)
            }
        }

    private fun day(): String = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(clock()))

    companion object {
        private val KINDS = listOf("MOVIE" to "movie", "SERIES" to "tv")
        const val EVERY_MS = 3600_000L
        const val RETRY_MS = 10 * 60_000L
        const val MAX_RETRY_MS = 24 * 3600_000L
        const val BATCH = 500
        /** Envois par jour et par appareil : la base gratuite limite les écritures. */
        const val DAILY_CAP = 10_000
        /** Garde-fou : le serveur s'arrête à 400 000 titres, soit 200 pages de 2 000. */
        const val MAX_PAGES = 500

        /** Mêmes règles que le serveur, qui refuse tout le paquet pour un seul élément faux. */
        internal fun accepted(r: TitleIdRow): Boolean {
            if (r.title.length !in 1..200 || r.tmdbId <= 0 || (r.year != 0 && r.year !in 1870..2100)) return false
            var i = 0
            while (i < r.title.length) {
                val c = r.title.codePointAt(i)
                if (Character.isISOControl(c) || c in 0xD800..0xDFFF) return false
                i += Character.charCount(c)
            }
            return true
        }
    }
}
