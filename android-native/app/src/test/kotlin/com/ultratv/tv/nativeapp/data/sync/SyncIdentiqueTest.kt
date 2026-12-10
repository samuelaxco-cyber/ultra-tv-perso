package com.ultratv.tv.nativeapp.data.sync

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.adaptive.AdaptiveProfile
import com.ultratv.tv.nativeapp.adaptive.NetworkMonitor
import com.ultratv.tv.nativeapp.data.db.ProviderDao
import com.ultratv.tv.nativeapp.data.db.ProviderEntity
import com.ultratv.tv.nativeapp.data.db.UltraDb
import com.ultratv.tv.nativeapp.data.m3u.M3uParser
import com.ultratv.tv.nativeapp.data.parental.ParentalStore
import com.ultratv.tv.nativeapp.data.prefs.ProviderLimitsStore
import com.ultratv.tv.nativeapp.data.prefs.UserPreferencesStore
import com.ultratv.tv.nativeapp.data.profile.InMemoryProfileStateStore
import com.ultratv.tv.nativeapp.data.profile.ProfileRepository
import com.ultratv.tv.nativeapp.data.prefs.LangDisabledStore
import com.ultratv.tv.nativeapp.data.repo.CategoryManager
import com.ultratv.tv.nativeapp.data.repo.LangSelection
import com.ultratv.tv.nativeapp.data.repo.LanguageManager
import com.ultratv.tv.nativeapp.data.repo.ProviderRepository
import com.ultratv.tv.nativeapp.data.repo.SyncStatusBus
import com.ultratv.tv.nativeapp.data.stalker.StalkerClient
import com.ultratv.tv.nativeapp.data.stalker.StalkerEndpointStore
import com.ultratv.tv.nativeapp.data.xmltv.XmltvParser
import com.ultratv.tv.nativeapp.data.xtream.XtreamClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * Mise à jour d'une liste déjà en base : une liste complète IDENTIQUE n'est pas réécrite, et la synchro catégorie par
 * catégorie (langues masquées) garde les lignes existantes et leurs identifiants au lieu de tout supprimer et réinsérer.
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class SyncIdentiqueTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val toClose = mutableListOf<UltraDb>()
    @After fun cleanup() { toClose.forEach { runCatching { it.close() } } }

    private class Rig(val db: UltraDb, val repo: ProviderRepository, val providerId: Long, val prefs: UserPreferencesStore, val manager: LanguageManager, val categories: CategoryManager, val store: LangDisabledStore)

    private fun rig(interceptor: Interceptor, dbFile: File): Rig {
        val db = Room.databaseBuilder(ctx, UltraDb::class.java, dbFile.absolutePath)
            .addCallback(com.ultratv.tv.nativeapp.data.db.DefaultProfileCallback())
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .build().also { toClose += it }
        val ok = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val profiles = ProfileRepository(db.profileDao(), InMemoryProfileStateStore(), CoroutineScope(Dispatchers.Default))
        val prefs = UserPreferencesStore(ctx, profiles)
        val providerDao = ProviderDao(db.providerDao())
        val store = LangDisabledStore(ctx).also { st -> (1L..3L).forEach { p -> listOf("LIVE", "MOVIE", "SERIES").forEach { k -> st.remove(p, k, st.ids(p, k)) } } }
        val repo = ProviderRepository(
            providerDao = providerDao, channelDao = db.channelDao(), movieDao = db.movieDao(), seriesDao = db.seriesDao(),
            episodeDao = db.episodeDao(), categoryDao = db.categoryDao(), xtream = XtreamClient(ok), m3u = M3uParser(ok), parental = ParentalStore(ctx),
            syncStatus = SyncStatusBus(), xmltv = XmltvParser(ok), epgDao = db.epgDao(), db = db, prefs = prefs,
            adaptive = AdaptiveProfile(ctx, NetworkMonitor(ctx)), limits = ProviderLimitsStore(ctx), langDisabled = store, hiddenChannels = com.ultratv.tv.nativeapp.data.prefs.HiddenChannelsStore(ctx),
            stalker = StalkerClient(ok, StalkerEndpointStore.inMemory()),
        )
        val id = runBlocking { db.providerDao().upsert(ProviderEntity(name = "fictif", kind = "XTREAM", baseUrl = "http://serveur-fictif.invalid", username = "test", password = "test", active = true)) }
        val manager = LanguageManager(db, providerDao, db.categoryDao(), db.channelDao(), db.movieDao(), db.seriesDao(), prefs, store, SyncCoordinator(ctx))
        val categories = com.ultratv.tv.nativeapp.data.repo.testCategoryManager(db, ctx, store, profiles = profiles)
        return Rig(db, repo, id, prefs, manager, categories, store)
    }

    private fun UltraDb.n(sql: String): Int = openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getInt(0) }
    private fun tmp(name: String) = File(System.getProperty("java.io.tmpdir"), "ultratv-identique-$name").also { it.deleteRecursively(); it.mkdirs() }
    private fun server(name: String) = SyntheticXtream(tmp(name), live = 300, movies = 2_000, series = 400, guideChannels = 120, guideDays = 2, perDay = 12).also { it.generate() }

    private fun UltraDb.shape() = listOf(n("SELECT COUNT(*) FROM channel"), n("SELECT COUNT(*) FROM movie"), n("SELECT COUNT(*) FROM series"))
    /** Lignes de l'index plein texte (table des tailles de documents : une ligne par document indexé). */
    private fun UltraDb.fts() = listOf(n("SELECT COUNT(*) FROM channel_fts_docsize"), n("SELECT COUNT(*) FROM movie_fts_docsize"), n("SELECT COUNT(*) FROM series_fts_docsize"))
    private fun UltraDb.ids(table: String): Map<String, Long> = openHelper.readableDatabase.query("SELECT remoteId, id FROM $table").use { c ->
        val m = HashMap<String, Long>(); while (c.moveToNext()) m[c.getString(0)] = c.getLong(1); m
    }

    @Test
    fun listeComplete_identique_pasReecrite() = runBlocking {
        val s = server("complete")
        val r = rig(s.interceptor, File(s.dir, "db.sqlite"))
        r.repo.syncAll(r.providerId, force = true)
        assertEquals(listOf(300, 2_000, 400), r.db.shape())
        // Marque posée à la main : une réécriture l'effacerait.
        r.db.openHelper.writableDatabase.execSQL("UPDATE movie SET name = 'MARQUE' WHERE remoteId = (SELECT MIN(remoteId) FROM movie)")
        r.repo.syncAll(r.providerId, force = true)
        assertEquals(listOf(300, 2_000, 400), r.db.shape())
        assertEquals("liste identique : aucune réécriture", 1, r.db.n("SELECT COUNT(*) FROM movie WHERE name = 'MARQUE'"))
        assertEquals(r.db.shape(), r.db.fts())
    }

    @Test
    fun parCategorie_garde_les_lignes_et_leurs_identifiants() = runBlocking {
        val s = server("parcat")
        val r = rig(s.interceptor, File(s.dir, "db.sqlite"))
        r.prefs.setLanguages("fr,ar")
        r.repo.syncAll(r.providerId, force = true)
        val shape = r.db.shape()
        val movies = r.db.ids("movie"); val series = r.db.ids("series")
        assertTrue(movies.isNotEmpty() && series.isNotEmpty())
        r.repo.syncAll(r.providerId, force = true)
        assertEquals(shape, r.db.shape())
        assertEquals("identifiants des films gardés", movies, r.db.ids("movie"))
        assertEquals("identifiants des séries gardés", series, r.db.ids("series"))
        assertEquals(r.db.shape(), r.db.fts())
    }
}
