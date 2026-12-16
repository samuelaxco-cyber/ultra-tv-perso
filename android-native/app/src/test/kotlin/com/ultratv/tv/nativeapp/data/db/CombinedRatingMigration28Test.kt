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

/** 27 → 28 : notes combinées. Les notes déjà en base deviennent le classement de départ, plafonné tant qu'elles ne sont pas vérifiées. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class CombinedRatingMigration28Test {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), UltraDb::class.java, emptyList(), FrameworkSQLiteOpenHelperFactory())

    @Test fun migrate27to28_classementDeDepart_rechercheIntacte() {
        helper.createDatabase("p28", 27).apply {
            for ((id, rating) in listOf("1" to "10.0", "2" to "6.5", "3" to "0.0", "4" to "NULL", "5" to "87.0"))
                execSQL("INSERT INTO movie (providerId, remoteId, name, streamUrl, title, sortKey, lang, addedKey, rating) VALUES (1, '$id', 'Orbite $id', 'u', 'Orbite $id', 'orbite', '', 1, $rating)")
            execSQL("INSERT INTO series (providerId, remoteId, name, title, sortKey, lang, addedKey, rating) VALUES (1, '5', 'Marée', 'Marée', 'maree', '', 77, 8.0)")
            close()
        }
        val db = helper.runMigrationsAndValidate("p28", 28, true, MIGRATION_27_28)
        db.query("SELECT sortRating, sortRank FROM movie ORDER BY remoteId").use {
            val got = ArrayList<Pair<Double?, Double?>>()
            while (it.moveToNext()) got += (if (it.isNull(0)) null else it.getDouble(0)) to (if (it.isNull(1)) null else it.getDouble(1))
            assertEquals(listOf(10.0 to 7.0, 6.5 to 6.5, null to null, null to null, null to null), got)
        }
        db.query("SELECT sortRating, sortRank FROM series").use { assertTrue(it.moveToFirst()); assertEquals(8.0, it.getDouble(0), 0.0); assertEquals(7.0, it.getDouble(1), 0.0) }
        db.query("SELECT m.remoteId FROM movie m JOIN movie_fts ON m.id = movie_fts.docid WHERE movie_fts MATCH 'orbite*'").use { assertEquals(5, it.count) }
        db.query("SELECT COUNT(*) FROM title_rating").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
    }
}
