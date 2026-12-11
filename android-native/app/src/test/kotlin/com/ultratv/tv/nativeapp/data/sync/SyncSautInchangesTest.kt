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
import com.ultratv.tv.nativeapp.data.prefs.LangDisabledStore
import com.ultratv.tv.nativeapp.data.prefs.ProviderLimitsStore
import com.ultratv.tv.nativeapp.data.prefs.UserPreferencesStore
import com.ultratv.tv.nativeapp.data.profile.InMemoryProfileStateStore
import com.ultratv.tv.nativeapp.data.profile.ProfileRepository
import com.ultratv.tv.nativeapp.data.repo.ProviderRepository
import com.ultratv.tv.nativeapp.data.repo.RowSkipStore
import com.ultratv.tv.nativeapp.data.repo.SyncStatusBus
import com.ultratv.tv.nativeapp.data.stalker.StalkerClient
import com.ultratv.tv.nativeapp.data.stalker.StalkerEndpointStore
import com.ultratv.tv.nativeapp.data.xmltv.XmltvParser
import com.ultratv.tv.nativeapp.data.xtream.RowSkip
import com.ultratv.tv.nativeapp.data.xtream.XtreamClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * Liste de films / séries MODIFIÉE chez le fournisseur (1.5.24) : les titres inchangés sont sautés avant analyse
 * ([RowSkip]), et le résultat en base est IDENTIQUE à celui d'une synchro complète de la même liste.
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class SyncSautInchangesTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val toClose = mutableListOf<UltraDb>()
    @After fun cleanup() { toClose.forEach { runCatching { it.close() } } }

    private class Rig(val db: UltraDb, val repo: ProviderRepository, val providerId: Long)

    private fun rig(interceptor: Interceptor, dbFile: File, store: RowSkipStore): Rig {
        val db = Room.databaseBuilder(ctx, UltraDb::class.java, dbFile.absolutePath)
            .addCallback(com.ultratv.tv.nativeapp.data.db.DefaultProfileCallback())
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .build().also { toClose += it }
        val ok = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val profiles = ProfileRepository(db.profileDao(), InMemoryProfileStateStore(), CoroutineScope(Dispatchers.Default))
        val prefs = UserPreferencesStore(ctx, profiles)
        val providerDao = ProviderDao(db.providerDao())
        val langStore = LangDisabledStore(ctx).also { st -> (1L..3L).forEach { p -> listOf("LIVE", "MOVIE", "SERIES").forEach { k -> st.remove(p, k, st.ids(p, k)) } } }
        val repo = ProviderRepository(
            providerDao = providerDao, channelDao = db.channelDao(), movieDao = db.movieDao(), seriesDao = db.seriesDao(),
            episodeDao = db.episodeDao(), categoryDao = db.categoryDao(), xtream = XtreamClient(ok), m3u = M3uParser(ok), parental = ParentalStore(ctx),
            syncStatus = SyncStatusBus(), xmltv = XmltvParser(ok), epgDao = db.epgDao(), db = db, prefs = prefs,
            adaptive = AdaptiveProfile(ctx, NetworkMonitor(ctx)), limits = ProviderLimitsStore(ctx), langDisabled = langStore, hiddenChannels = com.ultratv.tv.nativeapp.data.prefs.HiddenChannelsStore(ctx),
            stalker = StalkerClient(ok, StalkerEndpointStore.inMemory()), rowSkips = store,
        )
        val id = runBlocking { db.providerDao().upsert(ProviderEntity(name = "fictif", kind = "XTREAM", baseUrl = "http://serveur-fictif.invalid", username = "test", password = "test", active = true)) }
        return Rig(db, repo, id)
    }

    private fun UltraDb.n(sql: String): Int = openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getInt(0) }
    private fun UltraDb.str(sql: String): String? = openHelper.readableDatabase.query(sql).use { if (it.moveToFirst()) it.getString(0) else null }
    private fun tmp(name: String) = File(System.getProperty("java.io.tmpdir"), "ultratv-saut-$name").also { it.deleteRecursively(); it.mkdirs() }
    private fun server(name: String) = SyntheticXtream(tmp(name), live = 50, movies = 1_500, series = 300, guideChannels = 20, guideDays = 1, perDay = 4).also { it.generate() }

    /** Contenu fournisseur des lignes (sans l'identifiant local), trié : comparable entre deux bases. */
    private fun UltraDb.rows(table: String, except: String = ""): List<String> {
        val cols = if (table == "movie") "remoteId, name, title, sortKey, categoryId, groupKey, lang, year, poster, streamUrl, container, rating, addedKey, repScore"
            else "remoteId, name, title, sortKey, categoryId, groupKey, lang, year, poster, rating, plot, backdrop, addedKey, repScore"
        return openHelper.readableDatabase.query("SELECT $cols FROM $table WHERE remoteId != '$except' ORDER BY remoteId").use { c ->
            val out = ArrayList<String>()
            while (c.moveToNext()) out += (0 until c.columnCount).joinToString("|") { c.getString(it) ?: "∅" }
            out
        }
    }

    private fun edit(f: File, change: (String) -> String) { f.writeText(change(f.readText())) }

    /** Table des empreintes qui compte ses lectures utiles (titres connus). */
    private class Spy : RowSkipStore() {
        /** Titres connus de la dernière table de FILMS relue. */
        var lastLoaded = 0
        override fun load(key: String, stamp: String) = super.load(key, stamp).also { if (it != null && "get_vod_streams" in key) lastLoaded = it.size }
    }

    @Test
    fun listeModifiee_titresInchangesSautes_resultatIdentiqueAUneSynchroComplete() = runBlocking {
        val s = server("modif")
        val spy = Spy()
        val r = rig(s.interceptor, File(s.dir, "db.sqlite"), spy)
        r.repo.syncAll(r.providerId, force = true)
        assertEquals(1_500, r.db.n("SELECT COUNT(*) FROM movie"))
        // Marque posée à la main sur un film qui ne changera pas : sauté, il n'est pas réécrit.
        r.db.openHelper.writableDatabase.execSQL("UPDATE movie SET name = 'MARQUE' WHERE remoteId = '200020'")

        val vod = File(s.dir, "get_vod_streams.json"); val ser = File(s.dir, "get_series.json")
        edit(vod) { t ->
            var x = t.replace("Film Imaginaire Numero 5 (", "Film Renomme Numero 5 (")              // titre renommé
            x = Regex("""\{[^{}]*"stream_id":200007,[^{}]*\},""").replace(x, "")                   // titre retiré
            x = Regex("""(\{[^{}]*"stream_id":200009,[^{}]*"category_id":")(\d+)""").replace(x) { m -> m.groupValues[1] + (m.groupValues[2].toInt() + 1) }   // catégorie changée
            val nouveau = """{"num":9999,"name":"FR | Film Tout Neuf (2026)","stream_type":"movie","stream_id":299999,"stream_icon":"","rating":"7","added":"1800000000","category_id":"3","container_extension":"mkv"}"""
            x.replaceFirst("[", "[$nouveau,")                                                     // titre ajouté (en tête)
        }
        edit(ser) { it.replace("Serie Imaginaire 3 (", "Serie Renommee 3 (") }
        r.repo.syncAll(r.providerId, force = true)
        assertTrue("table des empreintes relue (${spy.lastLoaded})", spy.lastLoaded > 1_000)
        assertEquals("film inchangé sauté : non réécrit", "MARQUE", r.db.str("SELECT name FROM movie WHERE remoteId = '200020'"))
        assertEquals(1, r.db.n("SELECT COUNT(*) FROM movie WHERE remoteId = '299999'"))
        assertEquals(0, r.db.n("SELECT COUNT(*) FROM movie WHERE remoteId = '200007'"))
        assertTrue(r.db.str("SELECT name FROM movie WHERE remoteId = '200005'")!!.contains("Renomme"))
        assertTrue(r.db.str("SELECT name FROM series WHERE remoteId = '300003'")!!.contains("Renommee"))

        // Référence : base neuve, synchro complète de la même liste (aucune empreinte).
        val ref = rig(s.interceptor, File(s.dir, "ref.sqlite"), RowSkipStore())
        ref.repo.syncAll(ref.providerId, force = true)
        assertEquals(ref.db.rows("movie", except = "200020"), r.db.rows("movie", except = "200020"))
        assertEquals(ref.db.rows("series"), r.db.rows("series"))
        assertEquals("index de recherche à jour", r.db.n("SELECT COUNT(*) FROM movie"), r.db.n("SELECT COUNT(*) FROM movie_fts_docsize"))

        // Deuxième modification : la table retenue après la synchro précédente (titres sautés + écrits) sert encore.
        edit(vod) { it.replace("Film Imaginaire Numero 11 (", "Film Deux Numero 11 (") }
        r.repo.syncAll(r.providerId, force = true)
        assertTrue("table retenue complète (${spy.lastLoaded})", spy.lastLoaded >= 1_400)
        assertEquals("MARQUE", r.db.str("SELECT name FROM movie WHERE remoteId = '200020'"))
        assertTrue(r.db.str("SELECT name FROM movie WHERE remoteId = '200011'")!!.contains("Deux"))
        assertTrue(r.db.str("SELECT name FROM movie WHERE remoteId = '200005'")!!.contains("Renomme"))
        assertEquals(1_500, r.db.n("SELECT COUNT(*) FROM movie"))
    }

    @Test
    fun objetsBruts_chainesEtTableauxImbriques() {
        val json = """ [ {"a":"x}y","b":[1,{"c":2}]} , {"d":"\"{"} , 5, {"e":"é"} ] trailing"""
        val objs = RowSkip.rawObjects(json.byteInputStream()).map { String(it, Charsets.UTF_8) }.toList()
        assertEquals(listOf("""{"a":"x}y","b":[1,{"c":2}]}""", """{"d":"\"{"}""", """{"e":"é"}"""), objs)
        assertTrue(RowSkip.startsWithArray(" \n[".byteInputStream()))
        assertTrue(!RowSkip.startsWithArray("""{"user_info":{"auth":0}}""".byteInputStream()))
    }
}
