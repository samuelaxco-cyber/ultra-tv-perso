package com.ultratv.tv.nativeapp.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 30 → 31 : date de sortie au jour près, remplie avec les fiches déjà là (TMDB, `vod_info`, année). */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class SortDateMigration31Test {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), UltraDb::class.java, emptyList(), FrameworkSQLiteOpenHelperFactory())

    @Test fun migrate30to31_rattrapage_etIndex() {
        helper.createDatabase("p31", 30).apply {
            for ((rid, year) in listOf("1" to "2025", "2" to "2025", "3" to "NULL", "4" to "2024")) {
                execSQL("INSERT INTO movie (providerId, remoteId, name, streamUrl, title, sortKey, lang, addedKey, year) VALUES (1, '$rid', 'F', 'u', 'F', 'f', '', 5, $year)")
            }
            execSQL("INSERT INTO series (providerId, remoteId, name, title, sortKey, lang, addedKey, year) VALUES (1, '9', 'S', 'S', 's', '', 7, 2020)")
            execSQL("INSERT INTO title_meta (providerId, kind, remoteId, tmdbId, fetchedAt, metaVer, releaseDate) VALUES (1, 'MOVIE', '1', 42, 5, 2, '2025-08-15')")
            execSQL("INSERT INTO title_meta (providerId, kind, remoteId, tmdbId, fetchedAt, metaVer, releaseDate) VALUES (1, 'SERIES', '9', 43, 5, 2, '2020-02-02')")
            execSQL("INSERT INTO vod_info (providerId, remoteId, releaseDate, fetchedAt) VALUES (1, '4', '2024-06-07', 1)")
            close()
        }
        val db = helper.runMigrationsAndValidate("p31", 31, true, MIGRATION_30_31)
        db.query("SELECT remoteId, sortDate, providerDate FROM movie ORDER BY remoteId").use {
            val got = ArrayList<String>()
            while (it.moveToNext()) got += "${it.getString(0)}:${it.getInt(1)}:${it.getInt(2)}"
            assertEquals(listOf("1:20250815:0", "2:20250000:0", "3:0:0", "4:20240607:0"), got)
        }
        db.query("SELECT sortDate FROM series").use { it.moveToFirst(); assertEquals(20200202, it.getInt(0)) }
    }
}
