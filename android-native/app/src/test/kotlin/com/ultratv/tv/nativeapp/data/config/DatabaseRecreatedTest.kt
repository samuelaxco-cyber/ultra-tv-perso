package com.ultratv.tv.nativeapp.data.config

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.di.DatabaseModule
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Base neuve ou vidée : l'état partagé connu est oublié, pour ne pas annoncer un retrait de tous les favoris. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class DatabaseRecreatedTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val sp = ctx.getSharedPreferences("cloud_links", Context.MODE_PRIVATE)

    private fun etatConnu() {
        sp.edit().putString("link_1", "c").putString("name_c", "Source").putString("st_fav_c", "[]").putLong("st_hist_c", 5)
            .putLong("prefs_at_c", 5).putString("prefs_fp_c", "x").commit()
    }
    private val oublie = setOf("link_1", "name_c")
    private val garde = oublie + setOf("st_fav_c", "st_hist_c", "prefs_at_c", "prefs_fp_c")

    @Test fun efface_letat_et_garde_le_lien() {
        etatConnu()
        CloudLinkStore.databaseRecreated(ctx)
        assertEquals(oublie, sp.all.keys)
    }

    @Test fun baseCreee_efface_reouverture_garde() {
        ctx.deleteDatabase("ultra-tv.db")
        etatConnu()
        DatabaseModule.provideDb(ctx).apply { openHelper.writableDatabase; close() }
        assertEquals(oublie, sp.all.keys)
        etatConnu()
        DatabaseModule.provideDb(ctx).apply { openHelper.writableDatabase; close() }
        assertEquals(garde, sp.all.keys)
    }
}
