package com.ultratv.tv.nativeapp.data.tmdb

import com.ultratv.tv.nativeapp.BuildConfig
import com.ultratv.tv.nativeapp.data.config.DeviceTokenStore
import com.ultratv.tv.nativeapp.data.config.WorkerUrl
import com.ultratv.tv.nativeapp.data.prefs.UserPreferencesStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Client `/api/ratings` du Worker (appareil appairé). Cache mémoire par titre : une fiche rouverte ne refait pas l'appel.
 * Worker sans clé OMDb (503), non appairé ou réseau absent : null, la fiche garde la note habituelle.
 */
@Singleton
class RatingsClient @Inject constructor(
    okHttp: OkHttpClient,
    private val tokens: DeviceTokenStore,
    private val prefs: UserPreferencesStore,
    @ApplicationContext context: Context,
) {
    private val http = okHttp.newBuilder().followRedirects(false).followSslRedirects(false).build()
    // Un écran peut présenter de nombreuses affiches en même temps ; limiter la pression réseau.
    private val requests = Semaphore(2)
    private val persisted = context.getSharedPreferences("external_ratings_cache_v2", Context.MODE_PRIVATE)
    private val cache = object : LinkedHashMap<String, ExternalRatings?>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ExternalRatings?>?) = size > 80
    }

    suspend fun forTmdb(kind: TmdbKind, tmdbId: Int): ExternalRatings? {
        return fetch(kind, "id:$tmdbId", mapOf("tmdb" to tmdbId.toString()))
    }

    /** Recherche par titre et année lorsque le catalogue ne fournit pas d'identifiant TMDB. */
    suspend fun forTitle(kind: TmdbKind, title: String, year: Int?): ExternalRatings? {
        val clean = title.trim().takeIf { it.isNotEmpty() && it.length <= 120 } ?: return null
        val validYear = year?.takeIf { it in 1900..2099 }
        val params = mutableMapOf("title" to clean)
        validYear?.let { params["year"] = it.toString() }
        return fetch(kind, "title:$clean:$validYear", params)
    }

    private suspend fun fetch(kind: TmdbKind, target: String, params: Map<String, String>): ExternalRatings? {
        val k = "${kind.name}:$target"
        synchronized(cache) { if (cache.containsKey(k)) return cache[k] }
        if (!tokens.isPaired) return null
        val saved = persisted.getString(k, null)?.let { raw -> runCatching { JSONObject(raw) }.getOrNull() }
        val ttl = if (saved?.optBoolean("partial") == true) 5 * 60_000L else 7 * 24 * 60 * 60_000L
        if (saved != null && System.currentTimeMillis() - saved.optLong("savedAt") in 0 until ttl) {
            val value = RatingsLogic.parse(saved.optString("body"))
            if (value?.partial != true) synchronized(cache) { cache[k] = value }
            return value
        }
        val r = requests.withPermit { withContext(Dispatchers.IO) {
            runCatching {
                val token = tokens.token() ?: return@runCatching null
                val base = WorkerUrl.normalize(WorkerUrl.resolve(prefs.flow.first().workerBaseUrl), BuildConfig.DEBUG) ?: return@runCatching null
                val url = "$base/api/ratings".toHttpUrl().newBuilder().addQueryParameter("kind", if (kind == TmdbKind.MOVIE) "movie" else "tv")
                params.forEach { (name, value) -> url.addQueryParameter(name, value) }
                val req = Request.Builder().url(url.build()).header("Authorization", "Bearer $token").get().build()
                http.newCall(req).execute().use { res -> if (res.isSuccessful) Result.success(RatingsLogic.parse(res.body?.string().orEmpty())) else null }
            }.getOrNull()
        } } ?: return null                                     // échec : rien en cache, on réessaiera
        val value = r.getOrNull()
        if (value != null) {
            val ratings = JSONObject().apply {
                value.imdb?.let { put("imdb", it) }; value.rt?.let { put("rt", it) }; value.mc?.let { put("mc", it) }; value.trakt?.let { put("trakt", it) }
            }
            persisted.edit().putString(k, JSONObject().put("savedAt", System.currentTimeMillis()).put("partial", value.partial).put("body", JSONObject().put("ratings", ratings).put("partial", value.partial).toString()).toString()).apply()
        }
        if (value?.partial != true) synchronized(cache) { cache[k] = value }
        return value
    }
}
