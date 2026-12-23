package com.ultratv.tv.nativeapp.data.repo

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.data.db.FavoriteEntity
import com.ultratv.tv.nativeapp.data.db.ProviderDao
import com.ultratv.tv.nativeapp.data.db.ProviderEntity
import com.ultratv.tv.nativeapp.data.db.UltraDb
import com.ultratv.tv.nativeapp.data.db.WatchHistoryEntity
import com.ultratv.tv.nativeapp.data.profile.InMemoryProfileStateStore
import com.ultratv.tv.nativeapp.data.profile.ProfileEntity
import com.ultratv.tv.nativeapp.data.profile.ProfileRepository
import com.ultratv.tv.nativeapp.data.profile.ProfileRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Restauration sur un appareil neuf : chaque profil retrouve ses favoris, avec sa protection. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class BackupRestoreTest {
    private class Device(val db: UltraDb, val profiles: ProfileRepository) {
        val backup = BackupRepository(ProviderDao(db.providerDao()), db.favoriteDao(), db.watchHistoryDao(), profiles)
        suspend fun names() = profiles.all().map { it.name }.toSet()
        suspend fun favs(profile: Long) = db.favoriteDao().observeForKind(profile, 1, "MOVIE").first().map { it.remoteId }
    }
    private val devices = mutableListOf<Device>()

    private fun device(): Device {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), UltraDb::class.java)
            .allowMainThreadQueries().build()
        runBlocking { db.profileDao().insert(ProfileEntity(name = "Principal", color = 1, initial = "P")) }
        return Device(db, ProfileRepository(db.profileDao(), InMemoryProfileStateStore(), CoroutineScope(Dispatchers.Default)))
            .also { devices += it }
    }
    @After fun tearDown() { devices.forEach { it.db.close() } }

    private fun film(profile: Long, at: Long, pos: Long) = WatchHistoryEntity(1, "MOVIE", "x", "T", null, "u", pos, 9000, at, profileId = profile)

    private suspend fun source(): Pair<Device, Long> {
        val d = device()
        ProviderDao(d.db.providerDao()).upsert(ProviderEntity(name = "S", kind = "m3u", baseUrl = "http://s", username = "u", password = "", active = true))
        val kids = d.profiles.create("Enfants", 7, isKids = true, pin = "1234")!!
        d.db.favoriteDao().add(FavoriteEntity(1, "MOVIE", "adulte", profileId = 1))
        d.db.favoriteDao().add(FavoriteEntity(1, "MOVIE", "dessin", profileId = kids))
        d.db.watchHistoryDao().upsert(film(kids, 100, 500))
        return d to kids
    }

    private fun sauvegarde(d: Device): String = runBlocking { d.backup.export("secret") }

    @Test fun allerRetour_profilEnfantsRecree_avecSonCode() = runBlocking<Unit> {
        val (old, _) = source()
        val new = device()
        val r = new.backup.import(sauvegarde(old), "secret")
        val kids = new.profiles.all().single { it.name == "Enfants" }
        assertTrue(kids.isKids)
        assertEquals(7, kids.color)
        assertEquals(ProfileRules.hashPin("1234"), kids.pinHash)
        assertEquals(listOf("dessin"), new.favs(kids.id))
        assertEquals(listOf("adulte"), new.favs(1))
        assertEquals(500L, new.db.watchHistoryDao().positionFor(kids.id, 1, "MOVIE", "x"))
        assertEquals(2, r.favorites)
        assertEquals(1, r.historyEntries)
    }

    @Test fun profilExistant_resteIntact() = runBlocking<Unit> {
        val (old, _) = source()
        val new = device()
        val mine = new.profiles.create(" enfants ", 3)!!
        val before = new.db.profileDao().byId(mine)
        new.backup.import(sauvegarde(old), "secret")
        assertEquals(before, new.db.profileDao().byId(mine))
        assertEquals(2, new.profiles.all().size)
        assertEquals(listOf("dessin"), new.favs(mine))
    }

    @Test fun progressionPlusRecente_gardee() = runBlocking<Unit> {
        val (old, _) = source()
        val new = device()
        val mine = new.profiles.create("Enfants", 3)!!
        new.db.watchHistoryDao().upsert(film(mine, 200, 900))
        val r = new.backup.import(sauvegarde(old), "secret")
        assertEquals(900L, new.db.watchHistoryDao().positionFor(mine, 1, "MOVIE", "x"))
        assertEquals(0, r.historyEntries)
    }

    @Test fun limiteDeProfils_lignesIgnorees() = runBlocking<Unit> {
        val (old, _) = source()
        val new = device()
        repeat(ProfileRules.MAX_PROFILES - 1) { new.profiles.create("P$it", 2)!! }
        val r = new.backup.import(sauvegarde(old), "secret")
        assertEquals(ProfileRules.MAX_PROFILES, new.profiles.all().size)
        assertEquals(listOf("adulte"), new.favs(1))
        assertEquals(1, r.favorites)
        assertEquals(0, r.historyEntries)
    }

    @Test fun ancienneSauvegardeSansNoms_profilCourant() = runBlocking<Unit> {
        val new = device()
        val old = """{"version":1,"providers":[{"name":"S","kind":"m3u","baseUrl":"http://s","username":"u","password":"","active":true}],
            "favorites":[{"providerKey":"m3u|http://s|u","kind":"MOVIE","remoteId":"a"}]}"""
        assertEquals(1, new.backup.import(old).favorites)
        assertEquals(setOf("Principal"), new.names())
        assertEquals(listOf("a"), new.favs(1))
    }

    /** Sauvegarde qui cite un profil sans le décrire : créé quand même, pour ne pas mêler ses favoris aux autres. */
    @Test fun profilSeulementCite_cree() = runBlocking<Unit> {
        val new = device()
        val old = """{"version":1,"providers":[{"name":"S","kind":"m3u","baseUrl":"http://s","username":"u","password":"","active":true}],
            "favorites":[{"providerKey":"m3u|http://s|u","kind":"MOVIE","remoteId":"a","profile":"Léo"}]}"""
        new.backup.import(old)
        val leo = new.profiles.all().single { it.name == "Léo" }
        assertEquals(listOf("a"), new.favs(leo.id))
        assertTrue(new.favs(1).isEmpty())
    }
}
