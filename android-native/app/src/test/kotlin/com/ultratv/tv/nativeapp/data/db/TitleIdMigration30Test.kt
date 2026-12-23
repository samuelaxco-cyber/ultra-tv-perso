package com.ultratv.tv.nativeapp.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 29 → 30 : table des identifiants TMDB partagés, et départage par `addedKey` puis `remoteId` dans les index. Aucune donnée touchée. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class TitleIdMigration30Test {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), UltraDb::class.java, emptyList(), FrameworkSQLiteOpenHelperFactory())

    @Test fun migrate29to30_donneesGardees_indexRemplaces_tableCreee() {
        helper.createDatabase("p30", 29).apply {
            execSQL("INSERT INTO movie (providerId, remoteId, name, streamUrl, title, sortKey, lang, addedKey, sortRating, sortRank) VALUES (1, '1', 'Orbite', 'u', 'Orbite', 'orbite', '', 5, 8.0, 7.0)")
            execSQL("INSERT INTO series (providerId, remoteId, name, title, sortKey, lang, addedKey) VALUES (1, '2', 'Marée', 'Marée', 'maree', '', 77)")
            execSQL("INSERT INTO title_meta (providerId, kind, remoteId, tmdbId, fetchedAt, metaVer) VALUES (1, 'MOVIE', '1', 42, 5, 2)")
            close()
        }
        val db = helper.runMigrationsAndValidate("p30", 30, true, MIGRATION_29_30)
        db.query("SELECT sortRank, addedKey FROM movie").use { assertTrue(it.moveToFirst()); assertEquals(7.0, it.getDouble(0), 0.0); assertEquals(5, it.getInt(1)) }
        db.query("SELECT COUNT(*) FROM series").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        db.query("SELECT tmdbId FROM title_meta").use { assertTrue(it.moveToFirst()); assertEquals(42, it.getInt(0)) }
        db.query("SELECT name FROM sqlite_master WHERE type = 'index' AND name LIKE '%sortRank%' ORDER BY name").use {
            val names = ArrayList<String>()
            while (it.moveToNext()) names += it.getString(0)
            assertEquals(listOf("index_movie_providerId_sortRank_sortRating_addedKey_remoteId", "index_series_providerId_sortRank_sortRating_addedKey_remoteId"), names)
        }
        db.execSQL("INSERT INTO title_id (kind, title, year, tmdbId) VALUES ('MOVIE', 'Orbite', 0, 42)")
        db.query("SELECT pushed FROM title_id").use { assertTrue(it.moveToFirst()); assertEquals(0, it.getInt(0)) }
    }
}
