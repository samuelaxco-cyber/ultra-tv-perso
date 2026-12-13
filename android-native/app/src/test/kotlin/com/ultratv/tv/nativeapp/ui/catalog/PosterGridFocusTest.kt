package com.ultratv.tv.nativeapp.ui.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.ultratv.tv.nativeapp.i18n.AppLang
import com.ultratv.tv.nativeapp.i18n.I18n
import com.ultratv.tv.nativeapp.i18n.LocalDs
import com.ultratv.tv.nativeapp.i18n.LocalStrings
import com.ultratv.tv.nativeapp.i18n.designStringsFor
import com.ultratv.tv.nativeapp.i18n.stringsFor
import com.ultratv.tv.nativeapp.ui.common.InputClock
import com.ultratv.tv.nativeapp.ui.common.horizontalBleed
import com.ultratv.tv.nativeapp.ui.design.Ux
import com.ultratv.tv.nativeapp.ui.common.design
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Grille d'affiches (vue catégories + grille) : ▼ depuis une affiche du milieu reste dans la même colonne (signalé le 12 déc.). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PosterGridFocusTest {
    @get:Rule val rule = createComposeRule()
    private val columns = 6
    private val items = (0 until 90).map { PosterItem(it.toLong(), "Film $it", null, 2000 + it % 20, 7.0) }

    private fun mount() {
        I18n.init(ApplicationProvider.getApplicationContext())
        val req = FocusRequester()
        rule.setContent {
            CompositionLocalProvider(LocalDs provides designStringsFor(AppLang.French), LocalStrings provides stringsFor(AppLang.French)) {
                val inputMode = LocalInputModeManager.current
                SideEffect { inputMode.requestInputMode(InputMode.Keyboard) }
                Column(Modifier.fillMaxSize().background(Ux.Bg)) {
                    BoxWithConstraints(Modifier.weight(1f).focusRestorer().focusRequester(req).focusGroup()) {
                        val gap = 24.design
                        val cell0 = (maxWidth - gap * (columns - 1)) / columns
                        val bleedX = CatalogLayoutRules.focusOverflowX(cell0.value, 10.design.value).dp
                        val bleedY = CatalogLayoutRules.focusOverflowY(cell0.value, 10.design.value).dp
                        val gs = rememberLazyGridState()
                        val cf = rememberGridColumnFocus(gs)
                        PosterGridScrollSpec(bleedY) {
                            LazyVerticalGrid(
                                state = gs, columns = GridCells.Fixed(columns),
                                horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap),
                                contentPadding = PaddingValues(start = bleedX, end = bleedX, top = bleedY, bottom = 54.design),
                                modifier = Modifier.fillMaxSize().horizontalBleed(bleedX),
                            ) {
                                items(count = items.size, key = { items[it].id }) { i ->
                                    PosterCell(items[i], Modifier.testTag("p$i").gridColumnFocus(cf, i, columns, items.size), imageWidth = cell0) {}
                                }
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.runOnIdle { req.requestFocus() }
        rule.waitForIdle()
    }

    private fun press(key: Key, code: Int) {
        InputClock.lastKeyCode = code
        InputClock.lastKeyMs = android.os.SystemClock.uptimeMillis()
        rule.onRoot().performKeyInput { pressKey(key) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
    }

    private fun focusedIndex(): Int = (0 until items.size).firstOrNull { i ->
        rule.onAllNodes(isFocused() and hasAnyAncestor(hasTestTag("p$i")) or (isFocused() and hasTestTag("p$i"))).fetchSemanticsNodes().isNotEmpty()
    } ?: -1

    @Test fun bas_resteDansLaColonne() {
        mount()
        assertEquals(0, focusedIndex())
        repeat(3) { press(Key.DirectionRight, android.view.KeyEvent.KEYCODE_DPAD_RIGHT) }
        assertEquals(3, focusedIndex())
        val seen = ArrayList<Int>()
        repeat(6) { press(Key.DirectionDown, android.view.KeyEvent.KEYCODE_DPAD_DOWN); seen += focusedIndex() }
        assertEquals((1..6).map { 3 + it * columns }, seen)
        // ▲ remonte dans la même colonne.
        val up = ArrayList<Int>()
        repeat(3) { press(Key.DirectionUp, android.view.KeyEvent.KEYCODE_DPAD_UP); up += focusedIndex() }
        assertEquals(listOf(33, 27, 21), up)
    }

    @Test fun derniereRangeeIncomplete_basVaALaDerniere() {
        val g = GridColumnFocus(androidx.compose.foundation.lazy.grid.LazyGridState(), kotlinx.coroutines.MainScope())
        assertEquals(87, g.target(81, true, columns, 88))   // rangée 13 (84..87) incomplète : colonne 3 → dernière affiche
        assertEquals(null, g.target(85, true, columns, 88))  // déjà sur la dernière rangée
        assertEquals(null, g.target(3, false, columns, 88))  // première rangée : ▲ laissé à la bande
        assertEquals(9, g.target(3, true, columns, 88))
    }
}
