package com.ultratv.tv.nativeapp.ui.catalog

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.i18n.AppLang
import com.ultratv.tv.nativeapp.i18n.I18n
import com.ultratv.tv.nativeapp.i18n.LocalDs
import com.ultratv.tv.nativeapp.i18n.LocalStrings
import com.ultratv.tv.nativeapp.i18n.designStringsFor
import com.ultratv.tv.nativeapp.i18n.stringsFor
import com.ultratv.tv.nativeapp.ui.mobile.LocalTouch
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Bouton unique des catégories (1.5.52) : un seul panneau pour la source (Ultra TV / fournisseur) et les catégories
 * (cochées une ou plusieurs ; aucune = tout). Rendu écrit en PNG (build/outputs/ui-v2).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
class CategoryMenuTest {
    @get:Rule val rule = createComposeRule()

    private val chips = listOf(
        CategoryChip("L_NEW", "", 120, true), CategoryChip("Y_2026", "", 40, true),
        CategoryChip("ACTION", "", 300, true), CategoryChip("DRAMA", "", 250, true), CategoryChip("COMEDY", "", 180, true),
    )

    private fun render(selected: String?, source: CategorySource, act: CategoryMenuActions, onClose: () -> Unit) {
        I18n.init(ApplicationProvider.getApplicationContext())
        rule.setContent {
            CompositionLocalProvider(LocalDs provides designStringsFor(AppLang.French), LocalStrings provides stringsFor(AppLang.French), LocalTouch provides true) {
                CategoryMenuContent(chips, selected, false, source, emptySet(), act, onClose)
            }
        }
        rule.waitForIdle()
    }
    private fun shot(name: String) {
        File("build/outputs/ui-v2").mkdirs()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        File("build/outputs/ui-v2/$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun tap(text: String) { rule.onNodeWithText(text, substring = true, useUnmergedTree = true).performClick(); rule.waitForIdle() }

    @Test fun deuxCategoriesCochees_seCombinent() {
        val combos = mutableListOf<Set<String>>(); val picks = mutableListOf<String?>(); var closed = 0
        render("ACTION", CategorySource.GENRES, CategoryMenuActions({}, { picks += it }, { combos += it }, { flowOf(it.size * 10) })) { closed++ }
        shot("category-menu-phone")
        tap("Drame · 250"); tap("Comédie · 180"); tap("Action · 300")        // Action était cochée (catégorie en cours) : décochée
        shot("category-menu-combine-phone")
        tap("Voir 20 titres")
        assertEquals(listOf(setOf("DRAMA", "COMEDY")), combos)
        assertEquals(emptyList<String?>(), picks)
        assertEquals(1, closed)
    }

    @Test fun uneCategorieCochee_sOuvre() {
        val picks = mutableListOf<String?>(); val combos = mutableListOf<Set<String>>()
        render(null, CategorySource.GENRES, CategoryMenuActions({}, { picks += it }, { combos += it }, { flowOf(it.size * 10) })) {}
        tap("Drame · 250"); tap("Voir 10 titres")
        assertEquals(listOf<String?>("DRAMA"), picks)
        assertEquals(emptyList<Set<String>>(), combos)
    }

    @Test fun fournisseur_unAppuiOuvre() {
        val picks = mutableListOf<String?>()
        render(null, CategorySource.PROVIDER, CategoryMenuActions({}, { picks += it }, {}, { flowOf(0) })) {}
        tap("Drame · 250")
        assertEquals(listOf<String?>("DRAMA"), picks)
    }

    @Test fun decocherLaDerniere_revientATout() {
        val picks = mutableListOf<String?>()
        render("ACTION", CategorySource.GENRES, CategoryMenuActions({}, { picks += it }, {}, { flowOf(it.size * 10) })) {}
        assertEquals(0, rule.onAllNodesWithText("Tous les titres", substring = true).fetchSemanticsNodes().size)
        tap("Action · 300")
        assertEquals(listOf<String?>(null), picks)
    }
}
