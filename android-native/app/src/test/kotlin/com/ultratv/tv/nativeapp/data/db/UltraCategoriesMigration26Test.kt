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

/** 25 → 26 : table `title_meta` (fiches légères TMDB des catégories Ultra TV) ; les autres tables restent intactes. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class UltraCategoriesMigration26Test {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), UltraDb::class.java, emptyList(), FrameworkSQLiteOpenHelperFactory())

    @Test fun migrate25to26_tableTitleMeta_filmsIntacts() {
        helper.createDatabase("p26", 25).apply {
            execSQL("INSERT INTO movie (providerId, remoteId, name, streamUrl, title, sortKey, lang, addedKey) VALUES (1, '9', 'Orbite basse 4K', 'u', 'Orbite basse', 'orbite basse', '', 1700000000)")
            close()
        }
        val db = helper.runMigrationsAndValidate("p26", 26, true, MIGRATION_25_26)
        db.execSQL("INSERT INTO title_meta (providerId, kind, remoteId, tmdbId, genreIds, releaseDate, vote, votes, popularity, fetchedAt) VALUES (1, 'MOVIE', '9', 22, '28,878', '2024-06-14', 7.8, 2100, 88.4, 1)")
        db.query("SELECT genreIds, votes FROM title_meta WHERE remoteId = '9'").use { assertTrue(it.moveToFirst()); assertEquals("28,878", it.getString(0)); assertEquals(2100, it.getInt(1)) }
        db.query("SELECT COUNT(*) FROM movie").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
    }
}
