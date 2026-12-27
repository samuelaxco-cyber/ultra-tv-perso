package com.ultratv.tv.nativeapp.ui.player.osd

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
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
import com.ultratv.tv.nativeapp.ui.mobile.LocalTouch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Parcours D-pad de l'OSD du Direct : le focus atteint chaque bouton de la rangée, ouvre les récentes, en revient. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class LiveOsdFocusTest {
    @get:Rule val rule = createComposeRule()

    private fun show(state: () -> LiveOsdState, focus: LiveOsdFocus, onAction: (OsdActionId) -> Unit = {}, onStage: (OsdStage) -> Unit = {}) {
        rule.setContent {
            CompositionLocalProvider(LocalDs provides designStringsFor(AppLang.English), LocalStrings provides stringsFor(AppLang.English), LocalTouch provides false) {
                Box(Modifier.fillMaxSize().background(Color.Black)) { LiveOsd(state(), focus, onAction = onAction, onRecent = {}, onStage = onStage) }
            }
        }
        rule.waitForIdle()
    }

    private fun press(k: Key) { rule.onRoot().performKeyInput { pressKey(k) }; rule.waitForIdle() }

    /** #85 : ouvert depuis le bandeau (OK / Bas), l'OSD pose le focus sur le premier bouton APRÈS sa composition. */
    @Test fun ouvertureDepuisLeBandeau_poseLeFocusSurPause() {
        I18n.init(ApplicationProvider.getApplicationContext())
        val full = LiveOsdRenderTest.state(AppLang.English)
        val expanded = androidx.compose.runtime.mutableStateOf(false)
        show({ full.copy(expanded = expanded.value) }, LiveOsdFocus())
        rule.onNodeWithText("Pause").assertDoesNotExist()       // bandeau seul : aucune commande
        rule.runOnIdle { expanded.value = true }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Pause").assertIsFocused()
        rule.onNodeWithText("More").assertDoesNotExist()
        rule.onNodeWithText(full.recents.first().name).assertDoesNotExist()   // récentes derrière leur bouton
    }

    /** Une seule rangée : tous les boutons atteignables ; « Récentes » la remplace ; Retour revient sur « Récentes ». */
    @Test fun rangee_puisRecentes_puisRetour() {
        I18n.init(ApplicationProvider.getApplicationContext())
        val st = LiveOsdRenderTest.state(AppLang.English)
        val focus = LiveOsdFocus()
        val done = mutableListOf<OsdActionId>()
        var stage = OsdStage.CONTROLS
        show({ st }, focus, onAction = { done += it }, onStage = { stage = it })
        val dock = OsdActions.dock(st.actions)
        fun description(a: OsdAction) = when (a.id) {
            OsdActionId.AUDIO -> "Sound"
            OsdActionId.HISTORY -> "Recent"
            else -> a.detail?.let { "${a.label}, $it" } ?: a.label
        }
        for (a in dock.drop(1)) {
            press(Key.DirectionRight)
            rule.onNodeWithContentDescription(description(a)).assertIsFocused()
        }
        repeat(dock.size - 1 - dock.indexOfFirst { it.id == OsdActionId.HISTORY }) { press(Key.DirectionLeft) }
        press(Key.Enter)
        rule.onNodeWithText(st.recents.first().name).assertIsFocused()
        rule.onNodeWithContentDescription("Pause").assertDoesNotExist()   // jamais les deux rangées
        assertEquals(OsdStage.RECENTS, stage)
        assertTrue("« Récentes » ne sort pas de l'OSD", done.isEmpty())
        press(Key.Back)
        rule.onNodeWithContentDescription("Recent").assertIsFocused()
        rule.onNodeWithText(st.recents.first().name).assertDoesNotExist()
        assertEquals(OsdStage.CONTROLS, stage)
        // Retour venant du lecteur (BackHandler) : même effet.
        press(Key.Enter)
        rule.runOnIdle { focus.backToControls() }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Recent").assertIsFocused()
    }

    @Test fun sansRecentes_pasDeBoutonRecentes() {
        I18n.init(ApplicationProvider.getApplicationContext())
        val st = LiveOsdRenderTest.state(AppLang.English).copy(recents = emptyList())
        show({ st }, LiveOsdFocus())
        rule.onNodeWithContentDescription("Recent").assertDoesNotExist()
        rule.onNodeWithContentDescription("Sound").assertExists()
    }
}
