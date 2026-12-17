package com.ultratv.tv.nativeapp.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 28 → 29 : date de sortie des fiches TMDB. Les fiches déjà en base restent, sans date (relues à la prochaine ouverture). */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class ReleaseDateMigration29Test {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), UltraDb::class.java, emptyList(), FrameworkSQLiteOpenHelperFactory())

    @Test fun migrate28to29_fichesGardees() {
        helper.createDatabase("p29", 28).apply {
            execSQL("INSERT INTO tmdb_info (kind, providerId, remoteId, tmdbId, lang, fetchedAt) VALUES ('movie', 1, '7', 42, 'fr-FR', 5)")
            close()
        }
        val db = helper.runMigrationsAndValidate("p29", 29, true, MIGRATION_28_29)
        db.query("SELECT releaseDate FROM tmdb_info WHERE tmdbId = 42").use { assertTrue(it.moveToFirst()); assertTrue(it.isNull(0)) }
    }
}
