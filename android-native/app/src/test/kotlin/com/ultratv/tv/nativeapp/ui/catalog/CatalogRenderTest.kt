package com.ultratv.tv.nativeapp.ui.catalog

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.i18n.AppLang
import com.ultratv.tv.nativeapp.i18n.I18n
import com.ultratv.tv.nativeapp.i18n.catalogSourcePick
import com.ultratv.tv.nativeapp.i18n.LocalDs
import com.ultratv.tv.nativeapp.i18n.LocalStrings
import com.ultratv.tv.nativeapp.i18n.designStringsFor
import com.ultratv.tv.nativeapp.i18n.stringsFor
import com.ultratv.tv.nativeapp.ui.design.Sora
import com.ultratv.tv.nativeapp.ui.design.Text
import com.ultratv.tv.nativeapp.ui.design.Ux
import com.ultratv.tv.nativeapp.ui.mobile.LocalTouch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Rendu du catalogue Films / Séries sur la télé (même disposition que le téléphone) avec des données fictives, écrit en PNG sous `build/outputs/ui-v2/`.
 * Fenêtre 960 x 540 dp à 2,0 (= 1920 x 1080 px).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class CatalogRenderTest {
    @get:Rule val rule = createComposeRule()

    private val outDir = File("build/outputs/ui-v2").also { it.mkdirs() }

    private fun posters(prefix: String, n: Int) = (1..n).map { i ->
        PosterItem(
            id = (prefix.hashCode() + i).toLong(), title = "$prefix $i", poster = null, year = 2015 + i % 10, rating = 6.0 + (i % 4) * 0.7,
            lang = if (i % 3 == 0) "FR" else "", watched = i == 4, progress = if (i == 2) 0.25f else if (i == 3) 0.6f else 0f,
        )
    }

    private fun render(lang: AppLang, light: Boolean, series: Boolean, file: String) {
        I18n.init(ApplicationProvider.getApplicationContext())
        val chips = listOf(CategoryChip("action", "Action", 120), CategoryChip("comedie", "Comédie", 90), CategoryChip("familial", "Familial", 60))
        val data = chips.associate { it.remoteId to posters(if (series) "Série ${it.name}" else "Film ${it.name}", 8) }
        val previous = Ux.themeLight
        Ux.themeLight = light
        try {
            rule.setContent {
                CompositionLocalProvider(LocalDs provides designStringsFor(lang), LocalStrings provides stringsFor(lang), LocalTouch provides false) {
                    val inputMode = androidx.compose.ui.platform.LocalInputModeManager.current
                    androidx.compose.runtime.SideEffect { inputMode.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
                    val D = LocalDs.current
                    // Même écran que le téléphone : titre, barre (☰ Catégories · Tri · Note · Période), une rangée par catégorie.
                    Column(Modifier.fillMaxSize().background(Ux.Bg).padding(start = 36.dp, end = 48.dp, top = 27.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(if (series) D.seriesTitle else D.moviesTitle, color = Ux.Text, fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 24.sp, maxLines = 1)
                        FilterBar(CatalogFilter(), {}) { Chip("☰  ${D.catalogSourcePick}  ▾", false) {} }
                        CategoryRowsBody(chips, touch = false, rowItems = { id -> data[id] }, onSeeAll = {}, onOpen = {})
                    }
                }
            }
            rule.waitForIdle()
            // Mode clavier (télécommande) : la première affiche reçoit le focus d'elle-même, comme à l'ouverture de l'écran.
            rule.onRoot().performKeyInput { pressKey(Key.ShiftLeft) }
            rule.waitForIdle()
            val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
            File(outDir, file).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            println("Catalogue capture : ${File(outDir, file).absolutePath} (${bmp.width}x${bmp.height})")
        } finally {
            Ux.themeLight = previous
        }
    }

    @Test fun capture_movies_tv_fr_dark() { render(AppLang.French, light = false, series = false, file = "movies-tv-fr-dark.png") }
    @Test fun capture_movies_tv_fr_light() { render(AppLang.French, light = true, series = false, file = "movies-tv-fr-light.png") }
    @Test fun capture_series_tv_fr_dark() { render(AppLang.French, light = false, series = true, file = "series-tv-fr-dark.png") }

    @Test fun capture_dimensions() {
        render(AppLang.French, light = false, series = false, file = "movies-tv-fr-dark.png")
        val bmp = rule.onRoot().captureToImage()
        assertEquals(1920, bmp.width); assertEquals(1080, bmp.height)
        assertTrue(File(outDir, "movies-tv-fr-dark.png").length() > 10_000)
    }

    @Test fun capture_movies_tv_en_dark() { render(AppLang.English, light = false, series = false, file = "movies-tv-en-dark.png") }
    @Test fun capture_series_tv_en_dark() { render(AppLang.English, light = false, series = true, file = "series-tv-en-dark.png") }

    /** Tri par note : avis d'avancement sous la barre, télé et téléphone (aucun texte coupé). */
    private fun renderNotice(touch: Boolean, file: String) {
        I18n.init(ApplicationProvider.getApplicationContext())
        rule.setContent {
            CompositionLocalProvider(LocalDs provides designStringsFor(AppLang.French), LocalStrings provides stringsFor(AppLang.French), LocalTouch provides touch) {
                Column(Modifier.fillMaxSize().background(Ux.Bg).padding(if (touch) 16.dp else 36.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    FilterBar(CatalogFilter(sort = CatalogFilter.Sort.RATING), {}) {}
                    RatingNotice(com.ultratv.tv.nativeapp.data.repo.RatingProgress(1240, 48210, quota = true), touch)
                    RatingNotice(com.ultratv.tv.nativeapp.data.repo.RatingProgress(0, 48210, paired = false), touch)
                    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        posters("Film", if (touch) 2 else 6).forEach { PosterCell(it, Modifier.padding(0.dp).then(Modifier.width(if (touch) 150.dp else 110.dp))) {} }
                    }
                }
            }
        }
        rule.waitForIdle()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        File(outDir, file).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun capture_avis_classement_tv() { renderNotice(false, "rating-notice-tv-fr.png") }
    @Test @Config(sdk = [34], qualifiers = "w384dp-h824dp-xhdpi") fun capture_avis_classement_telephone() { renderNotice(true, "rating-notice-phone-fr.png") }

    /** Grande image au-dessus des rangées, et retour à la même affiche après une fiche (état recréé). */
    @Test fun grandeImage_etRetourALaMemeAffiche() {
        I18n.init(ApplicationProvider.getApplicationContext())
        val chips = listOf(CategoryChip("action", "Action", 120), CategoryChip("comedie", "Comédie", 90))
        val focused = mutableListOf<String>()
        val restorer = androidx.compose.ui.test.junit4.StateRestorationTester(rule)
        restorer.setContent {
            CompositionLocalProvider(LocalDs provides designStringsFor(AppLang.French), LocalStrings provides stringsFor(AppLang.French), LocalTouch provides false) {
                val inputMode = androidx.compose.ui.platform.LocalInputModeManager.current
                androidx.compose.runtime.SideEffect { inputMode.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
                Column(Modifier.fillMaxSize().background(Ux.Bg).padding(start = 36.dp, end = 48.dp, top = 27.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    FilterBar(CatalogFilter(), {}) { Chip("☰  Catégories  ▾", false) {} }
                    CatalogPreviewPanel(CatalogPreview(1, "Un très long voyage", "2024 · ★ 7.4 · Aventure", null, "Une équipe part à la recherche d'un équipage disparu. ".repeat(5)))
                    CategoryRowsBody(chips, touch = false, rowItems = { posters("Film $it", 8) }, onSeeAll = {}, onOpen = {}, onFocused = { focused += it.title })
                }
            }
        }
        rule.waitForIdle()
        fun key(k: Key) { rule.onRoot().performKeyInput { pressKey(k) }; rule.waitForIdle() }
        key(Key.DirectionDown); key(Key.DirectionDown); key(Key.DirectionRight); key(Key.DirectionRight)
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        File(outDir, "movies-tv-preview.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val before = focused.last()
        focused.clear()
        restorer.emulateSavedInstanceStateRestore()
        rule.mainClock.advanceTimeBy(2_000); rule.waitForIdle()
        println("Affiche avant : $before ; après : ${focused.lastOrNull()}")
        assertTrue(before != "Film action 1")
        assertEquals(before, focused.lastOrNull())
    }
}
